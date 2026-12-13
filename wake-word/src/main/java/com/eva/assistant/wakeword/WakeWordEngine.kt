package com.eva.assistant.wakeword

import kotlinx.coroutines.flow.StateFlow

enum class WakeWordStatus {
    STOPPED,
    LISTENING,
    TRIGGERED,
    PERMISSION_MISSING,
    ERROR
}

interface WakeWordEngine {
    val engineName: String
    val status: StateFlow<WakeWordStatus>
    val energyLevel: StateFlow<Float>

    fun start(onPotentialWakeWord: () -> Unit)
    fun stop()
}
