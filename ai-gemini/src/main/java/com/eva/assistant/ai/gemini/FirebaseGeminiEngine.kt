package com.eva.assistant.ai.gemini

import android.content.Context
import com.eva.assistant.core.ai.AiStreamEvent
import com.eva.assistant.core.ai.CloudAiEngine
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
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FirebaseGeminiEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesRepository: EvaPreferencesRepository
) : CloudAiEngine {

    override fun isConfigured(): Boolean {
        return runCatching {
            val app = FirebaseApp.getInstance()
            val appId = app.options.applicationId
            appId.isNotBlank() && !appId.contains("000000000000")
        }.getOrDefault(false)
    }

    override fun streamResponse(
        prompt: String,
        history: List<ChatMessage>,
        memories: List<MemoryFact>,
        language: EvaLanguage,
        modelOption: EvaModelOption
    ): Flow<AiStreamEvent> = flow {
        val prefs = preferencesRepository.preferencesFlow.first()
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

        val languageInstruction = when (language) {
            EvaLanguage.ENGLISH -> "\nRespond in clear, natural English."
            EvaLanguage.HINDI -> "\nRespond primarily in natural Hindi (Devanagari script or conversational Hindi)."
            EvaLanguage.HINGLISH -> "\nRespond naturally in Hinglish or match the user's English/Hindi mix."
            EvaLanguage.RUSSIAN -> "\nRespond naturally in fluent, conversational Russian (Cyrillic script)."
        }

        val fullSystemPrompt = EvaConstants.SYSTEM_INSTRUCTION + languageInstruction + memoryBlock

        if (!isConfigured()) {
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
            emit(
                AiStreamEvent.Error(
                    message = "Firebase AI Logic is not yet linked. Add google-services.json or configure a Custom AI Proxy in Settings.",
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
            // Automatic fallback to Custom / Russian-accessible OpenAI-compatible endpoint if configured
            if (customUrl.isNotBlank()) {
                val fallback = callOpenAiCompatible(
                    endpointUrl = customUrl,
                    apiKey = customKey,
                    model = customModel,
                    systemPrompt = fullSystemPrompt,
                    history = history,
                    prompt = prompt
                )
                fallback.fold(
                    onSuccess = { text ->
                        emit(AiStreamEvent.Completed(fullText = text, isOffline = false, modelUsed = "$customModel (Proxy)"))
                        return@flow
                    },
                    onFailure = { /* fall through to friendly error */ }
                )
            }

            val friendly = when {
                throwable?.message?.contains("429") == true ||
                    throwable?.message?.contains("quota", ignoreCase = true) == true ->
                    "Gemini API quota limit reached right now, Boss. Switching or retrying shortly."
                throwable?.message?.contains("AppCheck", ignoreCase = true) == true ->
                    "Firebase App Check verification failed. Register your debug token or release Play Integrity in Firebase Console."
                throwable?.message?.contains("deserialize", ignoreCase = true) == true ->
                    "Gemini could not decode the response for model ${modelOption.modelId}. Check that the model ID is enabled for this Firebase project."
                throwable?.message?.contains("not found", ignoreCase = true) == true ||
                    throwable?.message?.contains("404") == true ->
                    "Gemini model ${modelOption.modelId} is not available for this project, Boss."
                language == EvaLanguage.RUSSIAN ->
                    "Не удалось подключиться к серверу Gemini (возможно, ограничение сети в регионе). Вы можете указать рабочий AI Proxy в Настройках или использовать офлайн-команды."
                else -> throwable?.localizedMessage ?: "Unable to reach Gemini right now."
            }
            emit(AiStreamEvent.Error(message = friendly, recoverable = true))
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
            val responseText = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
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
        }
    }
}
