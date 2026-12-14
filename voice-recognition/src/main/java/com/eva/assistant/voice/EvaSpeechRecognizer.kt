package com.eva.assistant.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.eva.assistant.core.ai.EvaMicCoordinator
import com.eva.assistant.core.model.EvaLanguage
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EvaSpeechRecognizer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val audioFocusManager: EvaAudioFocusManager
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private val sessionCounter = AtomicLong(0L)
    private var pendingStartRunnable: Runnable? = null

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _rmsAmplitude = MutableStateFlow(0f)
    val rmsAmplitude: StateFlow<Float> = _rmsAmplitude.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun startListening(
        language: EvaLanguage,
        preferOffline: Boolean,
        allowOnlineFallback: Boolean = true,
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        // Synchronously release any background AudioRecord wake-word session before
        // opening foreground SpeechRecognizer so Google STT never hits busy/error 13.
        EvaMicCoordinator.acquireForegroundMic()

        mainHandler.post {
            pendingStartRunnable?.let { mainHandler.removeCallbacks(it) }
            if (!isAvailable()) {
                onError("Speech recognition service is not available on this device.")
                return@post
            }
            val hadExisting = speechRecognizer != null
            val token = sessionCounter.incrementAndGet()
            destroyRecognizerInternal()
            audioFocusManager.requestListeningFocus()

            startAttempt(
                token = token,
                delayMs = if (hadExisting) 260L else 140L,
                languageTag = language.localeTag,
                preferOffline = preferOffline,
                enableMultiLangDetection = !preferOffline && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
                allowOnlineFallback = allowOnlineFallback,
                fallbackAttempt = 0,
                onResult = onResult,
                onError = onError
            )
        }
    }

    private fun startAttempt(
        token: Long,
        delayMs: Long,
        languageTag: String,
        preferOffline: Boolean,
        enableMultiLangDetection: Boolean,
        allowOnlineFallback: Boolean,
        fallbackAttempt: Int,
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        val startRunnable = Runnable {
            if (token != sessionCounter.get()) return@Runnable
            val recognizer = runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
            if (recognizer == null) {
                audioFocusManager.abandonFocus()
                onError("Reconnecting mic, retrying")
                return@Runnable
            }
            speechRecognizer = recognizer
            _partialText.value = ""

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (token != sessionCounter.get()) return
                    _isListening.value = true
                }

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {
                    if (token != sessionCounter.get()) return
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    _rmsAmplitude.value = normalized
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    if (token != sessionCounter.get()) return
                    _isListening.value = false
                    _rmsAmplitude.value = 0f
                }

                override fun onError(error: Int) {
                    if (token != sessionCounter.get()) return
                    _isListening.value = false
                    _rmsAmplitude.value = 0f
                    destroyRecognizerInternal()

                    // Automatic recovery when Android 13+ language detection or offline pack
                    // raises ERROR_LANGUAGE_NOT_SUPPORTED (12) / ERROR_LANGUAGE_UNAVAILABLE (13).
                    val maxFallbacks = if (allowOnlineFallback) 2 else 1
                if ((error == 12 || error == 13) && fallbackAttempt < maxFallbacks) {
                        val nextPreferOffline = if (allowOnlineFallback) false else preferOffline
                        val nextTag = if (!allowOnlineFallback && preferOffline && languageTag != "en-IN") {
                            "en-IN"
                        } else {
                            languageTag
                        }
                        startAttempt(
                            token = token,
                            delayMs = 280L,
                            languageTag = nextTag,
                            preferOffline = nextPreferOffline,
                            enableMultiLangDetection = false,
                            allowOnlineFallback = allowOnlineFallback,
                            fallbackAttempt = fallbackAttempt + 1,
                            onResult = onResult,
                            onError = onError
                        )
                        return
                    }

                    audioFocusManager.abandonFocus()
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network unavailable for speech; using offline pack"
                        SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that, Boss"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out"
                        SpeechRecognizer.ERROR_CLIENT,
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                        12, 13 -> if (preferOffline) {
                            "Offline voice pack missing. Download it in Phone Settings or switch to Auto mode."
                        } else {
                            "Reconnecting mic, retrying"
                        }
                        11 -> "Reconnecting mic, retrying"
                        else -> "Speech error ($error)"
                    }
                    onError(msg)
                }

                override fun onResults(results: Bundle?) {
                    if (token != sessionCounter.get()) return
                    _isListening.value = false
                    _rmsAmplitude.value = 0f
                    destroyRecognizerInternal()
                    audioFocusManager.abandonFocus()
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val best = matches?.firstOrNull().orEmpty().trim()
                    if (best.isNotEmpty()) {
                        _partialText.value = best
                        onResult(best)
                    } else {
                        onError("Didn't catch that, Boss")
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (token != sessionCounter.get()) return
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (partial.isNotEmpty()) {
                        _partialText.value = partial
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 4500L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3500L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1500L)
                if (enableMultiLangDetection && !preferOffline) {
                    putExtra(EXTRA_ENABLE_LANGUAGE_DETECTION, true)
                    putStringArrayListExtra(
                        EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES,
                        ArrayList(SUPPORTED_SPEECH_LOCALES)
                    )
                }
                if (preferOffline) {
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                }
            }
            runCatching { recognizer.startListening(intent) }.onFailure {
                destroyRecognizerInternal()
                audioFocusManager.abandonFocus()
                onError("Reconnecting mic, retrying")
            }
        }
        pendingStartRunnable = startRunnable
        mainHandler.postDelayed(startRunnable, delayMs)
    }

    fun stopListening() {
        mainHandler.post {
            _isListening.value = false
            _rmsAmplitude.value = 0f
            audioFocusManager.abandonFocus()
            runCatching { speechRecognizer?.stopListening() }
        }
    }

    fun cancel() {
        mainHandler.post {
            sessionCounter.incrementAndGet()
            pendingStartRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingStartRunnable = null
            _isListening.value = false
            _rmsAmplitude.value = 0f
            audioFocusManager.abandonFocus()
            destroyRecognizerInternal()
        }
    }

    private fun destroyRecognizerInternal() {
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    private companion object {
        const val EXTRA_ENABLE_LANGUAGE_DETECTION = "android.speech.extra.ENABLE_LANGUAGE_DETECTION"
        const val EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES =
            "android.speech.extra.LANGUAGE_DETECTION_ALLOWED_LANGUAGES"
        val SUPPORTED_SPEECH_LOCALES = listOf(
            "en-IN", "en-US", "hi-IN", "ru-RU", "gu-IN", "mr-IN", "ta-IN", "te-IN"
        )
    }
}
