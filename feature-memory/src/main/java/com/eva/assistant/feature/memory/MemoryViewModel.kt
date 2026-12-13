package com.eva.assistant.feature.memory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eva.assistant.core.data.repository.EvaDataRepository
import com.eva.assistant.core.model.MemoryFact
import com.eva.assistant.core.model.NoteItem
import com.eva.assistant.core.model.ReminderItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MemoryUiState(
    val memories: List<MemoryFact> = emptyList(),
    val notes: List<NoteItem> = emptyList(),
    val reminders: List<ReminderItem> = emptyList()
)

@HiltViewModel
class MemoryViewModel @Inject constructor(
    private val repository: EvaDataRepository
) : ViewModel() {

    val uiState: StateFlow<MemoryUiState> = combine(
        repository.observeMemories(),
        repository.observeNotes(),
        repository.observeReminders()
    ) { memories, notes, reminders ->
        MemoryUiState(memories, notes, reminders)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = MemoryUiState()
    )

    fun saveMemory(category: String, key: String, value: String) {
        if (key.isBlank() || value.isBlank()) return
        viewModelScope.launch {
            repository.saveMemory(category.ifBlank { "Preference" }, key.trim(), value.trim())
        }
    }

    fun updateMemory(fact: MemoryFact) {
        viewModelScope.launch { repository.updateMemory(fact) }
    }

    fun deleteMemory(id: Long) {
        viewModelScope.launch { repository.deleteMemory(id) }
    }

    fun deleteNote(id: Long) {
        viewModelScope.launch { repository.deleteNote(id) }
    }

    fun toggleReminder(id: Long, completed: Boolean) {
        viewModelScope.launch { repository.toggleReminder(id, completed) }
    }

    fun deleteReminder(id: Long) {
        viewModelScope.launch { repository.deleteReminder(id) }
    }

    fun clearConversationHistory() {
        viewModelScope.launch { repository.clearAllConversations() }
    }
}
