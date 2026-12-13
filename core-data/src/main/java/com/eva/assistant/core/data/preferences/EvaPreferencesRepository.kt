package com.eva.assistant.core.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.eva.assistant.core.model.EvaConnectionMode
import com.eva.assistant.core.model.EvaLanguage
import com.eva.assistant.core.model.EvaModelOption
import com.eva.assistant.core.model.UserPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.evaDataStore by preferencesDataStore(name = "eva_settings")

@Singleton
class EvaPreferencesRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val WAKE_WORD = booleanPreferencesKey("wake_word_enabled")
        val BG_LISTENING = booleanPreferencesKey("bg_listening_enabled")
        val LANGUAGE = stringPreferencesKey("preferred_language")
        val CONNECTION_MODE = stringPreferencesKey("connection_mode")
        val MODEL = stringPreferencesKey("selected_model")
        val VOICE_NAME = stringPreferencesKey("selected_voice_name")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
        val SPEECH_PITCH = floatPreferencesKey("speech_pitch")
        val NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
        val MEMORY_ENABLED = booleanPreferencesKey("memory_enabled")
        val USER_NAME = stringPreferencesKey("user_name")
        val IS_GUEST = booleanPreferencesKey("is_guest")
        val ONBOARDED = booleanPreferencesKey("is_onboarded")
        val CUSTOM_AI_URL = stringPreferencesKey("custom_ai_endpoint_url")
        val CUSTOM_AI_KEY = stringPreferencesKey("custom_ai_api_key")
        val CUSTOM_AI_MODEL = stringPreferencesKey("custom_ai_model_name")
        val GEMINI_API_KEY = stringPreferencesKey("gemini_api_key")
        val LIVE_VOICE_NAME = stringPreferencesKey("live_voice_name")
        val AUTO_START_VOICE = booleanPreferencesKey("auto_start_voice_on_launch")
        val AUTO_START_BOOT = booleanPreferencesKey("auto_start_wake_word_on_boot")
    }

    val preferencesFlow: Flow<UserPreferences> = context.evaDataStore.data.map { prefs ->
        UserPreferences(
            wakeWordEnabled = prefs[Keys.WAKE_WORD] ?: true,
            backgroundListeningEnabled = prefs[Keys.BG_LISTENING] ?: false,
            preferredLanguage = EvaLanguage.entries.firstOrNull { it.code == prefs[Keys.LANGUAGE] }
                ?: EvaLanguage.HINGLISH,
            connectionMode = EvaConnectionMode.entries.firstOrNull { it.name == prefs[Keys.CONNECTION_MODE] }
                ?: EvaConnectionMode.AUTO,
            selectedModel = EvaModelOption.entries.firstOrNull { it.name == prefs[Keys.MODEL] }
                ?: EvaModelOption.entries.firstOrNull { it.modelId == prefs[Keys.MODEL] }
                ?: EvaModelOption.GEMINI_4_HYDROGEN,
            selectedVoiceName = prefs[Keys.VOICE_NAME] ?: "",
            speechRate = prefs[Keys.SPEECH_RATE] ?: 1.04f,
            speechPitch = prefs[Keys.SPEECH_PITCH] ?: 1.15f,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS] ?: true,
            memoryEnabled = prefs[Keys.MEMORY_ENABLED] ?: true,
            userName = prefs[Keys.USER_NAME] ?: "Boss",
            isGuest = prefs[Keys.IS_GUEST] ?: true,
            customAiEndpointUrl = prefs[Keys.CUSTOM_AI_URL] ?: "",
            customAiApiKey = prefs[Keys.CUSTOM_AI_KEY] ?: "",
            customAiModelName = prefs[Keys.CUSTOM_AI_MODEL] ?: "",
            geminiApiKey = prefs[Keys.GEMINI_API_KEY] ?: "",
            liveVoiceName = prefs[Keys.LIVE_VOICE_NAME] ?: "Aoede",
            autoStartVoiceOnLaunch = prefs[Keys.AUTO_START_VOICE] ?: true,
            autoStartWakeWordOnBoot = prefs[Keys.AUTO_START_BOOT] ?: true
        )
    }

    val isOnboardedFlow: Flow<Boolean> = context.evaDataStore.data.map { prefs ->
        prefs[Keys.ONBOARDED] ?: false
    }

    suspend fun setOnboarded(onboarded: Boolean, userName: String = "Boss", isGuest: Boolean = true) {
        context.evaDataStore.edit {
            it[Keys.ONBOARDED] = onboarded
            it[Keys.USER_NAME] = userName
            it[Keys.IS_GUEST] = isGuest
        }
    }

    suspend fun setWakeWordEnabled(enabled: Boolean) {
        context.evaDataStore.edit { it[Keys.WAKE_WORD] = enabled }
    }

    suspend fun setBackgroundListeningEnabled(enabled: Boolean) {
        context.evaDataStore.edit { it[Keys.BG_LISTENING] = enabled }
    }

    suspend fun setAutoStartVoiceOnLaunch(enabled: Boolean) {
        context.evaDataStore.edit { it[Keys.AUTO_START_VOICE] = enabled }
    }

    suspend fun setAutoStartWakeWordOnBoot(enabled: Boolean) {
        context.evaDataStore.edit { it[Keys.AUTO_START_BOOT] = enabled }
    }

    suspend fun setLanguage(language: EvaLanguage) {
        context.evaDataStore.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun setConnectionMode(mode: EvaConnectionMode) {
        context.evaDataStore.edit { it[Keys.CONNECTION_MODE] = mode.name }
    }

    suspend fun setModel(model: EvaModelOption) {
        context.evaDataStore.edit { it[Keys.MODEL] = model.name }
    }

    suspend fun setVoiceName(name: String) {
        context.evaDataStore.edit { it[Keys.VOICE_NAME] = name }
    }

    suspend fun setSpeechRate(rate: Float) {
        context.evaDataStore.edit { it[Keys.SPEECH_RATE] = rate.coerceIn(0.6f, 1.8f) }
    }

    suspend fun setSpeechPitch(pitch: Float) {
        context.evaDataStore.edit { it[Keys.SPEECH_PITCH] = pitch.coerceIn(0.7f, 1.5f) }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.evaDataStore.edit { it[Keys.NOTIFICATIONS] = enabled }
    }

    suspend fun setMemoryEnabled(enabled: Boolean) {
        context.evaDataStore.edit { it[Keys.MEMORY_ENABLED] = enabled }
    }

    suspend fun setCustomAiConfig(endpointUrl: String, apiKey: String, modelName: String) {
        context.evaDataStore.edit {
            it[Keys.CUSTOM_AI_URL] = endpointUrl.trim()
            it[Keys.CUSTOM_AI_KEY] = apiKey.trim()
            it[Keys.CUSTOM_AI_MODEL] = modelName.trim()
        }
    }

    suspend fun setGeminiLiveConfig(apiKey: String, liveVoice: String) {
        context.evaDataStore.edit {
            it[Keys.GEMINI_API_KEY] = apiKey.trim()
            it[Keys.LIVE_VOICE_NAME] = liveVoice.trim().ifBlank { "Aoede" }
        }
    }
}
