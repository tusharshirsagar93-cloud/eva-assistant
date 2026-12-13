package com.eva.assistant.core.data.remote

import com.eva.assistant.core.ai.ScreenKey
import com.eva.assistant.core.ai.ScreenStep
import com.eva.assistant.core.ai.ScrollDirection
import com.eva.assistant.core.model.MemoryFact
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

data class BackendChatResult(
    val conversationId: String,
    val reply: String,
    val providerUsed: String,
    val modelUsed: String,
    val isOffline: Boolean
)

data class BackendPlanStep(
    val command: String,
    val args: Map<String, Any?>,
    val requiresConfirmation: Boolean
)

data class BackendExecuteResult(
    val status: String,
    val command: String,
    val requiresConfirmation: Boolean,
    val message: String,
    val resultJson: JSONObject?
)

@Singleton
class EvaBackendClient @Inject constructor(
    private val sessionStore: EvaSessionStore
) {
    @Volatile private var lastHealthCheckAt: Long = 0L
    @Volatile private var lastHealthResult: Boolean = false
    @Volatile private var cachedBackendUrl: String = EvaBackendSession.DEFAULT_BACKEND_URL

    private val authMutex = Mutex()

    /** Base URL currently cached for the Termux backend (defaults to 127.0.0.1:8765). */
    fun baseUrl(): String = cachedBackendUrl.trimEnd('/')

    suspend fun resolveBaseUrl(): String {
        val url = sessionStore.current().backendUrl.trimEnd('/')
        cachedBackendUrl = url
        return url
    }

    /**
     * Cheap, cached reachability probe used by AUTO routing. A successful probe is
     * trusted for [HEALTH_CACHE_MS]; a failed one expires quickly so a freshly started
     * Termux backend is picked up immediately.
     */
    suspend fun isReachable(force: Boolean = false): Boolean {
        val now = System.currentTimeMillis()
        val ttl = if (lastHealthResult) HEALTH_CACHE_MS else HEALTH_FAIL_CACHE_MS
        if (!force && now - lastHealthCheckAt < ttl) {
            return lastHealthResult
        }
        val ok = health().getOrDefault(false)
        lastHealthAt(ok)
        return ok
    }

    private fun lastHealthAt(ok: Boolean) {
        lastHealthCheckAt = System.currentTimeMillis()
        lastHealthResult = ok
    }

    suspend fun health(baseUrlOverride: String? = null): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val base = (baseUrlOverride ?: resolveBaseUrl()).trimEnd('/')
            val (code, body) = request("GET", "$base/health", null, null, timeoutMs = 1500)
            val ok = code in 200..299 && JSONObject(body).optString("status") == "ok"
            if (baseUrlOverride == null) {
                lastHealthAt(ok)
            }
            ok
        }
    }

    suspend fun ensureSession(displayName: String = "Boss"): Result<EvaBackendSession> =
        authMutex.withLock {
            val current = sessionStore.current()
            cachedBackendUrl = current.backendUrl.trimEnd('/')
            if (current.isAuthenticated) return@withLock Result.success(current)
            createGuestSessionLocked(displayName)
        }

    suspend fun createGuestSession(displayName: String = "Boss"): Result<EvaBackendSession> =
        authMutex.withLock {
            createGuestSessionLocked(displayName)
        }

    private suspend fun createGuestSessionLocked(displayName: String = "Boss"): Result<EvaBackendSession> =
        withContext(Dispatchers.IO) {
            runCatching {
                val base = resolveBaseUrl()
                val payload = JSONObject().put("display_name", displayName.ifBlank { "Boss" })
                val (code, body) = request("POST", "$base/auth/guest", payload.toString(), null, timeoutMs = 4000)
                if (code !in 200..299) error("Guest auth failed ($code): $body")
                parseAndSaveAuth(body, base, fallbackDisplayName = displayName.ifBlank { "Boss" })
            }
        }

    suspend fun register(
        username: String,
        password: String,
        displayName: String,
        email: String? = null
    ): Result<EvaBackendSession> = authMutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                val base = resolveBaseUrl()
                val payload = JSONObject()
                    .put("username", username)
                    .put("password", password)
                    .put("display_name", displayName)
                if (!email.isNullOrBlank()) payload.put("email", email)
                val (code, body) = request("POST", "$base/auth/register", payload.toString(), null)
                if (code !in 200..299) error("Register failed ($code): $body")
                parseAndSaveAuth(body, base, fallbackDisplayName = displayName)
            }
        }
    }

    suspend fun login(usernameOrEmail: String, password: String): Result<EvaBackendSession> =
        authMutex.withLock {
            withContext(Dispatchers.IO) {
                runCatching {
                    val base = resolveBaseUrl()
                    val payload = JSONObject()
                        .put("username_or_email", usernameOrEmail)
                        .put("password", password)
                    val (code, body) = request("POST", "$base/auth/login", payload.toString(), null)
                    if (code !in 200..299) error("Login failed ($code): $body")
                    parseAndSaveAuth(body, base)
                }
            }
        }

    suspend fun chat(
        message: String,
        conversationId: String? = null,
        providerOverride: String? = null,
        concise: Boolean = false,
        languageHint: String? = null
    ): Result<BackendChatResult> = withContext(Dispatchers.IO) {
        runCatching {
            val base = resolveBaseUrl()
            if (!isReachable()) error("Local backend is not reachable at $base")

            var session = ensureSession().getOrThrow()
            val convToUse = conversationId ?: session.activeConversationId.takeIf { it.isNotBlank() }

            fun buildPayload(convId: String?): String = JSONObject().apply {
                put("message", message)
                put("concise", concise)
                if (!convId.isNullOrBlank()) put("conversation_id", convId)
                if (!providerOverride.isNullOrBlank()) put("provider_override", providerOverride)
                if (!languageHint.isNullOrBlank()) put("language", languageHint)
            }.toString()

            var (code, body) = request(
                "POST",
                "${session.backendUrl.trimEnd('/')}/ai/chat",
                buildPayload(convToUse),
                session.accessToken,
                timeoutMs = 30_000
            )

            if (code == 401) {
                // Backend DB/secret rotated; re-authenticate cleanly and retry without stale convId.
                sessionStore.clearSession()
                session = ensureSession().getOrThrow()
                val retry = request(
                    "POST",
                    "${session.backendUrl.trimEnd('/')}/ai/chat",
                    buildPayload(null),
                    session.accessToken,
                    timeoutMs = 30_000
                )
                code = retry.first
                body = retry.second
            } else if (code == 404 && !convToUse.isNullOrBlank()) {
                // Stale conversation_id from an earlier session; start a fresh conversation.
                sessionStore.setActiveConversationId("")
                val retry = request(
                    "POST",
                    "${session.backendUrl.trimEnd('/')}/ai/chat",
                    buildPayload(null),
                    session.accessToken,
                    timeoutMs = 30_000
                )
                code = retry.first
                body = retry.second
            }

            if (code !in 200..299) error("Chat failed ($code): $body")

            val json = JSONObject(body)
            val returnedConvId = json.optString("conversation_id")
            if (returnedConvId.isNotBlank()) {
                sessionStore.setActiveConversationId(returnedConvId)
            }
            BackendChatResult(
                conversationId = returnedConvId,
                reply = json.optString("reply"),
                providerUsed = json.optString("provider_used", "local"),
                modelUsed = json.optString("model_used", "local_offline"),
                isOffline = json.optBoolean("is_offline", true)
            )
        }
    }

    suspend fun plan(query: String): Result<List<BackendPlanStep>> = withContext(Dispatchers.IO) {
        runCatching {
            val session = ensureSession().getOrThrow()
            val payload = JSONObject().put("query", query)
            val (code, body) = request(
                "POST",
                "${session.backendUrl.trimEnd('/')}/core/plan",
                payload.toString(),
                session.accessToken
            )
            if (code !in 200..299) error("Plan failed ($code): $body")
            val arr = JSONObject(body).optJSONArray("steps") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val argsObj = obj.optJSONObject("args") ?: JSONObject()
                    val argsMap = buildMap<String, Any?> {
                        argsObj.keys().forEach { k -> put(k, argsObj.opt(k)) }
                    }
                    add(
                        BackendPlanStep(
                            command = obj.optString("command"),
                            args = argsMap,
                            requiresConfirmation = obj.optBoolean("requires_confirmation", false)
                        )
                    )
                }
            }
        }
    }

    suspend fun executeCommand(
        command: String,
        args: Map<String, Any?> = emptyMap(),
        confirmed: Boolean = false
    ): Result<BackendExecuteResult> = withContext(Dispatchers.IO) {
        runCatching {
            val session = ensureSession().getOrThrow()
            val argsJson = JSONObject()
            args.forEach { (k, v) -> argsJson.put(k, v) }
            val payload = JSONObject()
                .put("command", command)
                .put("args", argsJson)
                .put("confirmed", confirmed)
            val (code, body) = request(
                "POST",
                "${session.backendUrl.trimEnd('/')}/core/execute",
                payload.toString(),
                session.accessToken
            )
            if (code !in 200..299) error("Execute failed ($code): $body")
            val json = JSONObject(body)
            BackendExecuteResult(
                status = json.optString("status"),
                command = json.optString("command", command),
                requiresConfirmation = json.optBoolean("requires_confirmation", false),
                message = json.optString("message", ""),
                resultJson = json.optJSONObject("result")
            )
        }
    }

    /**
     * Asks the Termux planner for a concrete, verifiable screen plan.
     * Returns an empty list when the goal needs no multi-step automation.
     */
    suspend fun screenPlan(goal: String): Result<List<ScreenStep>> = withContext(Dispatchers.IO) {
        runCatching {
            if (!isReachable()) return@runCatching emptyList()
            val session = ensureSession().getOrThrow()
            val payload = JSONObject().put("goal", goal)
            val (code, body) = request(
                "POST",
                "${session.backendUrl.trimEnd('/')}/core/screen-plan",
                payload.toString(),
                session.accessToken,
                timeoutMs = 4_000
            )
            if (code !in 200..299) return@runCatching emptyList()
            val arr = JSONObject(body).optJSONArray("steps") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    obj.toScreenStep()?.let { add(it) }
                }
            }
        }
    }

    private fun JSONObject.toScreenStep(): ScreenStep? {
        return when (optString("type").uppercase()) {
            "OPEN_APP" -> ScreenStep.OpenApp(
                appName = optString("app_name"),
                packageHint = optString("package").ifBlank { null }
            )
            "OPEN_URL" -> ScreenStep.OpenUrl(
                url = optString("url"),
                browserPackage = optString("browser_package").ifBlank { null }
            )
            "WAIT_FOR_TEXT" -> ScreenStep.WaitForText(
                text = optString("text"),
                timeoutMs = optLong("timeout_ms", 6_000L)
            )
            "TAP_TEXT" -> ScreenStep.TapText(
                text = optString("text"),
                exact = optBoolean("exact", false),
                timeoutMs = optLong("timeout_ms", 5_000L)
            )
            "TYPE_TEXT" -> ScreenStep.TypeText(
                text = optString("text"),
                intoHint = optString("into_hint").ifBlank { null }
            )
            "PRESS_KEY" -> ScreenStep.PressKey(
                when (optString("key").uppercase()) {
                    "BACK" -> ScreenKey.BACK
                    "HOME" -> ScreenKey.HOME
                    "RECENTS" -> ScreenKey.RECENTS
                    else -> ScreenKey.ENTER
                }
            )
            "SCROLL" -> ScreenStep.Scroll(
                direction = if (optString("direction").equals("UP", true)) ScrollDirection.UP else ScrollDirection.DOWN,
                times = optInt("times", 1)
            )
            "WAIT" -> ScreenStep.Wait(optLong("millis", 800L))
            "GO_HOME" -> ScreenStep.GoHome
            else -> null
        }
    }

    suspend fun syncMemory(category: String, key: String, value: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val session = ensureSession().getOrThrow()
                val payload = JSONObject()
                    .put("category", category)
                    .put("key", key)
                    .put("value", value)
                val (code, body) = request(
                    "POST",
                    "${session.backendUrl.trimEnd('/')}/memory",
                    payload.toString(),
                    session.accessToken
                )
                if (code !in 200..299) error("Memory sync failed ($code): $body")
            }
        }

    suspend fun listMemories(): Result<List<MemoryFact>> = withContext(Dispatchers.IO) {
        runCatching {
            val session = ensureSession().getOrThrow()
            val (code, body) = request(
                "GET",
                "${session.backendUrl.trimEnd('/')}/memory",
                null,
                session.accessToken
            )
            if (code !in 200..299) error("Memory list failed ($code): $body")
            val arr = JSONArray(body)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        MemoryFact(
                            category = obj.optString("category"),
                            key = obj.optString("key"),
                            value = obj.optString("value")
                        )
                    )
                }
            }
        }
    }

    /**
     * Supports both the flat Termux backend schema (`access_token`, `user_id`, `username`)
     * and nested `{ "access_token": ..., "user": { "id": ..., "username": ... } }` payloads.
     */
    private suspend fun parseAndSaveAuth(
        body: String,
        baseUrl: String,
        fallbackDisplayName: String = "Boss"
    ): EvaBackendSession {
        val json = JSONObject(body)
        val token = json.getString("access_token")
        val userObj = json.optJSONObject("user")
        val userId = (userObj?.optString("id")?.takeIf { it.isNotBlank() }
            ?: json.optString("user_id").takeIf { it.isNotBlank() }
            ?: json.optString("id"))
        require(userId.isNotBlank()) { "Auth response missing user_id: $body" }

        val username = (userObj?.optString("username")?.takeIf { it.isNotBlank() }
            ?: json.optString("username", ""))
        val displayName = (userObj?.optString("display_name")?.takeIf { it.isNotBlank() }
            ?: json.optString("display_name", "").takeIf { it.isNotBlank() }
            ?: username.ifBlank { fallbackDisplayName })

        cachedBackendUrl = baseUrl.trimEnd('/')
        sessionStore.saveSession(
            accessToken = token,
            userId = userId,
            username = username,
            displayName = displayName
        )
        return EvaBackendSession(
            backendUrl = cachedBackendUrl,
            accessToken = token,
            userId = userId,
            username = username,
            displayName = displayName
        )
    }

    private fun request(
        method: String,
        urlString: String,
        jsonBody: String?,
        bearerToken: String?,
        timeoutMs: Int = 5000
    ): Pair<Int, String> {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("Accept", "application/json")
            if (!bearerToken.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
            if (jsonBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        return try {
            if (jsonBody != null) {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(jsonBody) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use(BufferedReader::readText).orEmpty()
            code to text
        } finally {
            conn.disconnect()
        }
    }

    private companion object {
        const val HEALTH_CACHE_MS = 20_000L
        const val HEALTH_FAIL_CACHE_MS = 1_500L
    }
}
