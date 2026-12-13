package com.eva.assistant.core.ai

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-wide bridge between the UI/automation layer and the optional
 * [android.accessibilityservice.AccessibilityService] in the app module.
 *
 * The service owns a single handler; everything else only publishes/observes state.
 */
object EvaAccessibilityBridge {
    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    /** Latest screen snapshot, refreshed by CaptureScreen / plan progress. */
    private val _screenText = MutableStateFlow("")
    val screenText: StateFlow<String> = _screenText.asStateFlow()

    private val _planProgress = MutableStateFlow<ScreenPlanProgress?>(null)
    val planProgress: StateFlow<ScreenPlanProgress?> = _planProgress.asStateFlow()

    private var handler: ((AccessibilityTask) -> Boolean)? = null

    fun attach(taskHandler: (AccessibilityTask) -> Boolean) {
        handler = taskHandler
        _isConnected.value = true
    }

    fun detach() {
        handler = null
        _isConnected.value = false
        _planProgress.value = null
    }

    fun perform(command: AccessibilityCommand): Boolean {
        return handler?.invoke(AccessibilityTask.Global(command)) ?: false
    }

    fun performTask(task: AccessibilityTask): Boolean {
        return handler?.invoke(task) ?: false
    }

    /** Starts a multi-step plan; returns false when the accessibility service is not connected. */
    fun startPlan(goal: String, steps: List<ScreenStep>): Boolean {
        if (steps.isEmpty()) return false
        return performTask(AccessibilityTask.RunPlan(goal, steps))
    }

    /**
     * Requests a fresh hierarchy dump and returns the most recent snapshot.
     * The accessibility service publishes synchronously for small hierarchies.
     */
    fun captureScreen(maxChars: Int = 4_000): String {
        performTask(AccessibilityTask.CaptureScreen(maxChars))
        return _screenText.value
    }

    fun publishScreenText(text: String) {
        _screenText.value = text
    }

    fun publishProgress(progress: ScreenPlanProgress?) {
        _planProgress.value = progress
    }

    fun clearPlanProgress() {
        _planProgress.value = null
    }
}
