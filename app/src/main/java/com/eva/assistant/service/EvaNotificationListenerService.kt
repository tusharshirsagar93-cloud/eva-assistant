package com.eva.assistant.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.eva.assistant.core.ai.EvaNotificationBus
import com.eva.assistant.core.ai.EvaNotificationInfo

/**
 * Clean, opt-in notification access. EVA only appears under
 * Settings > Notifications > Device & app notifications once the user enables it,
 * and notification content stays in process memory (never uploaded).
 */
class EvaNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        EvaNotificationBus.setConnected(true)
        runCatching {
            activeNotifications?.forEach { record(it) }
        }
    }

    override fun onListenerDisconnected() {
        EvaNotificationBus.setConnected(false)
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        record(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val key = sbn?.key ?: return
        EvaNotificationBus.remove(key)
    }

    private fun record(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return

        val notification = sbn.notification ?: return
        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val body = listOf(bigText, text, subText).firstOrNull { it.isNotBlank() }.orEmpty()

        if (title.isBlank() && body.isBlank()) return

        val appLabel = runCatching {
            val info = packageManager.getApplicationInfo(sbn.packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrDefault(sbn.packageName)

        EvaNotificationBus.record(
            EvaNotificationInfo(
                key = sbn.key ?: "${sbn.packageName}:${sbn.id}",
                packageName = sbn.packageName,
                appLabel = appLabel,
                title = title,
                text = body,
                postedAtMillis = sbn.postTime,
                isOngoing = sbn.isOngoing,
                isClearable = sbn.isClearable
            )
        )
    }
}
