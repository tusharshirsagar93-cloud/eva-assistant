package com.eva.assistant.ai.gemini

import android.content.Context
import com.eva.assistant.core.ai.AiStreamEvent
import com.eva.assistant.core.ai.CloudAiEngine
import com.eva.assistant.core.ai.EvaLanguageDetector
import com.eva.assistant.core.data.preferences.EvaPreferencesRepository
import com.eva.assistant.core.model.ChatMessage
import com.eva.assistant.core.model.EvaConstants
import com.eva.assistant.core.model.EvaLanguage
import com.eva.assistant.core.model.EvaModelOption
import com.eva.assistant.core.model.MemoryFact
import com.eva.assistant.core.model.MessageRole
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.content
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FirebaseGeminiEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesRepository: EvaPreferencesRepository
) : CloudAiEngine {

    private fun isFirebaseLinked(): Boolean {
        return runCatching {
            val app = FirebaseApp.getInstance()
            val appId = app.options.applicationId
            appId.isNotBlank() && !appId.contains("000000000000")
        }.getOrDefault(false)
    }

    override fun isConfigured(): Boolean {
        val prefs = runCatching {
            kotlinx.coroutines.runBlocking { preferencesRepository.preferencesFlow.first() }
        }.getOrNull()
        if (prefs != null && (prefs.geminiApiKey.isNotBlank() || prefs.customAiEndpointUrl.isNotBlank())) {
            return true
        }
        return isFirebaseLinked()
    }

    override fun streamResponse(
        prompt: String,
        history: List<ChatMessage>,
        memories: List<MemoryFact>,
        language: EvaLanguage,
        modelOption: EvaModelOption
    ): Flow<AiStreamEvent> = flow {
        val prefs = preferencesRepository.preferencesFlow.first()
        val geminiKey = prefs.geminiApiKey.trim()
        val customUrl = prefs.customAiEndpointUrl.trim()
        val customKey = prefs.customAiApiKey.trim()
        val customModel = prefs.customAiModelName.trim().ifBlank { "gpt-4o-mini" }

        val memoryBlock = if (memories.isNotEmpty()) {
            "\n\nUser-approved memories:\n" + memories.take(12).joinToString("\n") {
                "- [${it.category}] ${it.key}: ${it.value}"
            }
        } else {
            ""
        }

        val detected = EvaLanguageDetector.detect(prompt, language)
        val languageInstruction =
            "\nDetected user language/script: ${detected.llmDirective}. " +
                "STRICTLY reply in ${detected.llmDirective} matching the user's exact script."

        val fullSystemPrompt = EvaConstants.SYSTEM_INSTRUCTION + languageInstruction + memoryBlock

        // 1. Direct Gemini REST API when the user saved a Gemini API key in Settings.
        if (geminiKey.isNotBlank()) {
            if (!isValidGeminiApiKeyFormat(geminiKey)) {
                emit(
                    AiStreamEvent.Error(
                        message = "Boss, the saved Gemini API key format looks invalid (no spaces, usually starts with 'AIza' and 25+ chars). Update it in Settings.",
                        recoverable = true
                    )
                )
                return@flow
            }
            val directReply = callGeminiRestApi(
                apiKey = geminiKey,
                modelId = modelOption.modelId,
                systemPrompt = fullSystemPrompt,
                history = history,
                prompt = prompt
            )
            directReply.fold(
                onSuccess = { text ->
                    emit(
                        AiStreamEvent.Completed(
                            fullText = text,
                            isOffline = false,
                            modelUsed = modelOption.displayName
                        )
                    )
                },
                onFailure = { err ->
                    // Fallback to custom OpenAI-compatible proxy if the user also configured one.
                    if (customUrl.isNotBlank()) {
                        val proxyReply = callOpenAiCompatible(
                            endpointUrl = customUrl,
                            apiKey = customKey,
                            model = customModel,
                            systemPrompt = fullSystemPrompt,
                            history = history,
                            prompt = prompt
                        )
                        if (proxyReply.isSuccess) {
                            emit(
                                AiStreamEvent.Completed(
                                    fullText = proxyReply.getOrThrow(),
                                    isOffline = false,
                                    modelUsed = "$customModel (Proxy)"
                                )
                            )
                            return@flow
                        }
                    }
                    emit(
                        AiStreamEvent.Error(
                            message = err.message ?: "Gemini API request failed.",
                            recoverable = true
                        )
                    )
                }
            )
            return@flow
        }

        // 2. Custom OpenAI-compatible proxy when configured without a Gemini key.
        if (customUrl.isNotBlank()) {
            val customReply = callOpenAiCompatible(
                endpointUrl = customUrl,
                apiKey = customKey,
                model = customModel,
                systemPrompt = fullSystemPrompt,
                history = history,
                prompt = prompt
            )
            customReply.fold(
                onSuccess = { text ->
                    emit(AiStreamEvent.Completed(fullText = text, isOffline = false, modelUsed = customModel))
                },
                onFailure = { err ->
                    emit(AiStreamEvent.Error(message = err.localizedMessage ?: "Custom AI endpoint error.", recoverable = true))
                }
            )
            return@flow
        }

        // 3. Firebase AI Logic fallback (only when linked and user selected Online mode).
        if (!isFirebaseLinked()) {
            emit(
                AiStreamEvent.Error(
                    message = "No Gemini API key or Custom AI Proxy configured in Settings.",
                    recoverable = true
                )
            )
            return@flow
        }

        val firebaseOutcome = runCatching {
            val systemContent = content { text(fullSystemPrompt) }
            val model = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                modelName = modelOption.modelId,
                systemInstruction = systemContent
            )
            val chatHistory: List<Content> = history
                .filter { it.role == MessageRole.USER || it.role == MessageRole.ASSISTANT }
                .takeLast(16)
                .map { msg ->
                    content(role = if (msg.role == MessageRole.USER) "user" else "model") {
                        text(msg.content)
                    }
                }

            val chat = model.startChat(history = chatHistory)
            val accumulated = StringBuilder()

            withTimeout(15_000L) {
                chat.sendMessageStream(prompt).collect { chunk ->
                    val piece = chunk.text ?: ""
                    if (piece.isNotEmpty()) {
                        accumulated.append(piece)
                        emit(AiStreamEvent.PartialText(delta = piece, accumulated = accumulated.toString()))
                    }
                }
            }

            val finalText = accumulated.toString().ifBlank {
                "Yes Boss, I'm here. Could you rephrase that?"
            }
            emit(
                AiStreamEvent.Completed(
                    fullText = finalText,
                    isOffline = false,
                    modelUsed = modelOption.displayName
                )
            )
        }

        if (firebaseOutcome.isFailure) {
            val throwable = firebaseOutcome.exceptionOrNull()
            val friendly = when {
                throwable?.message?.contains("429") == true ||
                    throwable?.message?.contains("quota", ignoreCase = true) == true ->
                    "Gemini API quota limit reached right now, Boss. Retry shortly or enter your own API key in Settings."
                throwable?.message?.contains("AppCheck", ignoreCase = true) == true ->
                    "Firebase App Check rejected this debug build. Enter your Gemini API key directly in Settings -> Gemini Live & API."
                throwable?.message?.contains("deserialize", ignoreCase = true) == true ->
                    "Gemini could not decode the response for model ${modelOption.modelId}."
                throwable?.message?.contains("not found", ignoreCase = true) == true ||
                    throwable?.message?.contains("404") == true ->
                    "Gemini model ${modelOption.modelId} is not enabled for this Firebase project, Boss."
                else -> throwable?.localizedMessage
                    ?: "Firebase Gemini failed. Enter your Gemini API key in Settings or switch to Auto (Hybrid)."
            }
            emit(AiStreamEvent.Error(message = friendly, recoverable = true))
        }
    }

    private suspend fun callGeminiRestApi(
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        prompt: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val endpoint =
                "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent?key=$apiKey"
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12_000
                readTimeout = 20_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
            }
            try {
                val contents = JSONArray().apply {
                    history.filter { it.role == MessageRole.USER || it.role == MessageRole.ASSISTANT }
                        .takeLast(14)
                        .forEach { msg ->
                            put(
                                JSONObject()
                                    .put("role", if (msg.role == MessageRole.USER) "user" else "model")
                                    .put("parts", JSONArray().put(JSONObject().put("text", msg.content)))
                            )
                        }
                    put(
                        JSONObject()
                            .put("role", "user")
                            .put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                    )
                }

                val body = JSONObject()
                    .put(
                        "systemInstruction",
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
                    )
                    .put("contents", contents)
                    .put(
                        "generationConfig",
                        JSONObject()
                            .put("temperature", 0.7)
                    )

                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(body.toString())
                }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val responseText = stream?.bufferedReader(Charsets.UTF_8)?.use(BufferedReader::readText).orEmpty()

                if (code !in 200..299) {
                    val apiError = runCatching {
                        JSONObject(responseText).optJSONObject("error")?.optString("message")
                    }.getOrNull().orEmpty()
                    val reason = when {
                        code == 400 && apiError.contains("API key", ignoreCase = true) ->
                            "Gemini rejected your API key ($apiError). Verify your key in Settings."
                        code == 401 || code == 403 ->
                            "Gemini authorization failed ($code): ${apiError.ifBlank { "API key invalid or Generative Language API not enabled." }}"
                        code == 404 ->
                            "Gemini model '$modelId' was not found ($code): ${apiError.ifBlank { "Try another model in Settings." }}"
                        code == 429 ->
                            "Gemini rate limit / quota exceeded (429): ${apiError.ifBlank { "Try again shortly or switch to local Termux." }}"
                        else -> "Gemini API error ($code): ${apiError.ifBlank { responseText.take(180) }}"
                    }
                    error(reason)
                }

                val json = JSONObject(responseText)
                val candidates = json.optJSONArray("candidates")
                val parts = candidates?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                val reply = buildString {
                    if (parts != null) {
                        for (i in 0 until parts.length()) {
                            append(parts.optJSONObject(i)?.optString("text").orEmpty())
                        }
                    }
                }.trim()
                reply.ifBlank { "Yes Boss, I'm here." }
            } catch (e: UnknownHostException) {
                error("Cannot resolve generativelanguage.googleapis.com — check DNS/VPN or internet access.")
            } catch (e: IOException) {
                error("Network connection to Gemini failed: ${e.localizedMessage ?: "I/O error"}")
            } finally {
                conn.disconnect()
            }
        }
    }

    private suspend fun callOpenAiCompatible(
        endpointUrl: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        prompt: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedUrl = if (endpointUrl.endsWith("/chat/completions")) {
                endpointUrl
            } else {
                endpointUrl.trimEnd('/') + "/chat/completions"
            }
            val conn = (URL(normalizedUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 30000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                if (apiKey.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $apiKey")
                }
            }

            try {
                val messages = JSONArray().apply {
                    put(JSONObject().put("role", "system").put("content", systemPrompt))
                    history.filter { it.role == MessageRole.USER || it.role == MessageRole.ASSISTANT }
                        .takeLast(12)
                        .forEach { msg ->
                            put(
                                JSONObject()
                                    .put("role", if (msg.role == MessageRole.USER) "user" else "assistant")
                                    .put("content", msg.content)
                            )
                        }
                    put(JSONObject().put("role", "user").put("content", prompt))
                }

                val body = JSONObject()
                    .put("model", model)
                    .put("messages", messages)
                    .put("temperature", 0.7)

                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(body.toString())
                }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val responseText = stream?.bufferedReader(Charsets.UTF_8)?.use(BufferedReader::readText).orEmpty()
                if (code !in 200..299) {
                    error("HTTP $code: $responseText")
                }

                val json = JSONObject(responseText)
                val content = json.getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content")
                    .trim()
                content.ifBlank { "Yes Boss, I'm here." }
            } finally {
                conn.disconnect()
            }
        }
    }

    companion object {
        fun isValidGeminiApiKeyFormat(rawKey: String): Boolean {
            val k = rawKey.trim()
            if (k.length < 20 || k.any { it.isWhitespace() }) return false
            return k.startsWith("AIza") || k.length >= 28
        }
    }
}
