package com.eva.assistant.core.data.di

import android.content.Context
import androidx.room.Room
import com.eva.assistant.core.data.local.EvaDatabase
import com.eva.assistant.core.data.local.dao.ConversationDao
import com.eva.assistant.core.data.local.dao.MemoryDao
import com.eva.assistant.core.data.local.dao.NoteDao
import com.eva.assistant.core.data.local.dao.ReminderDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    @Provides
    @Singleton
    fun provideEvaDatabase(@ApplicationContext context: Context): EvaDatabase =
        Room.databaseBuilder(context, EvaDatabase::class.java, "eva_assistant.db")
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    fun provideConversationDao(db: EvaDatabase): ConversationDao = db.conversationDao()

    @Provides
    fun provideMemoryDao(db: EvaDatabase): MemoryDao = db.memoryDao()

    @Provides
    fun provideNoteDao(db: EvaDatabase): NoteDao = db.noteDao()

    @Provides
    fun provideReminderDao(db: EvaDatabase): ReminderDao = db.reminderDao()
}
