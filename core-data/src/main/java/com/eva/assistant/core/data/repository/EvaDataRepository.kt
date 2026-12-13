package com.eva.assistant.core.data.repository

import com.eva.assistant.core.data.local.dao.ConversationDao
import com.eva.assistant.core.data.local.dao.MemoryDao
import com.eva.assistant.core.data.local.dao.NoteDao
import com.eva.assistant.core.data.local.dao.ReminderDao
import com.eva.assistant.core.data.local.entity.ConversationEntity
import com.eva.assistant.core.data.local.entity.MemoryFactEntity
import com.eva.assistant.core.data.local.entity.MessageEntity
import com.eva.assistant.core.data.local.entity.NoteEntity
import com.eva.assistant.core.data.local.entity.ReminderEntity
import com.eva.assistant.core.model.ChatMessage
import com.eva.assistant.core.model.ConversationSummary
import com.eva.assistant.core.model.MemoryFact
import com.eva.assistant.core.model.MessageRole
import com.eva.assistant.core.model.NoteItem
import com.eva.assistant.core.model.PromptMode
import com.eva.assistant.core.model.ReminderItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EvaDataRepository @Inject constructor(
    private val conversationDao: ConversationDao,
    private val memoryDao: MemoryDao,
    private val noteDao: NoteDao,
    private val reminderDao: ReminderDao
) {
    fun observeConversations(): Flow<List<ConversationSummary>> =
        conversationDao.observeConversations().map { list ->
            list.map {
                ConversationSummary(
                    id = it.id,
                    title = it.title,
                    lastMessagePreview = it.lastMessagePreview,
                    updatedAtMillis = it.updatedAtMillis,
                    mode = runCatching { PromptMode.valueOf(it.mode) }.getOrDefault(PromptMode.CHAT)
                )
            }
        }

    suspend fun createConversation(title: String, mode: PromptMode = PromptMode.CHAT): Long {
        return conversationDao.insertConversation(
            ConversationEntity(
                title = title,
                lastMessagePreview = "",
                updatedAtMillis = System.currentTimeMillis(),
                mode = mode.name
            )
        )
    }

    suspend fun renameConversation(id: Long, title: String) =
        conversationDao.renameConversation(id, title)

    suspend fun deleteConversation(id: Long) =
        conversationDao.deleteConversation(id)

    suspend fun clearAllConversations() =
        conversationDao.clearAllConversations()

    fun observeMessages(conversationId: Long): Flow<List<ChatMessage>> =
        conversationDao.observeMessages(conversationId).map { list ->
            list.map { it.toDomain() }
        }

    suspend fun getMessagesOnce(conversationId: Long): List<ChatMessage> =
        conversationDao.getMessagesOnce(conversationId).map { it.toDomain() }

    suspend fun addMessage(message: ChatMessage): Long {
        val id = conversationDao.insertMessage(
            MessageEntity(
                conversationId = message.conversationId,
                role = message.role.name,
                content = message.content,
                timestampMillis = message.timestampMillis,
                isOffline = message.isOffline,
                modelUsed = message.modelUsed
            )
        )
        conversationDao.updatePreview(
            id = message.conversationId,
            preview = message.content.take(90),
            updatedAt = message.timestampMillis
        )
        return id
    }

    fun observeMemories(): Flow<List<MemoryFact>> =
        memoryDao.observeMemories().map { list ->
            list.map { MemoryFact(it.id, it.category, it.key, it.value, it.updatedAtMillis) }
        }

    suspend fun getMemoriesOnce(): List<MemoryFact> =
        memoryDao.getMemoriesOnce().map { MemoryFact(it.id, it.category, it.key, it.value, it.updatedAtMillis) }

    suspend fun saveMemory(category: String, key: String, value: String): Long =
        memoryDao.upsertMemory(
            MemoryFactEntity(
                category = category,
                key = key,
                value = value,
                updatedAtMillis = System.currentTimeMillis()
            )
        )

    suspend fun updateMemory(fact: MemoryFact) =
        memoryDao.updateMemory(
            MemoryFactEntity(
                id = fact.id,
                category = fact.category,
                key = fact.key,
                value = fact.value,
                updatedAtMillis = System.currentTimeMillis()
            )
        )

    suspend fun deleteMemory(id: Long) = memoryDao.deleteMemory(id)
    suspend fun clearAllMemories() = memoryDao.clearAllMemories()

    fun observeNotes(): Flow<List<NoteItem>> =
        noteDao.observeNotes().map { list ->
            list.map { NoteItem(it.id, it.title, it.content, it.createdAtMillis) }
        }

    suspend fun saveNote(title: String, content: String): Long =
        noteDao.insertNote(NoteEntity(title = title, content = content, createdAtMillis = System.currentTimeMillis()))

    suspend fun deleteNote(id: Long) = noteDao.deleteNote(id)

    fun observeReminders(): Flow<List<ReminderItem>> =
        reminderDao.observeReminders().map { list ->
            list.map { ReminderItem(it.id, it.title, it.triggerTimeMillis, it.isCompleted) }
        }

    suspend fun saveReminder(title: String, triggerTimeMillis: Long): Long =
        reminderDao.insertReminder(ReminderEntity(title = title, triggerTimeMillis = triggerTimeMillis))

    suspend fun toggleReminder(id: Long, completed: Boolean) =
        reminderDao.setCompleted(id, completed)

    suspend fun deleteReminder(id: Long) = reminderDao.deleteReminder(id)

    private fun MessageEntity.toDomain() = ChatMessage(
        id = id,
        conversationId = conversationId,
        role = runCatching { MessageRole.valueOf(role) }.getOrDefault(MessageRole.ASSISTANT),
        content = content,
        timestampMillis = timestampMillis,
        isOffline = isOffline,
        modelUsed = modelUsed
    )
}
