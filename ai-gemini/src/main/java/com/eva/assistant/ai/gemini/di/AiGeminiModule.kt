package com.eva.assistant.ai.gemini.di

import com.eva.assistant.ai.gemini.FirebaseGeminiEngine
import com.eva.assistant.core.ai.CloudAiEngine
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class AiGeminiModule {
    @Binds
    @Singleton
    abstract fun bindCloudAiEngine(impl: FirebaseGeminiEngine): CloudAiEngine
}
