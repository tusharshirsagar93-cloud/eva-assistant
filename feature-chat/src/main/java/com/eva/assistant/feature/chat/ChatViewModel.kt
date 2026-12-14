package com.eva.assistant.feature.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eva.assistant.core.ai.AutomationExecutionResult
import com.eva.assistant.core.ai.AutomationRequest
import com.eva.assistant.core.ai.EvaActionTagParser
import com.eva.assistant.core.data.ai.EvaAiRouter
import com.eva.assistant.core.data.network.NetworkMonitor
import com.eva.assistant.core.data.preferences.EvaPreferencesRepository
import com.eva.assistant.core.data.repository.EvaDataRepository
import com.eva.assistant.core.model.ChatMessage
import com.eva.assistant.core.model.MessageRole
import com.eva.assistant.core.model.PromptMode
import com.eva.assistant.core.model.UserPreferences
import com.eva.assistant.feature.automation.SafeActionExecutor
import com.eva.assistant.offline.LocalCommandProcessor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ChatUiState(
    val conversationId: Long? = null,
    val messages: List<ChatMessage> = emptyList(),
    val streamingText: String = "",
    val isGenerating: Boolean = false,
    val isOnline: Boolean = true,
    val preferences: UserPreferences = UserPreferences(),
    val pendingConfirmation: AutomationRequest? = null,
    val pendingConfirmationPrompt: String = ""
)

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val dataRepository: EvaDataRepository,
    private val preferencesRepository: EvaPreferencesRepository,
    private val networkMonitor: NetworkMonitor,
    private val aiRouter: EvaAiRouter,
    private val localCommandProcessor: LocalCommandProcessor,
    private val actionExecutor: SafeActionExecutor
) : ViewModel() {

    private val activeConversationId = MutableStateFlow<Long?>(null)
    private val streamingText = MutableStateFlow("")
    private val isGenerating = MutableStateFlow(false)
    private val pendingConfirmation = MutableStateFlow<AutomationRequest?>(null)
    private val pendingConfirmationPrompt = MutableStateFlow("")

    private var streamJob: Job? = null

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val messagesFlow = activeConversationId.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else dataRepository.observeMessages(id)
    }

    val uiState: StateFlow<ChatUiState> = combine(
        activeConversationId,
        messagesFlow,
        streamingText,
        isGenerating,
        networkMonitor.isOnlineFlow,
        preferencesRepository.preferencesFlow,
        pendingConfirmation,
        pendingConfirmationPrompt
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        ChatUiState(
            conversationId = values[0] as Long?,
            messages = values[1] as List<ChatMessage>,
            streamingText = values[2] as String,
            isGenerating = values[3] as Boolean,
            isOnline = values[4] as Boolean,
            preferences = values[5] as UserPreferences,
            pendingConfirmation = values[6] as AutomationRequest?,
            pendingConfirmationPrompt = values[7] as String
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ChatUiState()
    )

    fun loadConversation(conversationId: Long?) {
        activeConversationId.value = conversationId
    }

    fun sendMessage(rawPrompt: String, mode: PromptMode = PromptMode.CHAT) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty() || isGenerating.value) return

        streamJob?.cancel()
        streamJob = viewModelScope.launch {
            isGenerating.value = true
            streamingText.value = ""

            val convId = activeConversationId.value ?: run {
                val title = prompt.take(42)
                val newId = dataRepository.createConversation(title, mode)
                activeConversationId.value = newId
                newId
            }

            dataRepository.addMessage(
                ChatMessage(
                    conversationId = convId,
                    role = MessageRole.USER,
                    content = prompt
                )
            )

            // 1. Check safe device automation commands first
            val automation = localCommandProcessor.parseAutomationCommand(prompt)
            if (automation != null) {
                val execResult = actionExecutor.execute(automation, userConfirmed = false)
                if (execResult.requiresConfirmation && execResult.pendingRequest != null) {
                    pendingConfirmation.value = execResult.pendingRequest
                    pendingConfirmationPrompt.value = execResult.message
                }
                dataRepository.addMessage(
                    ChatMessage(
                        conversationId = convId,
                        role = MessageRole.ASSISTANT,
                        content = execResult.message,
                        isOffline = true,
                        modelUsed = "Local Automation"
                    )
                )
                isGenerating.value = false
                return@launch
            }

            val prefs = preferencesRepository.preferencesFlow.first()
            val history = dataRepository.getMessagesOnce(convId).dropLast(1)
            val memories = if (prefs.memoryEnabled) dataRepository.getMemoriesOnce() else emptyList()

            val modePrefix = when (mode) {
                PromptMode.WRITE -> "[Write Mode] "
                PromptMode.SEARCH -> "[Search & Summarize Mode] "
                PromptMode.RESEARCH -> "[Deep Research Mode] "
                PromptMode.VISUALISE -> "[Visualise / Design Concept Mode] "
                PromptMode.ANALYSE -> "[Analytical Breakdown Mode] "
                PromptMode.CHAT -> ""
            }

            try {
                aiRouter.respond(
                    prompt = modePrefix + prompt,
                    history = history,
                    memories = memories,
                    language = prefs.preferredLanguage,
                    modelOption = prefs.selectedModel
                ).collect { event ->
                    when (event) {
                        is EvaAiRouter.RouteEvent.Partial -> {
                            // Strip half-written [ACTION:...] tags from the live bubble.
                            streamingText.value = EvaActionTagParser.sanitize(event.accumulated)
                        }
                        is EvaAiRouter.RouteEvent.Reset -> {
                            streamingText.value = ""
                        }
                        is EvaAiRouter.RouteEvent.Completed -> {
                            streamingText.value = ""
                            val parsed = EvaActionTagParser.parse(event.text)
                            var confirmation: AutomationExecutionResult? = null
                            var lastFailure: AutomationExecutionResult? = null
                            parsed.actions.forEach { action ->
                                val result = actionExecutor.execute(action, userConfirmed = false)
                                if (result.requiresConfirmation) {
                                    confirmation = result
                                } else if (!result.success) {
                                    lastFailure = result
                                }
                            }
                            if (confirmation?.pendingRequest != null) {
                                pendingConfirmation.value = confirmation?.pendingRequest
                                pendingConfirmationPrompt.value = confirmation?.message.orEmpty()
                            }
                            val reply = when {
                                lastFailure != null && confirmation == null -> lastFailure?.message.orEmpty()
                                parsed.text.isNotBlank() -> parsed.text
                                else -> confirmation?.message
                                    ?: if (parsed.actions.isNotEmpty()) "Done, Boss." else event.text
                            }
                            dataRepository.addMessage(
                                ChatMessage(
                                    conversationId = convId,
                                    role = MessageRole.ASSISTANT,
                                    content = reply,
                                    isOffline = event.isOffline,
                                    modelUsed = event.modelUsed
                                )
                            )
                        }
                        is EvaAiRouter.RouteEvent.Exhausted -> {
                            streamingText.value = ""
                            dataRepository.addMessage(
                                ChatMessage(
                                    conversationId = convId,
                                    role = MessageRole.ASSISTANT,
                                    content = event.text,
                                    isOffline = true,
                                    modelUsed = "Fallback"
                                )
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                streamingText.value = ""
                dataRepository.addMessage(
                    ChatMessage(
                        conversationId = convId,
                        role = MessageRole.ASSISTANT,
                        content = "Boss, I couldn't reach any AI engine. Check the Termux backend on port 8765.",
                        isOffline = true,
                        modelUsed = "Fallback"
                    )
                )
            } finally {
                isGenerating.value = false
            }
        }
    }

    fun confirmPendingAction(approved: Boolean) {
        val req = pendingConfirmation.value
        val convId = activeConversationId.value
        pendingConfirmation.value = null
        pendingConfirmationPrompt.value = ""

        if (req == null || convId == null) return

        viewModelScope.launch {
            val reply = if (approved) {
                actionExecutor.execute(req, userConfirmed = true).message
            } else {
                "Action cancelled, Boss."
            }
            dataRepository.addMessage(
                ChatMessage(
                    conversationId = convId,
                    role = MessageRole.ASSISTANT,
                    content = reply,
                    isOffline = true,
                    modelUsed = "Local Automation"
                )
            )
        }
    }
}
