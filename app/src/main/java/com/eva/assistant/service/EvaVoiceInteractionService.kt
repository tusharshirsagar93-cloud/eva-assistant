package com.eva.assistant.service

import android.service.voice.VoiceInteractionService

/**
 * Optional Android VoiceInteractionService integration for users who set EVA
 * as their device's default digital assistant in Android System Settings.
 */
class EvaVoiceInteractionService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
    }
}
