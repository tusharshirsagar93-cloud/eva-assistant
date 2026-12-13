package com.eva.assistant.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eva.assistant.core.ai.CloudAiEngine
import com.eva.assistant.core.data.network.NetworkMonitor
import com.eva.assistant.core.data.preferences.EvaPreferencesRepository
import com.eva.assistant.core.data.repository.EvaDataRepository
import com.eva.assistant.core.model.EvaConnectionMode
import com.eva.assistant.core.model.EvaLanguage
import com.eva.assistant.core.model.EvaModelOption
import com.eva.assistant.core.model.UserPreferences
import com.eva.assistant.voice.EvaTextToSpeech
import com.eva.assistant.wakeword.WakeWordEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val preferences: UserPreferences = UserPreferences(),
    val isOnline: Boolean = true,
    val isFirebaseConfigured: Boolean = false,
    val availableFemaleVoices: List<String> = emptyList(),
    val wakeWordEngineName: String = ""
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesRepository: EvaPreferencesRepository,
    private val dataRepository: EvaDataRepository,
    networkMonitor: NetworkMonitor,
    cloudAiEngine: CloudAiEngine,
    private val textToSpeech: EvaTextToSpeech,
    wakeWordEngine: WakeWordEngine
) : ViewModel() {

    val uiState: StateFlow<SettingsUiState> = combine(
        preferencesRepository.preferencesFlow,
        networkMonitor.isOnlineFlow,
        textToSpeech.availableFemaleVoices
    ) { prefs, online, voices ->
        SettingsUiState(
            preferences = prefs,
            isOnline = online,
            isFirebaseConfigured = cloudAiEngine.isConfigured(),
            availableFemaleVoices = voices,
            wakeWordEngineName = wakeWordEngine.engineName
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SettingsUiState()
    )

    fun setWakeWordEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setWakeWordEnabled(enabled) }
    }

    fun setBackgroundListeningEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setBackgroundListeningEnabled(enabled) }
    }

    fun setAutoStartVoiceOnLaunch(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAutoStartVoiceOnLaunch(enabled) }
    }

    fun setAutoStartWakeWordOnBoot(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAutoStartWakeWordOnBoot(enabled) }
    }

    fun setLanguage(language: EvaLanguage) {
        viewModelScope.launch { preferencesRepository.setLanguage(language) }
    }

    fun setConnectionMode(mode: EvaConnectionMode) {
        viewModelScope.launch { preferencesRepository.setConnectionMode(mode) }
    }

    fun setModel(model: EvaModelOption) {
        viewModelScope.launch { preferencesRepository.setModel(model) }
    }

    fun setVoiceName(name: String) {
        viewModelScope.launch { preferencesRepository.setVoiceName(name) }
    }

    fun setSpeechRate(rate: Float) {
        viewModelScope.launch { preferencesRepository.setSpeechRate(rate) }
    }

    fun setSpeechPitch(pitch: Float) {
        viewModelScope.launch { preferencesRepository.setSpeechPitch(pitch) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setNotificationsEnabled(enabled) }
    }

    fun setMemoryEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setMemoryEnabled(enabled) }
    }

    fun setCustomAiConfig(endpointUrl: String, apiKey: String, modelName: String) {
        viewModelScope.launch { preferencesRepository.setCustomAiConfig(endpointUrl, apiKey, modelName) }
    }

    fun setGeminiLiveConfig(apiKey: String, liveVoice: String) {
        viewModelScope.launch { preferencesRepository.setGeminiLiveConfig(apiKey, liveVoice) }
    }

    fun testFemaleVoice() {
        val prefs = uiState.value.preferences
        val sampleText = when (prefs.preferredLanguage) {
            EvaLanguage.ENGLISH -> "Yes Boss, I'm ready! This is how I sound."
            EvaLanguage.HINDI -> "जी बॉस, मैं तैयार हूँ! मेरी आवाज़ अब ऐसी सुनाई देती है।"
            EvaLanguage.HINGLISH -> "जी बॉस, मैं रेडी हूँ! मेरी आवाज़ अब ऐसी सुनाई देती है।"
            EvaLanguage.RUSSIAN -> "Да, Босс, я готова! Вот так звучит мой голос на русском языке."
        }
        textToSpeech.speak(
            text = sampleText,
            language = prefs.preferredLanguage,
            voiceName = prefs.selectedVoiceName,
            speechRate = prefs.speechRate,
            speechPitch = prefs.speechPitch
        )
    }

    fun clearAllPrivacyData() {
        viewModelScope.launch {
            dataRepository.clearAllConversations()
            dataRepository.clearAllMemories()
        }
    }
}
