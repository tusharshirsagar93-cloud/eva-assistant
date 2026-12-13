package com.eva.assistant.core.model

data class ChatMessage(
    val id: Long = 0L,
    val conversationId: Long,
    val role: MessageRole,
    val content: String,
    val timestampMillis: Long = System.currentTimeMillis(),
    val isOffline: Boolean = false,
    val modelUsed: String = ""
)

enum class MessageRole {
    USER,
    ASSISTANT,
    SYSTEM
}

data class ConversationSummary(
    val id: Long,
    val title: String,
    val lastMessagePreview: String,
    val updatedAtMillis: Long,
    val mode: PromptMode = PromptMode.CHAT
)

data class MemoryFact(
    val id: Long = 0L,
    val category: String,
    val key: String,
    val value: String,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class NoteItem(
    val id: Long = 0L,
    val title: String,
    val content: String,
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class ReminderItem(
    val id: Long = 0L,
    val title: String,
    val triggerTimeMillis: Long,
    val isCompleted: Boolean = false
)

data class UserPreferences(
    val wakeWordEnabled: Boolean = true,
    val backgroundListeningEnabled: Boolean = false,
    val preferredLanguage: EvaLanguage = EvaLanguage.HINGLISH,
    val connectionMode: EvaConnectionMode = EvaConnectionMode.AUTO,
    val selectedModel: EvaModelOption = EvaModelOption.GEMINI_4_HYDROGEN,
    val selectedVoiceName: String = "",
    val speechRate: Float = 1.04f,
    val speechPitch: Float = 1.15f,
    val notificationsEnabled: Boolean = true,
    val memoryEnabled: Boolean = true,
    val userName: String = "Boss",
    val isGuest: Boolean = true,
    val customAiEndpointUrl: String = "",
    val customAiApiKey: String = "",
    val customAiModelName: String = "",
    val geminiApiKey: String = "",
    val liveVoiceName: String = "Aoede",
    /** Opens the Voice screen and starts listening as soon as the app launches. */
    val autoStartVoiceOnLaunch: Boolean = true,
    /** Re-arms "Hey EVA" after a reboot (subject to Android 14 foreground-mic rules). */
    val autoStartWakeWordOnBoot: Boolean = true
)
