package com.eva.assistant.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.eva.assistant.core.data.preferences.EvaPreferencesRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Re-arms "Hey EVA" after a reboot or an app update.
 *
 * Android 14 does not allow a microphone foreground service to be started from
 * BOOT_COMPLETED. When the user has granted "Display over other apps" we start
 * silently; otherwise we post a single tap-to-start notification. Either way the
 * setting is respected and nothing crashes in the background.
 */
@AndroidEntryPoint
class EvaBootReceiver : BroadcastReceiver() {

    @Inject lateinit var preferencesRepository: EvaPreferencesRepository

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in SUPPORTED_ACTIONS) return

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val prefs = preferencesRepository.preferencesFlow.first()
                if (!prefs.autoStartWakeWordOnBoot || !prefs.wakeWordEnabled) return@launch
                if (EvaListeningService.canStartMicForeground(context)) {
                    EvaListeningService.start(context)
                } else {
                    EvaListeningService.postStartPrompt(context)
                }
            } catch (_: Throwable) {
                // A boot receiver must never crash the process.
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON"
        )
    }
}
