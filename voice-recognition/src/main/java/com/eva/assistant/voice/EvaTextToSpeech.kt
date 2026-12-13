package com.eva.assistant.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.eva.assistant.core.model.EvaLanguage
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EvaTextToSpeech @Inject constructor(
    @ApplicationContext private val context: Context,
    private val audioFocusManager: EvaAudioFocusManager
) : TextToSpeech.OnInitListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var isReady = false

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _availableFemaleVoices = MutableStateFlow<List<String>>(emptyList())
    val availableFemaleVoices: StateFlow<List<String>> = _availableFemaleVoices.asStateFlow()

    private var currentOnDone: (() -> Unit)? = null
    private var watchdogRunnable: Runnable? = null
    private var lastSpokenText: String = ""
    private var lastSpokenTimeMs: Long = 0L

    private val knownMaleTokens = listOf("-end-", "-hie-", "-erm-", "-rud-", "-ruf-", "-rum-", "-m-", "male", "man", "guy")
    private val preferredFemaleTokens = listOf(
        "-enc-", "-ena-", "-ene-", "-hia-", "-hic-", "-hid-",
        "-dfc-", "-ruc-", "-rue-",
        "female", "-f-", "sfg", "iol", "tpf", "iob"
    )

    init {
        tts = TextToSpeech(context, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            isReady = true
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    _isSpeaking.value = true
                }

                override fun onDone(utteranceId: String?) {
                    finishSpeaking()
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    finishSpeaking()
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    finishSpeaking()
                }
            })
            refreshFemaleVoices()
        }
    }

    private fun finishSpeaking() {
        mainHandler.post {
            watchdogRunnable?.let { mainHandler.removeCallbacks(it) }
            watchdogRunnable = null
            _isSpeaking.value = false
            audioFocusManager.abandonFocus()
            val callback = currentOnDone
            currentOnDone = null
            callback?.invoke()
        }
    }

    private fun isLikelyFemale(voice: Voice): Boolean {
        val lower = voice.name.lowercase(Locale.ROOT)
        if (knownMaleTokens.any { lower.contains(it) }) return false
        return preferredFemaleTokens.any { lower.contains(it) }
    }

    private fun refreshFemaleVoices() {
        val voices = runCatching { tts?.voices.orEmpty() }.getOrDefault(emptySet())
        val femaleNames = voices
            .filter { v ->
                val lang = v.locale.language
                (lang == "en" || lang == "hi" || lang == "ru") && isLikelyFemale(v)
            }
            .map { it.name }
            .distinct()
            .sorted()
            .take(25)
        _availableFemaleVoices.value = femaleNames
    }

    fun speak(
        text: String,
        language: EvaLanguage,
        voiceName: String = "",
        speechRate: Float = 1.04f,
        speechPitch: Float = 1.15f,
        onDone: (() -> Unit)? = null
    ) {
        val now = System.currentTimeMillis()
        if (text == lastSpokenText && now - lastSpokenTimeMs < 2500L) {
            onDone?.invoke()
            return
        }
        lastSpokenText = text
        lastSpokenTimeMs = now

        val engine = tts
        if (engine == null || !isReady) {
            onDone?.invoke()
            return
        }

        val targetLocale = when (language) {
            EvaLanguage.HINDI, EvaLanguage.HINGLISH -> Locale("hi", "IN")
            EvaLanguage.ENGLISH -> Locale("en", "IN")
            EvaLanguage.RUSSIAN -> Locale("ru", "RU")
        }
        val langResult = engine.setLanguage(targetLocale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.US)
        }

        val voices = engine.voices.orEmpty()
        val matchingSavedVoice = if (voiceName.isNotBlank()) {
            voices.firstOrNull { it.name == voiceName && it.locale.language == targetLocale.language }
        } else {
            null
        }

        if (matchingSavedVoice != null) {
            engine.voice = matchingSavedVoice
        } else {
            val autoFemale = voices
                .filter { it.locale.language == targetLocale.language && isLikelyFemale(it) }
                .sortedByDescending { if (it.name.contains("network", true)) 0 else 1 }
                .firstOrNull()
                ?: voices.firstOrNull { it.locale.language == targetLocale.language }
                ?: voices.firstOrNull { it.locale.language == "en" && isLikelyFemale(it) }
            if (autoFemale != null) {
                engine.voice = autoFemale
            }
        }

        engine.setSpeechRate(speechRate.coerceIn(0.6f, 1.8f))
        engine.setPitch(speechPitch.coerceIn(0.7f, 1.5f))

        audioFocusManager.requestSpeakingFocus()
        watchdogRunnable?.let { mainHandler.removeCallbacks(it) }
        currentOnDone = onDone
        val maxWaitMs = (text.length * 95L + 3500L).coerceIn(4500L, 22_000L)
        val watchdog = Runnable { finishSpeaking() }
        watchdogRunnable = watchdog
        mainHandler.postDelayed(watchdog, maxWaitMs)
        val utteranceId = UUID.randomUUID().toString()
        val status = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (status == TextToSpeech.ERROR) {
            finishSpeaking()
        }
    }

    fun stop() {
        watchdogRunnable?.let { mainHandler.removeCallbacks(it) }
        watchdogRunnable = null
        currentOnDone = null
        _isSpeaking.value = false
        audioFocusManager.abandonFocus()
        runCatching { tts?.stop() }
    }

    fun shutdown() {
        audioFocusManager.abandonFocus()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        isReady = false
    }
}
