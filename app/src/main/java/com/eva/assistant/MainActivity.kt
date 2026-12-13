package com.eva.assistant

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.lifecycle.lifecycleScope
import com.eva.assistant.core.data.preferences.EvaPreferencesRepository
import com.eva.assistant.core.ui.theme.EvaTheme
import com.eva.assistant.navigation.EvaNavHost
import com.eva.assistant.service.EvaListeningService
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var preferencesRepository: EvaPreferencesRepository

    private var authStatusMessage by mutableStateOf<String?>(null)

    /** Monotonic trigger so every new wake intent re-runs navigation, even within the same millisecond. */
    private var wakeTriggerAt by mutableLongStateOf(0L)
    private var autoStartVoice by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        handleLaunchIntent(intent)

        lifecycleScope.launch {
            val prefs = preferencesRepository.preferencesFlow.first()
            autoStartVoice = prefs.autoStartVoiceOnLaunch
        }

        setContent {
            EvaTheme {
                EvaNavHost(
                    wakeTriggerAt = wakeTriggerAt,
                    autoStartVoiceOnLaunch = autoStartVoice,
                    authStatusMessage = authStatusMessage,
                    onRequestGoogleSignIn = { onSuccess, onFailure ->
                        launchGoogleSignIn(onSuccess, onFailure)
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
    }

    /**
     * A wake-word service launch and the system ASSIST gesture both route straight to Voice.
     * Because the activity is singleTop, this must also work while the app is already open.
     */
    private fun handleLaunchIntent(intent: Intent?) {
        val fromWake = intent?.getBooleanExtra(EvaListeningService.EXTRA_WAKE_TRIGGERED, false) == true
        val fromAssist = intent?.action == Intent.ACTION_ASSIST
        if (fromWake || fromAssist) {
            wakeTriggerAt = maxOf(System.currentTimeMillis(), wakeTriggerAt + 1L)
            intent?.removeExtra(EvaListeningService.EXTRA_WAKE_TRIGGERED)
        }
    }

    private fun launchGoogleSignIn(
        onSuccess: (String) -> Unit,
        onFailure: (String) -> Unit
    ) {
        val isTemplateFirebase = runCatching {
            FirebaseApp.getInstance().options.applicationId.contains("000000000000")
        }.getOrDefault(true)

        if (isTemplateFirebase) {
            val msg = "Google Sign-In requires your Firebase google-services.json. Use Continue as Guest for now."
            authStatusMessage = msg
            onFailure(msg)
            return
        }

        lifecycleScope.launch {
            runCatching {
                val webClientId = resources.getIdentifier("default_web_client_id", "string", packageName)
                    .takeIf { it != 0 }
                    ?.let { getString(it) }
                    ?: error("Missing default_web_client_id from google-services.json")

                val googleIdOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(webClientId)
                    .build()

                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(googleIdOption)
                    .build()

                val credentialManager = CredentialManager.create(this@MainActivity)
                val result = credentialManager.getCredential(this@MainActivity, request)
                val googleCred = GoogleIdTokenCredential.createFrom(result.credential.data)
                val firebaseCred = GoogleAuthProvider.getCredential(googleCred.idToken, null)
                FirebaseAuth.getInstance().signInWithCredential(firebaseCred)
                googleCred.displayName ?: "Boss"
            }.onSuccess { name ->
                authStatusMessage = null
                onSuccess(name)
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Google Sign-In cancelled. You can continue as Guest."
                authStatusMessage = msg
                onFailure(msg)
            }
        }
    }
}
