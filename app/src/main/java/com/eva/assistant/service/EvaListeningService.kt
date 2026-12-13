package com.eva.assistant.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.eva.assistant.MainActivity
import com.eva.assistant.R
import com.eva.assistant.core.data.preferences.EvaPreferencesRepository
import com.eva.assistant.wakeword.WakeWordEngine
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class EvaListeningService : Service() {

    @Inject lateinit var wakeWordEngine: WakeWordEngine
    @Inject lateinit var preferencesRepository: EvaPreferencesRepository

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var lastWakeHandledAt = 0L
    private var inForeground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PAUSE_LISTENING) {
            wakeWordEngine.stop()
            stopForegroundCompat()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_STOP_LISTENING) {
            serviceScope.launch {
                preferencesRepository.setBackgroundListeningEnabled(false)
            }
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasMic) {
            serviceScope.launch {
                preferencesRepository.setBackgroundListeningEnabled(false)
            }
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        val started = startAsForeground()
        if (!started) {
            // Android 14+ can refuse a microphone foreground service started from the
            // background even when started from BOOT_COMPLETED. Ask the user to tap once.
            postStartPrompt()
            stopSelf()
            return START_NOT_STICKY
        }

        wakeWordEngine.start {
            handleWakeWord()
        }

        return START_STICKY
    }

    private fun startAsForeground(): Boolean {
        val notification = buildListeningNotification()
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            inForeground = true
            true
        }.getOrElse {
            inForeground = false
            false
        }
    }

    /**
     * Wake word is allowed to open the UI only when EVA has "Display over other apps"
     * (Android 10+ background activity-start restriction). Otherwise it posts a
     * heads-up notification the user can tap.
     */
    private fun handleWakeWord() {
        val now = System.currentTimeMillis()
        if (now - lastWakeHandledAt < WAKE_DEBOUNCE_MS) return
        lastWakeHandledAt = now

        val canOpenUi = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || Settings.canDrawOverlays(this)
        if (canOpenUi) {
            val openVoiceIntent = Intent(this, MainActivity::class.java).apply {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_LAUNCHER)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(EXTRA_WAKE_TRIGGERED, true)
            }
            val opened = runCatching { startActivity(openVoiceIntent) }.isSuccess
            if (opened) return
        }
        postWakeNotification()
    }

    override fun onDestroy() {
        wakeWordEngine.stop()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun stopSelfCleanly() {
        wakeWordEngine.stop()
        stopForegroundCompat()
        stopSelf()
    }

    private fun stopForegroundCompat() {
        if (inForeground) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
            inForeground = false
        }
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java)

        val listening = NotificationChannel(
            CHANNEL_ID,
            "EVA Background Listening",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows when EVA is actively listening for Hey EVA"
            setShowBadge(false)
        }
        manager.createNotificationChannel(listening)

        val alerts = NotificationChannel(
            ALERT_CHANNEL_ID,
            "EVA Wake & Startup",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Wake-word and start-listening prompts"
            setShowBadge(true)
        }
        manager.createNotificationChannel(alerts)
    }

    private fun buildListeningNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, EvaListeningService::class.java).apply { action = ACTION_STOP_LISTENING },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_eva_launcher)
            .setContentTitle("EVA is listening")
            .setContentText("Say \"Hey EVA\" anytime, Boss")
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "Stop Listening", stopIntent)
            .build()
    }

    private fun postWakeNotification() {
        val openVoiceIntent = PendingIntent.getActivity(
            this,
            WAKE_NOTIFICATION_ID,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(EXTRA_WAKE_TRIGGERED, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_eva_launcher)
            .setContentTitle("Yes Boss, I'm listening")
            .setContentText("Tap to open EVA and talk.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openVoiceIntent)
            .build()
        if (NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            NotificationManagerCompat.from(this).notify(WAKE_NOTIFICATION_ID, notification)
        }
    }

    private fun postStartPrompt() {
        postStartPrompt(this)
    }

    companion object {
        const val CHANNEL_ID = "eva_listening_channel"
        const val ALERT_CHANNEL_ID = "eva_alerts_channel"
        const val NOTIFICATION_ID = 4001
        const val WAKE_NOTIFICATION_ID = 4002
        const val START_PROMPT_NOTIFICATION_ID = 4003
        const val ACTION_STOP_LISTENING = "com.eva.assistant.action.STOP_LISTENING"
        const val ACTION_PAUSE_LISTENING = "com.eva.assistant.action.PAUSE_LISTENING"
        const val EXTRA_WAKE_TRIGGERED = "extra_wake_triggered"
        private const val WAKE_DEBOUNCE_MS = 2_000L

        fun start(context: Context) {
            val intent = Intent(context, EvaListeningService::class.java)
            runCatching { ContextCompat.startForegroundService(context, intent) }
                .onFailure { postStartPrompt(context) }
        }

        fun pause(context: Context) {
            val intent = Intent(context, EvaListeningService::class.java).apply {
                action = ACTION_PAUSE_LISTENING
            }
            runCatching { context.startService(intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, EvaListeningService::class.java).apply {
                action = ACTION_STOP_LISTENING
            }
            runCatching { context.startService(intent) }
        }

        /**
         * Android 14 blocks microphone foreground services started from the background
         * (including BOOT_COMPLETED) unless the app holds a while-in-use exemption.
         * The overlay permission is the practical, user-grantable exemption for EVA.
         */
        fun canStartMicForeground(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
            return Settings.canDrawOverlays(context)
        }

        fun postStartPrompt(context: Context) {
            val openAppIntent = PendingIntent.getActivity(
                context,
                START_PROMPT_NOTIFICATION_ID,
                Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(EXTRA_WAKE_TRIGGERED, true)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            createAlertChannel(context)
            val notification = NotificationCompat.Builder(context, ALERT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_eva_launcher)
                .setContentTitle("Tap to start EVA listening")
                .setContentText("Android needs one tap after a reboot before the mic can start.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(openAppIntent)
                .build()
            if (NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                NotificationManagerCompat.from(context).notify(START_PROMPT_NOTIFICATION_ID, notification)
            }
        }

        private fun createAlertChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    ALERT_CHANNEL_ID,
                    "EVA Wake & Startup",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Wake-word and start-listening prompts"
                    setShowBadge(true)
                }
            )
        }
    }
}
