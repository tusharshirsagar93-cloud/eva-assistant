package com.eva.assistant.core.ai

import com.eva.assistant.core.model.ChatMessage
import com.eva.assistant.core.model.EvaConnectionMode
import com.eva.assistant.core.model.EvaLanguage
import com.eva.assistant.core.model.EvaModelOption
import com.eva.assistant.core.model.MemoryFact
import kotlinx.coroutines.flow.Flow

sealed class AiStreamEvent {
    data class PartialText(val delta: String, val accumulated: String) : AiStreamEvent()
    data class Completed(val fullText: String, val isOffline: Boolean, val modelUsed: String) : AiStreamEvent()
    data class Error(val message: String, val recoverable: Boolean = true) : AiStreamEvent()
}

interface CloudAiEngine {
    fun isConfigured(): Boolean
    fun streamResponse(
        prompt: String,
        history: List<ChatMessage>,
        memories: List<MemoryFact>,
        language: EvaLanguage,
        modelOption: EvaModelOption
    ): Flow<AiStreamEvent>
}

interface OfflineAiEngine {
    suspend fun processCommandOrQuery(
        input: String,
        language: EvaLanguage
    ): OfflineResponse
}

data class OfflineResponse(
    val replyText: String,
    val handledAsAction: Boolean = false,
    val actionPendingConfirmation: AutomationRequest? = null
)

sealed class AutomationRequest {
    data class OpenApp(val appName: String, val packageHint: String? = null) : AutomationRequest()
    data class CloseApp(val appName: String) : AutomationRequest()
    data class OpenSettings(val section: String? = null) : AutomationRequest()
    data class CreateReminder(val title: String, val hour: Int? = null, val minute: Int? = null) : AutomationRequest()
    data class SaveNote(val title: String, val content: String) : AutomationRequest()

    /**
     * Sets a real system alarm through AlarmClock.ACTION_SET_ALARM.
     * [hour] is always 24-hour (0..23), so execution never depends on AM/PM locale parsing.
     * When [hour] or [minute] is null, EVA opens the Clock alarm setup / prompts for time.
     */
    data class SetAlarm(
        val hour: Int? = null,
        val minute: Int? = null,
        val label: String? = null
    ) : AutomationRequest()

    /** Opens an http(s) URL, optionally pinned to a browser package (for example com.android.chrome). */
    data class OpenUrl(val url: String, val browserPackage: String? = null) : AutomationRequest()

    data class AdjustVolume(val direction: VolumeDirection) : AutomationRequest()
    data class WebSearch(val query: String) : AutomationRequest()
    data class SearchYouTube(val query: String) : AutomationRequest()
    data class PlayYouTube(val query: String) : AutomationRequest()
    data class NavigateTo(val destination: String) : AutomationRequest()
    data class TapOnScreen(val targetText: String) : AutomationRequest()

    /** Executes a multi-step, JARVIS-style screen plan through the accessibility service. */
    data class RunScreenPlan(val goal: String, val steps: List<ScreenStep>) : AutomationRequest()

    data class SetAutomationFlags(
        val autoStartVoiceOnLaunch: Boolean? = null,
        val autoStartWakeWordOnBoot: Boolean? = null
    ) : AutomationRequest()

    data object SkipAd : AutomationRequest()
    data object OpenCarMode : AutomationRequest()
    data class AccessibilityAction(val command: AccessibilityCommand) : AutomationRequest()
    data class DraftWhatsApp(val recipient: String?, val message: String) : AutomationRequest()
    data class SearchLocalFiles(val query: String) : AutomationRequest()
    data object TellTime : AutomationRequest()
    data object TellDate : AutomationRequest()
    data class ReadNotifications(val limit: Int = 8) : AutomationRequest()
    data class SetConnectionMode(val mode: EvaConnectionMode) : AutomationRequest()
    data class SetTorch(val enabled: Boolean) : AutomationRequest()
    data class MakeCall(val target: String) : AutomationRequest()
    data class TypeOnScreen(val text: String, val intoHint: String? = null) : AutomationRequest()
    data object ReadScreen : AutomationRequest()
}

/** One verifiable step of a hands-free screen plan. */
sealed class ScreenStep {
    data class OpenApp(val appName: String, val packageHint: String? = null) : ScreenStep()
    data class OpenUrl(val url: String, val browserPackage: String? = null) : ScreenStep()
    data class WaitForText(val text: String, val timeoutMs: Long = 6_000L) : ScreenStep()
    data class TapText(val text: String, val exact: Boolean = false, val timeoutMs: Long = 5_000L) : ScreenStep()
    data class TypeText(val text: String, val intoHint: String? = null) : ScreenStep()
    data class PressKey(val action: ScreenKey) : ScreenStep()
    data class Scroll(val direction: ScrollDirection, val times: Int = 1) : ScreenStep()
    data class Wait(val millis: Long) : ScreenStep()
    data object GoHome : ScreenStep()

    /** Human-readable form used in progress messages and logs. */
    fun describe(): String = when (this) {
        is OpenApp -> "open $appName"
        is OpenUrl -> "open browser"
        is WaitForText -> "wait for \"$text\""
        is TapText -> "tap \"$text\""
        is TypeText -> "type text"
        is PressKey -> "press ${action.name.lowercase()}"
        is Scroll -> "scroll ${direction.name.lowercase()}"
        is Wait -> "wait ${millis}ms"
        GoHome -> "go home"
    }
}

enum class ScrollDirection { DOWN, UP }

enum class ScreenKey { BACK, HOME, RECENTS, ENTER }

enum class AccessibilityCommand {
    GO_BACK,
    GO_HOME,
    OPEN_RECENTS,
    SCROLL_DOWN,
    SCROLL_UP
}

sealed class AccessibilityTask {
    data class Global(val command: AccessibilityCommand) : AccessibilityTask()
    data class PlayYouTube(val query: String) : AccessibilityTask()
    data class CloseApp(val appName: String) : AccessibilityTask()
    data class TapText(val targetText: String) : AccessibilityTask()
    data class RunPlan(val goal: String, val steps: List<ScreenStep>) : AccessibilityTask()
    data class CaptureScreen(val maxChars: Int = 4_000) : AccessibilityTask()
    data object SkipAd : AccessibilityTask()
    data class TypeText(val text: String, val intoHint: String? = null) : AccessibilityTask()
    data class DraftWhatsApp(val recipient: String, val message: String) : AccessibilityTask()
}

enum class VolumeDirection { UP, DOWN, MUTE }

data class AutomationExecutionResult(
    val success: Boolean,
    val message: String,
    val requiresConfirmation: Boolean = false,
    val pendingRequest: AutomationRequest? = null
)

/** Progress of a running screen plan, published by the accessibility service. */
data class ScreenPlanProgress(
    val goal: String,
    val stepIndex: Int,
    val stepCount: Int,
    val description: String,
    val finished: Boolean = false,
    val success: Boolean = true
)
