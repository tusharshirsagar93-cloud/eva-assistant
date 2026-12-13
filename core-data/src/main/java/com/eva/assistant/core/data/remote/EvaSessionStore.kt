package com.eva.assistant.core.data.remote

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.evaBackendSessionStore by preferencesDataStore(name = "eva_backend_session")

data class EvaBackendSession(
    val backendUrl: String = DEFAULT_BACKEND_URL,
    val accessToken: String = "",
    val userId: String = "",
    val username: String = "",
    val displayName: String = "",
    val activeConversationId: String = ""
) {
    val isAuthenticated: Boolean get() = accessToken.isNotBlank() && userId.isNotBlank()

    companion object {
        const val DEFAULT_BACKEND_URL = "http://127.0.0.1:8765"
    }
}

@Singleton
class EvaSessionStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val BACKEND_URL = stringPreferencesKey("backend_url")
        val ACCESS_TOKEN = stringPreferencesKey("access_token")
        val USER_ID = stringPreferencesKey("user_id")
        val USERNAME = stringPreferencesKey("username")
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val ACTIVE_CONVERSATION_ID = stringPreferencesKey("active_conversation_id")
    }

    val sessionFlow: Flow<EvaBackendSession> = context.evaBackendSessionStore.data.map { prefs ->
        EvaBackendSession(
            backendUrl = prefs[Keys.BACKEND_URL]?.takeIf { it.isNotBlank() }
                ?: EvaBackendSession.DEFAULT_BACKEND_URL,
            accessToken = prefs[Keys.ACCESS_TOKEN] ?: "",
            userId = prefs[Keys.USER_ID] ?: "",
            username = prefs[Keys.USERNAME] ?: "",
            displayName = prefs[Keys.DISPLAY_NAME] ?: "",
            activeConversationId = prefs[Keys.ACTIVE_CONVERSATION_ID] ?: ""
        )
    }

    suspend fun current(): EvaBackendSession = sessionFlow.first()

    suspend fun setBackendUrl(url: String) {
        val cleaned = url.trim().trimEnd('/')
        if (cleaned.isBlank()) return
        context.evaBackendSessionStore.edit { it[Keys.BACKEND_URL] = cleaned }
    }

    suspend fun saveSession(
        accessToken: String,
        userId: String,
        username: String,
        displayName: String
    ) {
        context.evaBackendSessionStore.edit {
            it[Keys.ACCESS_TOKEN] = accessToken
            it[Keys.USER_ID] = userId
            it[Keys.USERNAME] = username
            it[Keys.DISPLAY_NAME] = displayName
        }
    }

    suspend fun setActiveConversationId(conversationId: String) {
        context.evaBackendSessionStore.edit {
            it[Keys.ACTIVE_CONVERSATION_ID] = conversationId
        }
    }

    suspend fun clearSession() {
        context.evaBackendSessionStore.edit {
            it.remove(Keys.ACCESS_TOKEN)
            it.remove(Keys.USER_ID)
            it.remove(Keys.USERNAME)
            it.remove(Keys.DISPLAY_NAME)
            it.remove(Keys.ACTIVE_CONVERSATION_ID)
        }
    }
}
