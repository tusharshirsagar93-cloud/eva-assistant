package com.eva.assistant.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.eva.assistant.core.model.EvaLanguage
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import java.util.concurrent.atomic.AtomicLong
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
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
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

            val startRunnable = Runnable {
                if (token != sessionCounter.get()) return@Runnable
                val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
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
                        audioFocusManager.abandonFocus()
                        val msg = when (error) {
                            SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
                            SpeechRecognizer.ERROR_NETWORK,
                            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network unavailable for speech; try offline language pack"
                            SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that, Boss"
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out"
                            SpeechRecognizer.ERROR_CLIENT,
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY, 11 -> "Reconnecting mic, retrying"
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
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.localeTag)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language.localeTag)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 4500L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3500L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1500L)
                    if (preferOffline) {
                        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    }
                }
                recognizer.startListening(intent)
            }
            pendingStartRunnable = startRunnable
            mainHandler.postDelayed(startRunnable, if (hadExisting) 250L else 80L)
        }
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
}
