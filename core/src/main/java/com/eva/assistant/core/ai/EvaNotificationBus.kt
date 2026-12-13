package com.eva.assistant.core.ai

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A notification mirrored from the on-device NotificationListenerService. */
data class EvaNotificationInfo(
    val key: String,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val postedAtMillis: Long,
    val isOngoing: Boolean = false,
    val isClearable: Boolean = true
)

/**
 * In-memory notification inbox shared by the app process. Nothing is uploaded:
 * the listener service writes here, and EVA reads it only when the user asks.
 */
object EvaNotificationBus {

    private const val MAX_ITEMS = 120

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _notifications = MutableStateFlow<List<EvaNotificationInfo>>(emptyList())
    val notifications: StateFlow<List<EvaNotificationInfo>> = _notifications.asStateFlow()

    fun setConnected(connected: Boolean) {
        _isConnected.value = connected
    }

    fun record(info: EvaNotificationInfo) {
        if (info.title.isBlank() && info.text.isBlank()) return
        _notifications.value = buildList {
            add(info)
            addAll(_notifications.value.filterNot { it.key == info.key })
        }.take(MAX_ITEMS)
    }

    fun remove(key: String) {
        _notifications.value = _notifications.value.filterNot { it.key == key }
    }

    fun clear() {
        _notifications.value = emptyList()
    }

    fun recent(limit: Int = 10): List<EvaNotificationInfo> =
        _notifications.value.sortedByDescending { it.postedAtMillis }.take(limit)

    /**
     * Compact, speakable digest. The caller decides whether to read it aloud.
     */
    fun digest(limit: Int = 8): String {
        val items = recent(limit)
        if (items.isEmpty()) {
            return if (_isConnected.value) {
                "No new notifications, Boss."
            } else {
                "Notification access is off, Boss. Turn on EVA in Settings > Notifications access."
            }
        }
        return items.joinToString(separator = "\n") { item ->
            val app = item.appLabel.ifBlank { item.packageName }
            val body = listOf(item.title, item.text)
                .filter { it.isNotBlank() }
                .joinToString(" — ")
            "• $app: $body"
        }
    }
}
