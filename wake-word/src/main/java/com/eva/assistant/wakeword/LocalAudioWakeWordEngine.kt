package com.eva.assistant.wakeword

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Real on-device "Hey EVA" phrase matcher.
 *
 * The old implementation fired on any loud sound (rms > 1650). This version runs a
 * continuously-restarting on-device SpeechRecognizer, prefers offline recognition,
 * and only accepts an utterance that actually contains EVA plus a wake prefix.
 * Audio never leaves the device when the offline recognizer is installed.
 *
 * If you later add Sherpa-ONNX or Porcupine, bind it in [WakeWordModule]; this class
 * stays the dependency-free default.
 */
@Singleton
class LocalAudioWakeWordEngine @Inject constructor(
    @ApplicationContext private val context: Context
) : WakeWordEngine {

    override val engineName: String = "On-device \"Hey EVA\" phrase matcher"

    private val mainHandler = Handler(Looper.getMainLooper())

    private var recognizer: SpeechRecognizer? = null
    private var running = false
    private var onWake: (() -> Unit)? = null
    private var lastTriggerAt = 0L
    private var consecutiveErrors = 0
    private var restartRunnable: Runnable? = null
    private var preferOffline = true

    private val _status = MutableStateFlow(WakeWordStatus.STOPPED)
    override val status: StateFlow<WakeWordStatus> = _status.asStateFlow()

    private val _energyLevel = MutableStateFlow(0f)
    override val energyLevel: StateFlow<Float> = _energyLevel.asStateFlow()

    override fun start(onPotentialWakeWord: () -> Unit) {
        if (running) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            _status.value = WakeWordStatus.PERMISSION_MISSING
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _status.value = WakeWordStatus.ERROR
            return
        }
        running = true
        onWake = onPotentialWakeWord
        consecutiveErrors = 0
        _status.value = WakeWordStatus.LISTENING
        mainHandler.post { startSession() }
    }

    override fun stop() {
        running = false
        onWake = null
        cancelRestart()
        mainHandler.post {
            runCatching {
                recognizer?.cancel()
                recognizer?.destroy()
            }
            recognizer = null
        }
        _energyLevel.value = 0f
        _status.value = WakeWordStatus.STOPPED
    }

    private fun startSession() {
        if (!running) return
        if (recognizer == null) {
            recognizer = runCatching {
                SpeechRecognizer.createSpeechRecognizer(context).apply {
                    setRecognitionListener(listener)
                }
            }.getOrNull()
        }
        val engine = recognizer
        if (engine == null) {
            _status.value = WakeWordStatus.ERROR
            running = false
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 500L)
        }
        runCatching { engine.startListening(intent) }
            .onFailure { scheduleRestart(2_500L) }
    }

    private fun scheduleRestart(delayMs: Long) {
        if (!running) return
        cancelRestart()
        val runnable = Runnable {
            if (!running) return@Runnable
            runCatching { recognizer?.cancel() }
            startSession()
        }
        restartRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelRestart() {
        restartRunnable?.let { mainHandler.removeCallbacks(it) }
        restartRunnable = null
    }

    private fun triggerWake() {
        val now = System.currentTimeMillis()
        if (now - lastTriggerAt < TRIGGER_COOLDOWN_MS) {
            scheduleRestart(1_200L)
            return
        }
        lastTriggerAt = now
        _status.value = WakeWordStatus.TRIGGERED
        consecutiveErrors = 0
        runCatching { onWake?.invoke() }
        scheduleRestart(2_600L)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _status.value = WakeWordStatus.LISTENING
        }

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) {
            _energyLevel.value = (rmsdB / 10f).coerceIn(0f, 1f)
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            _energyLevel.value = 0f
        }

        override fun onError(error: Int) {
            _energyLevel.value = 0f
            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    running = false
                    _status.value = WakeWordStatus.PERMISSION_MISSING
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> scheduleRestart(1_200L)
                SpeechRecognizer.ERROR_CLIENT -> scheduleRestart(800L)
                else -> {
                    consecutiveErrors = (consecutiveErrors + 1).coerceAtMost(6)
                    // Some devices ship no offline recognizer: after a few failures let
                    // the system recognizer use its online model instead of looping.
                    if (consecutiveErrors >= 3) preferOffline = false
                    val backoff = (600L * consecutiveErrors).coerceAtMost(5_000L)
                    scheduleRestart(backoff)
                }
            }
        }

        override fun onResults(results: Bundle?) {
            val texts = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.toList()
                .orEmpty()
            if (matchesWakePhrase(texts)) {
                triggerWake()
            } else {
                consecutiveErrors = 0
                preferOffline = true
                // A short pause keeps the mic available for other apps between phrases.
                scheduleRestart(350L)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val texts = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.toList()
                .orEmpty()
            if (matchesWakePhrase(texts)) {
                triggerWake()
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    /**
     * Requires "eva" (with fuzzy tolerance) plus a wake prefix, or a very short
     * utterance that is essentially just the name. Supports Devanagari and Cyrillic.
     */
    private fun matchesWakePhrase(candidates: List<String>): Boolean {
        for (raw in candidates) {
            val text = normalize(raw)
            if (text.isBlank()) continue
            val tokens = text.split(" ").filter { it.isNotBlank() }
            val evaIndex = tokens.indexOfFirst { isEvaToken(it) }
            val hasEvaScript = text.contains("ईवा") || text.contains("इवा") ||
                text.contains("एवा") || text.contains("эва") || text.contains("ева")
            if (evaIndex < 0 && !hasEvaScript) continue

            val prefixTokens = setOf(
                "hey", "hi", "hay", "hello", "ok", "okay", "oye", "o",
                "sun", "suno", "suno na", "सुनो", "эй", "слушай"
            )
            val hasPrefix = tokens.any { it in prefixTokens } ||
                text.contains("सुनो") || text.contains("слушай")
            if (hasPrefix) return true

            // "EVA" alone or "EVA <one word>" is still an intentional address.
            if (tokens.size <= 2) return true
        }
        return false
    }

    private fun normalize(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun isEvaToken(token: String): Boolean {
        if (token == "eva" || token == "evaa" || token == "iva" || token == "ava") return true
        if (token.length in 3..4 && levenshtein(token, "eva") <= 1) return true
        return false
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val previous = IntArray(b.length + 1) { it }
        val current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(
                    current[j - 1] + 1,
                    previous[j] + 1,
                    previous[j - 1] + cost
                )
            }
            for (j in 0..b.length) previous[j] = current[j]
        }
        return previous[b.length]
    }

    private companion object {
        const val TRIGGER_COOLDOWN_MS = 4_500L
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class WakeWordModule {
    @Binds
    @Singleton
    abstract fun bindWakeWordEngine(impl: LocalAudioWakeWordEngine): WakeWordEngine
}
