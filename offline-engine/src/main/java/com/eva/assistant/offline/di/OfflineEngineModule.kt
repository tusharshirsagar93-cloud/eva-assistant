package com.eva.assistant.offline.di

import com.eva.assistant.core.ai.OfflineAiEngine
import com.eva.assistant.offline.LocalCommandProcessor
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class OfflineEngineModule {
    @Binds
    @Singleton
    abstract fun bindOfflineAiEngine(impl: LocalCommandProcessor): OfflineAiEngine
}
