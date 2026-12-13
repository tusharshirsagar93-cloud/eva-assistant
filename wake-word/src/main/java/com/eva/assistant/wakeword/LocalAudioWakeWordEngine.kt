package com.eva.assistant.wakeword

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import com.eva.assistant.core.ai.EvaMicCoordinator
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt

/**
 * Silent AudioRecord VAD + single-shot phrase confirmation for "Hey EVA".
 *
 * Uses silent AudioRecord energy gating instead of polling Android SpeechRecognizer
 * in a tight loop, eliminating the 2-second mic chime and "Google is recording"
 * conflicts across screens. Automatically releases the microphone whenever a
 * foreground Voice / Car Mode session acquires [EvaMicCoordinator].
 */
@Singleton
class LocalAudioWakeWordEngine @Inject constructor(
    @ApplicationContext private val context: Context
) : WakeWordEngine {

    override val engineName: String = "Silent VAD + On-device \"Hey EVA\" matcher"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var running = false
    @Volatile private var verifyingPhrase = false
    @Volatile private var onWake: (() -> Unit)? = null
    @Volatile private var lastTriggerAt = 0L
    @Volatile private var lastVerifyAt = 0L
    @Volatile private var backoffUntilMs = 0L
    @Volatile private var consecutiveErrors = 0
    @Volatile private var preferOffline = true

    private var vadJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var recognizer: SpeechRecognizer? = null
    private var verifyTimeoutRunnable: Runnable? = null
    private var resumeVadRunnable: Runnable? = null

    private val _status = MutableStateFlow(WakeWordStatus.STOPPED)
    override val status: StateFlow<WakeWordStatus> = _status.asStateFlow()

    private val _energyLevel = MutableStateFlow(0f)
    override val energyLevel: StateFlow<Float> = _energyLevel.asStateFlow()

    private val foregroundPauseHook: () -> Unit = {
        pauseImmediatelyForForeground()
    }

    private val foregroundResumeHook: () -> Unit = {
        if (running && !EvaMicCoordinator.isForegroundMicActive.value) {
            scheduleVadResume(650L)
        }
    }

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
        verifyingPhrase = false
        onWake = onPotentialWakeWord
        consecutiveErrors = 0
        backoffUntilMs = 0L
        EvaMicCoordinator.registerWakeWordPauseHook(foregroundPauseHook)
        EvaMicCoordinator.registerWakeWordResumeHook(foregroundResumeHook)

        if (!EvaMicCoordinator.isForegroundMicActive.value) {
            startSilentVadLoop()
        } else {
            _status.value = WakeWordStatus.STOPPED
        }
    }

    override fun stop() {
        running = false
        verifyingPhrase = false
        onWake = null
        EvaMicCoordinator.unregisterWakeWordPauseHook(foregroundPauseHook)
        EvaMicCoordinator.unregisterWakeWordResumeHook(foregroundResumeHook)
        cancelPendingHandlers()
        stopAudioRecord()
        mainHandler.post { destroyRecognizer() }
        _energyLevel.value = 0f
        _status.value = WakeWordStatus.STOPPED
    }

    private fun pauseImmediatelyForForeground() {
        verifyingPhrase = false
        cancelPendingHandlers()
        stopAudioRecord()
        mainHandler.post { destroyRecognizer() }
        _energyLevel.value = 0f
        if (running) {
            _status.value = WakeWordStatus.STOPPED
        }
    }

    private fun cancelPendingHandlers() {
        verifyTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        verifyTimeoutRunnable = null
        resumeVadRunnable?.let { mainHandler.removeCallbacks(it) }
        resumeVadRunnable = null
    }

    @SuppressLint("MissingPermission")
    private fun startSilentVadLoop() {
        if (!running || verifyingPhrase || EvaMicCoordinator.isForegroundMicActive.value) return
        if (vadJob?.isActive == true) return

        vadJob = ioScope.launch {
            val sampleRate = 16_000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(3_200)

            val record = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            }.getOrNull()

            if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { record?.release() }
                _status.value = WakeWordStatus.ERROR
                return@launch
            }

            audioRecord = record
            val startOk = runCatching { record.startRecording() }.isSuccess
            if (!startOk) {
                stopAudioRecordInternal(record)
                _status.value = WakeWordStatus.ERROR
                return@launch
            }

            _status.value = WakeWordStatus.LISTENING
            val frame = ShortArray(640) // 40 ms @ 16 kHz
            var ambientRms = 280.0
            var activeFrames = 0

            while (isActive && running && !verifyingPhrase && !EvaMicCoordinator.isForegroundMicActive.value) {
                val read = runCatching { record.read(frame, 0, frame.size) }.getOrDefault(-1)
                if (read <= 0) {
                    delay(40L)
                    continue
                }
                val rms = computeRms(frame, read)
                _energyLevel.value = (rms / 5_000.0).toFloat().coerceIn(0f, 1f)

                val threshold = maxOf(ambientRms * 3.2, MIN_SPEECH_RMS)
                val now = System.currentTimeMillis()
                if (rms > threshold) {
                    activeFrames++
                } else {
                    activeFrames = 0
                    ambientRms = ambientRms * 0.94 + rms * 0.06
                }

                if (activeFrames >= SUSTAINED_SPEECH_FRAMES &&
                    now >= backoffUntilMs &&
                    now - lastVerifyAt >= VERIFY_COOLDOWN_MS
                ) {
                    activeFrames = 0
                    lastVerifyAt = now
                    verifyingPhrase = true
                    break
                }
            }

            stopAudioRecordInternal(record)
            _energyLevel.value = 0f

            if (verifyingPhrase && running && !EvaMicCoordinator.isForegroundMicActive.value) {
                // Brief pause guarantees Android AudioFlinger releases the AudioRecord input
                // cleanly before SpeechRecognizer opens its input stream.
                delay(90L)
                mainHandler.post { startSinglePhraseCheck() }
            }
        }
    }

    private fun stopAudioRecord() {
        vadJob?.cancel()
        vadJob = null
        val rec = audioRecord
        audioRecord = null
        if (rec != null) {
            stopAudioRecordInternal(rec)
        }
    }

    private fun stopAudioRecordInternal(rec: AudioRecord) {
        if (audioRecord === rec) audioRecord = null
        runCatching {
            if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                rec.stop()
            }
        }
        runCatching { rec.release() }
    }

    private fun startSinglePhraseCheck() {
        if (!running || EvaMicCoordinator.isForegroundMicActive.value) {
            verifyingPhrase = false
            return
        }
        destroyRecognizer()
        val engine = runCatching {
            SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(listener)
            }
        }.getOrNull()

        if (engine == null) {
            verifyingPhrase = false
            scheduleVadResume(1_500L)
            return
        }
        recognizer = engine

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_100L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 800L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 450L)
        }

        val timeout = Runnable {
            if (verifyingPhrase) {
                verifyingPhrase = false
                destroyRecognizer()
                scheduleVadResume(800L)
            }
        }
        verifyTimeoutRunnable = timeout
        mainHandler.postDelayed(timeout, 4_500L)

        runCatching { engine.startListening(intent) }.onFailure {
            verifyingPhrase = false
            destroyRecognizer()
            scheduleVadResume(2_000L)
        }
    }

    private fun scheduleVadResume(delayMs: Long) {
        if (!running || EvaMicCoordinator.isForegroundMicActive.value) return
        resumeVadRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            if (running && !verifyingPhrase && !EvaMicCoordinator.isForegroundMicActive.value) {
                startSilentVadLoop()
            }
        }
        resumeVadRunnable = r
        mainHandler.postDelayed(r, delayMs)
    }

    private fun destroyRecognizer() {
        verifyTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        verifyTimeoutRunnable = null
        runCatching {
            recognizer?.cancel()
            recognizer?.destroy()
        }
        recognizer = null
    }

    private fun triggerWake() {
        val now = System.currentTimeMillis()
        verifyingPhrase = false
        destroyRecognizer()
        if (now - lastTriggerAt < TRIGGER_COOLDOWN_MS) {
            scheduleVadResume(1_500L)
            return
        }
        lastTriggerAt = now
        consecutiveErrors = 0
        _status.value = WakeWordStatus.TRIGGERED
        runCatching { onWake?.invoke() }
        scheduleVadResume(3_500L)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) {
            _energyLevel.value = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
        }
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() {
            _energyLevel.value = 0f
        }

        override fun onError(error: Int) {
            _energyLevel.value = 0f
            verifyingPhrase = false
            destroyRecognizer()
            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    running = false
                    _status.value = WakeWordStatus.PERMISSION_MISSING
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY, 11, 12, 13 -> {
                    consecutiveErrors = (consecutiveErrors + 1).coerceAtMost(5)
                    if (error == 12 || error == 13) preferOffline = false
                    val waitMs = (1_800L * consecutiveErrors).coerceAtMost(8_000L)
                    backoffUntilMs = System.currentTimeMillis() + waitMs
                    scheduleVadResume(waitMs)
                }
                else -> {
                    scheduleVadResume(900L)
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
                verifyingPhrase = false
                consecutiveErrors = 0
                destroyRecognizer()
                scheduleVadResume(900L)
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

    private fun computeRms(samples: ShortArray, count: Int): Double {
        var sum = 0.0
        for (i in 0 until count) {
            val s = samples[i].toDouble()
            sum += s * s
        }
        return sqrt(sum / count)
    }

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
                "sun", "suno", "सुनो", "эй", "слушай"
            )
            val hasPrefix = tokens.any { it in prefixTokens } ||
                text.contains("सुनो") || text.contains("слушай")
            if (hasPrefix) return true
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
                current[j] = minOf(current[j - 1] + 1, previous[j] + 1, previous[j - 1] + cost)
            }
            for (j in 0..b.length) previous[j] = current[j]
        }
        return previous[b.length]
    }

    private companion object {
        const val MIN_SPEECH_RMS = 1350.0
        const val SUSTAINED_SPEECH_FRAMES = 6 // ~240ms of clear speech energy
        const val VERIFY_COOLDOWN_MS = 6_000L
        const val TRIGGER_COOLDOWN_MS = 5_000L
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class WakeWordModule {
    @Binds
    @Singleton
    abstract fun bindWakeWordEngine(impl: LocalAudioWakeWordEngine): WakeWordEngine
}
