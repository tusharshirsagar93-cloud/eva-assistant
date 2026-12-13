package com.eva.assistant.core.data.ai

import com.eva.assistant.core.ai.AiStreamEvent
import com.eva.assistant.core.ai.CloudAiEngine
import com.eva.assistant.core.ai.EvaLanguageDetector
import com.eva.assistant.core.ai.OfflineAiEngine
import com.eva.assistant.core.data.network.NetworkMonitor
import com.eva.assistant.core.data.preferences.EvaPreferencesRepository
import com.eva.assistant.core.data.remote.EvaBackendClient
import com.eva.assistant.core.model.ChatMessage
import com.eva.assistant.core.model.EvaConnectionMode
import com.eva.assistant.core.model.EvaLanguage
import com.eva.assistant.core.model.EvaModelOption
import com.eva.assistant.core.model.MemoryFact
import com.eva.assistant.core.model.UserPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single source of truth for EVA's intelligence routing.
 *
 * Rules:
 * - Zero API key required: when no Gemini API key / Custom AI URL is configured
 *   (or in OFFLINE_ONLY / AUTO), EVA routes cleanly to the Termux backend
 *   (127.0.0.1:8765 -> Qwen2.5) and on-device OfflineEngine without complaining
 *   about missing Google keys or falsely claiming internet is down.
 * - Cloud Gemini is only used when the user explicitly provides a key / proxy
 *   and selects AUTO or ONLINE_ONLY.
 * - In ONLINE_ONLY, genuine API/auth/network errors are surfaced clearly instead
 *   of falling back to a false "internet uplabdh nahi hai" message.
 */
@Singleton
class EvaAiRouter @Inject constructor(
    private val cloudAiEngine: CloudAiEngine,
    private val offlineAiEngine: OfflineAiEngine,
    private val backendClient: EvaBackendClient,
    private val networkMonitor: NetworkMonitor,
    private val preferencesRepository: EvaPreferencesRepository
) {

    sealed class RouteEvent {
        /** Clears any partial text previously streamed (used before a fallback). */
        data object Reset : RouteEvent()
        data class Partial(val accumulated: String) : RouteEvent()
        data class Completed(
            val text: String,
            val isOffline: Boolean,
            val modelUsed: String,
            val usedCloud: Boolean
        ) : RouteEvent()

        /** Only emitted when every provider failed; [text] is already user-friendly. */
        data class Exhausted(val text: String) : RouteEvent()
    }

    fun respond(
        prompt: String,
        history: List<ChatMessage>,
        memories: List<MemoryFact>,
        language: EvaLanguage,
        modelOption: EvaModelOption,
        mode: EvaConnectionMode = EvaConnectionMode.AUTO,
        concise: Boolean = false
    ): Flow<RouteEvent> = channelFlow {
        val prefs = preferencesRepository.preferencesFlow.first()
        val online = networkMonitor.isCurrentlyOnline()
        val detected = EvaLanguageDetector.detect(prompt, language)

        val effectiveMode = if (mode != EvaConnectionMode.AUTO) mode else prefs.connectionMode
        val hasUserCloudConfig = prefs.geminiApiKey.isNotBlank() || prefs.customAiEndpointUrl.isNotBlank()
        val localReachable = backendClient.isReachable()

        when (effectiveMode) {
            EvaConnectionMode.OFFLINE_ONLY -> {
                val local = askTermux(prompt, prefs, detected.code, concise)
                if (local != null) {
                    send(local)
                    return@channelFlow
                }
                sendOfflineFallback(prompt, language, localModeActive = true)
            }

            EvaConnectionMode.AUTO -> {
                if (hasUserCloudConfig && online) {
                    val cloudResult = askCloud(prompt, history, memories, language, modelOption) { accumulated ->
                        send(RouteEvent.Partial(accumulated))
                    }
                    when (cloudResult) {
                        is CloudOutcome.Success -> {
                            send(cloudResult.event)
                            return@channelFlow
                        }
                        is CloudOutcome.Failed -> {
                            send(RouteEvent.Reset)
                            val local = askTermux(prompt, prefs, detected.code, concise)
                            if (local != null) {
                                send(local)
                                return@channelFlow
                            }
                            if (localReachable) {
                                sendOfflineFallback(prompt, language, localModeActive = true)
                            } else {
                                send(
                                    RouteEvent.Completed(
                                        text = cloudResult.message,
                                        isOffline = false,
                                        modelUsed = "Gemini Error",
                                        usedCloud = false
                                    )
                                )
                            }
                            return@channelFlow
                        }
                    }
                }

                // Default zero-key path: Termux backend (127.0.0.1:8765 -> Qwen2.5) first.
                val local = askTermux(prompt, prefs, detected.code, concise)
                if (local != null) {
                    send(local)
                    return@channelFlow
                }
                sendOfflineFallback(prompt, language, localModeActive = !online || !hasUserCloudConfig)
            }

            EvaConnectionMode.ONLINE_ONLY -> {
                if (!hasUserCloudConfig && !cloudAiEngine.isConfigured()) {
                    send(
                        RouteEvent.Completed(
                            text = missingKeyGuidance(detected.code),
                            isOffline = false,
                            modelUsed = "Cloud Config",
                            usedCloud = false
                        )
                    )
                    return@channelFlow
                }

                // Attempt cloud directly so real API/key/network errors are reported accurately
                // instead of blaming NetworkMonitor falsely.
                val cloudResult = askCloud(prompt, history, memories, language, modelOption) { accumulated ->
                    send(RouteEvent.Partial(accumulated))
                }
                when (cloudResult) {
                    is CloudOutcome.Success -> {
                        send(cloudResult.event)
                        return@channelFlow
                    }
                    is CloudOutcome.Failed -> {
                        send(RouteEvent.Reset)
                        if (!online) {
                            val local = askTermux(prompt, prefs, detected.code, concise)
                            if (local != null) {
                                send(local)
                                return@channelFlow
                            }
                        }
                        send(
                            RouteEvent.Completed(
                                text = cloudResult.message,
                                isOffline = !online,
                                modelUsed = "Gemini Error",
                                usedCloud = false
                            )
                        )
                        return@channelFlow
                    }
                }
            }
        }
    }

    private suspend fun kotlinx.coroutines.channels.ProducerScope<RouteEvent>.sendOfflineFallback(
        prompt: String,
        language: EvaLanguage,
        localModeActive: Boolean
    ) {
        val offline = runCatching {
            offlineAiEngine.processCommandOrQuery(prompt, language)
        }.getOrElse {
            com.eva.assistant.core.ai.OfflineResponse(
                replyText = if (localModeActive) {
                    "Boss, local Termux AI server (port 8765) isn't responding right now. Start Termux EVA backend for Qwen chat, or use voice commands."
                } else {
                    "Boss, I couldn't reach an AI backend right now. Start the Termux backend on port 8765 or check your network."
                }
            )
        }
        send(
            RouteEvent.Completed(
                text = offline.replyText,
                isOffline = true,
                modelUsed = "Offline Engine",
                usedCloud = false
            )
        )
    }

    private fun missingKeyGuidance(langCode: String): String = when (langCode) {
        "ru" -> "Босс, выбран режим Online (Gemini), но ключ Gemini API или AI Proxy не указан в Настройках. Введите ключ или переключитесь на Auto (Hybrid) / Offline (Local)."
        "hi" -> "बॉस, Online (Gemini) मोड के लिए Settings में Gemini API key या Custom AI URL डालें, या Auto (Hybrid) / Offline (Local) मोड चुनें।"
        "hinglish" -> "Boss, Online (Gemini) mode ke liye Settings mein apna Gemini API key ya Custom AI URL daalein, ya Auto (Hybrid) / Offline (Local) mode chunein."
        else -> "Boss, Online (Gemini) mode needs a Gemini API key or Custom AI URL in Settings — or switch to Auto (Hybrid) / Offline (Local) for zero-key Termux AI."
    }

    private suspend fun askTermux(
        prompt: String,
        prefs: UserPreferences,
        detectedLangCode: String,
        concise: Boolean
    ): RouteEvent.Completed? {
        val providerOverride = if (prefs.connectionMode == EvaConnectionMode.OFFLINE_ONLY) "local" else null
        val result = backendClient.chat(
            message = prompt,
            providerOverride = providerOverride,
            concise = concise,
            languageHint = detectedLangCode
        ).getOrNull() ?: return null
        if (result.reply.isBlank()) return null
        return RouteEvent.Completed(
            text = result.reply,
            isOffline = result.isOffline,
            modelUsed = "EVA Core (${result.modelUsed.ifBlank { "local" }})",
            usedCloud = false
        )
    }

    private sealed class CloudOutcome {
        data class Success(val event: RouteEvent.Completed) : CloudOutcome()
        data class Failed(val message: String) : CloudOutcome()
    }

    private suspend fun askCloud(
        prompt: String,
        history: List<ChatMessage>,
        memories: List<MemoryFact>,
        language: EvaLanguage,
        modelOption: EvaModelOption,
        onPartial: suspend (String) -> Unit
    ): CloudOutcome {
        var completed: RouteEvent.Completed? = null
        var lastError: String? = null
        val finished = withTimeoutOrNull(CLOUD_TIMEOUT_MS) {
            try {
                cloudAiEngine.streamResponse(
                    prompt = prompt,
                    history = history,
                    memories = memories,
                    language = language,
                    modelOption = modelOption
                ).collect { event ->
                    when (event) {
                        is AiStreamEvent.PartialText -> onPartial(event.accumulated)
                        is AiStreamEvent.Completed -> {
                            completed = RouteEvent.Completed(
                                text = event.fullText,
                                isOffline = event.isOffline,
                                modelUsed = event.modelUsed,
                                usedCloud = true
                            )
                        }
                        is AiStreamEvent.Error -> lastError = event.message
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastError = t.localizedMessage ?: t.javaClass.simpleName
            }
            true
        }
        completed?.let { return CloudOutcome.Success(it) }
        val reason = if (finished == null) {
            "Gemini request timed out after 20 seconds. Check your connection or switch to Auto (Hybrid)."
        } else {
            lastError ?: "Gemini did not return a response."
        }
        return CloudOutcome.Failed(reason)
    }

    private companion object {
        const val CLOUD_TIMEOUT_MS = 20_000L
    }
}
