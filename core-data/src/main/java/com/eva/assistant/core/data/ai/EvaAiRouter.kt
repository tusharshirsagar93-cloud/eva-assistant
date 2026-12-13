package com.eva.assistant.core.data.ai

import com.eva.assistant.core.ai.AiStreamEvent
import com.eva.assistant.core.ai.CloudAiEngine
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single source of truth for EVA's intelligence routing.
 *
 * Priority (AUTO):
 *   1. Reachable Termux backend (127.0.0.1:8765) — local llama.cpp, no cloud keys
 *   2. Firebase Gemini, only when the network is up and Firebase is configured
 *   3. On-device offline command engine
 *
 * Any cloud failure or timeout silently falls back to steps 1 -> 3, so the raw
 * "Something went wrong while trying to deserialize..." text never reaches the user.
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
        mode: EvaConnectionMode = EvaConnectionMode.AUTO
    ): Flow<RouteEvent> = channelFlow {
        val prefs = preferencesRepository.preferencesFlow.first()
        val online = networkMonitor.isCurrentlyOnline()
        val cloudConfigured = cloudAiEngine.isConfigured()
        val localReachable = backendClient.isReachable()

        val effectiveMode = when {
            mode != EvaConnectionMode.AUTO -> mode
            else -> prefs.connectionMode
        }

        val tryLocalFirst = when (effectiveMode) {
            EvaConnectionMode.OFFLINE_ONLY -> true
            EvaConnectionMode.AUTO -> localReachable
            EvaConnectionMode.ONLINE_ONLY -> false
        }

        if (tryLocalFirst) {
            val local = askTermux(prompt, prefs)
            if (local != null) {
                send(local)
                return@channelFlow
            }
        }

        val allowCloud = cloudConfigured && online && effectiveMode != EvaConnectionMode.OFFLINE_ONLY
        if (allowCloud) {
            val cloudResult = askCloud(prompt, history, memories, language, modelOption) { accumulated ->
                send(RouteEvent.Partial(accumulated))
            }
            when (cloudResult) {
                is CloudOutcome.Success -> {
                    send(cloudResult.event)
                    return@channelFlow
                }
                is CloudOutcome.Failed -> {
                    // If partial text was streamed, clear it before the local reply.
                    send(RouteEvent.Reset)
                    val local = askTermux(prompt, prefs)
                    if (local != null) {
                        send(local)
                        return@channelFlow
                    }
                    val offline = offlineAiEngine.processCommandOrQuery(prompt, language)
                    send(
                        RouteEvent.Completed(
                            text = offline.replyText,
                            isOffline = true,
                            modelUsed = "Offline Engine",
                            usedCloud = false
                        )
                    )
                    return@channelFlow
                }
            }
        }

        if (!tryLocalFirst) {
            val local = askTermux(prompt, prefs)
            if (local != null) {
                send(local)
                return@channelFlow
            }
        }

        val offline = runCatching {
            offlineAiEngine.processCommandOrQuery(prompt, language)
        }.getOrElse {
            com.eva.assistant.core.ai.OfflineResponse(
                replyText = if (online) {
                    "I couldn't reach Gemini or the local EVA core, Boss. Please check the Termux backend on port 8765."
                } else {
                    "Boss, I'm offline and the local EVA core isn't running. Start the Termux backend on port 8765, or use basic device commands."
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

    private suspend fun askTermux(prompt: String, prefs: UserPreferences): RouteEvent.Completed? {
        val result = backendClient.chat(prompt).getOrNull() ?: return null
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
        val reason = if (finished == null) "timed out" else (lastError ?: "no response")
        return CloudOutcome.Failed(reason)
    }

    private companion object {
        const val CLOUD_TIMEOUT_MS = 18_000L
    }
}
