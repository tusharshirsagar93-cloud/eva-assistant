package com.eva.assistant.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eva.assistant.core.data.network.NetworkMonitor
import com.eva.assistant.core.data.preferences.EvaPreferencesRepository
import com.eva.assistant.core.data.repository.EvaDataRepository
import com.eva.assistant.core.model.ConversationSummary
import com.eva.assistant.core.model.EvaConnectionMode
import com.eva.assistant.core.model.EvaModelOption
import com.eva.assistant.core.model.ReminderItem
import com.eva.assistant.core.model.UserPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val preferences: UserPreferences = UserPreferences(),
    val isOnline: Boolean = true,
    val conversations: List<ConversationSummary> = emptyList(),
    val reminders: List<ReminderItem> = emptyList(),
    val isOnboarded: Boolean = false
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val preferencesRepository: EvaPreferencesRepository,
    private val dataRepository: EvaDataRepository,
    networkMonitor: NetworkMonitor
) : ViewModel() {

    val uiState: StateFlow<HomeUiState> = combine(
        preferencesRepository.preferencesFlow,
        networkMonitor.isOnlineFlow,
        dataRepository.observeConversations(),
        dataRepository.observeReminders(),
        preferencesRepository.isOnboardedFlow
    ) { prefs, online, convos, reminders, onboarded ->
        HomeUiState(
            preferences = prefs,
            isOnline = online,
            conversations = convos,
            reminders = reminders,
            isOnboarded = onboarded
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = HomeUiState()
    )

    fun continueAsGuest() {
        viewModelScope.launch {
            preferencesRepository.setOnboarded(onboarded = true, userName = "Boss", isGuest = true)
        }
    }

    fun completeGoogleSignIn(displayName: String) {
        viewModelScope.launch {
            preferencesRepository.setOnboarded(
                onboarded = true,
                userName = displayName.ifBlank { "Boss" },
                isGuest = false
            )
        }
    }

    fun toggleConnectionMode() {
        viewModelScope.launch {
            val current = uiState.value.preferences.connectionMode
            val next = if (current == EvaConnectionMode.OFFLINE_ONLY) {
                EvaConnectionMode.AUTO
            } else {
                EvaConnectionMode.OFFLINE_ONLY
            }
            preferencesRepository.setConnectionMode(next)
        }
    }

    fun selectModel(model: EvaModelOption) {
        viewModelScope.launch {
            preferencesRepository.setModel(model)
        }
    }

    fun deleteConversation(id: Long) {
        viewModelScope.launch {
            dataRepository.deleteConversation(id)
        }
    }

    fun toggleReminder(id: Long, completed: Boolean) {
        viewModelScope.launch {
            dataRepository.toggleReminder(id, completed)
        }
    }
}
