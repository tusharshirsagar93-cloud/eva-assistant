package com.eva.assistant.core.ai

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Coordinates microphone ownership between foreground Voice / Car Mode sessions
 * and the background wake-word listener so AudioRecord / SpeechRecognizer never
 * collide on the same audio hardware.
 */
object EvaMicCoordinator {

    private val _isForegroundMicActive = MutableStateFlow(false)
    val isForegroundMicActive: StateFlow<Boolean> = _isForegroundMicActive.asStateFlow()

    private val pauseCallbacks = CopyOnWriteArraySet<() -> Unit>()
    private val resumeCallbacks = CopyOnWriteArraySet<() -> Unit>()

    fun registerWakeWordPauseHook(callback: () -> Unit) {
        pauseCallbacks.add(callback)
    }

    fun unregisterWakeWordPauseHook(callback: () -> Unit) {
        pauseCallbacks.remove(callback)
    }

    fun registerWakeWordResumeHook(callback: () -> Unit) {
        resumeCallbacks.add(callback)
    }

    fun unregisterWakeWordResumeHook(callback: () -> Unit) {
        resumeCallbacks.remove(callback)
    }

    fun acquireForegroundMic() {
        _isForegroundMicActive.value = true
        pauseCallbacks.forEach { cb ->
            runCatching { cb.invoke() }
        }
    }

    fun releaseForegroundMic() {
        val wasActive = _isForegroundMicActive.getAndSetFalse()
        if (wasActive || !_isForegroundMicActive.value) {
            resumeCallbacks.forEach { cb ->
                runCatching { cb.invoke() }
            }
        }
    }

    private fun MutableStateFlow<Boolean>.getAndSetFalse(): Boolean {
        val prev = value
        value = false
        return prev
    }
}
