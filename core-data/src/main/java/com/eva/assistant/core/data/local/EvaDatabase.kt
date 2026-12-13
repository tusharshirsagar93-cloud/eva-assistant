package com.eva.assistant.core.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.eva.assistant.core.data.local.dao.ConversationDao
import com.eva.assistant.core.data.local.dao.MemoryDao
import com.eva.assistant.core.data.local.dao.NoteDao
import com.eva.assistant.core.data.local.dao.ReminderDao
import com.eva.assistant.core.data.local.entity.ConversationEntity
import com.eva.assistant.core.data.local.entity.MemoryFactEntity
import com.eva.assistant.core.data.local.entity.MessageEntity
import com.eva.assistant.core.data.local.entity.NoteEntity
import com.eva.assistant.core.data.local.entity.ReminderEntity

@Database(
    entities = [
        ConversationEntity::class,
        MessageEntity::class,
        MemoryFactEntity::class,
        NoteEntity::class,
        ReminderEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class EvaDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun memoryDao(): MemoryDao
    abstract fun noteDao(): NoteDao
    abstract fun reminderDao(): ReminderDao
}
