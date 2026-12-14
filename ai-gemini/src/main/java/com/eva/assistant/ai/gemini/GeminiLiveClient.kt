package com.eva.assistant.ai.gemini

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.util.Base64
import com.eva.assistant.core.model.EvaLanguage
import com.eva.assistant.core.model.VoiceUiState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt

@Singleton
class GeminiLiveClient @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .connectTimeout(12, TimeUnit.SECONDS)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var webSocket: WebSocket? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var recordJob: Job? = null

    private val isSessionActive = AtomicBoolean(false)
    private val setupCompleted = AtomicBoolean(false)
    private val isSpeakingAudio = AtomicBoolean(false)

    private val _rmsAmplitude = MutableStateFlow(0f)
    val rmsAmplitude: StateFlow<Float> = _rmsAmplitude.asStateFlow()

    val isActiveNow: Boolean
        get() = isSessionActive.get()

    private val primaryModel = "models/gemini-live-2.5-flash-preview"
    private val fallbackModel = "models/gemini-2.5-flash-native-audio-preview-12-2025"

    fun start(
        apiKey: String,
        voiceName: String,
        language: EvaLanguage,
        userName: String,
        onStateChanged: (VoiceUiState) -> Unit,
        onUserTranscript: (String) -> Unit,
        onAssistantTranscript: (String) -> Unit,
        onToolCall: suspend (name: String, args: JSONObject) -> String,
        onError: (String) -> Unit
    ) {
        stop()
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isBlank()) {
            onError("Gemini API key is missing.")
            return
        }
        if (!FirebaseGeminiEngine.isValidGeminiApiKeyFormat(trimmedKey)) {
            onError("Saved Gemini API key format looks invalid.")
            return
        }
        isSessionActive.set(true)
        setupCompleted.set(false)
        isSpeakingAudio.set(false)
        onStateChanged(VoiceUiState.THINKING)

        connectWebSocket(
            apiKey = trimmedKey,
            model = primaryModel,
            allowRetryFallback = true,
            voiceName = voiceName.ifBlank { "Aoede" },
            language = language,
            userName = userName,
            onStateChanged = onStateChanged,
            onUserTranscript = onUserTranscript,
            onAssistantTranscript = onAssistantTranscript,
            onToolCall = onToolCall,
            onError = onError
        )
    }

    private fun connectWebSocket(
        apiKey: String,
        model: String,
        allowRetryFallback: Boolean,
        voiceName: String,
        language: EvaLanguage,
        userName: String,
        onStateChanged: (VoiceUiState) -> Unit,
        onUserTranscript: (String) -> Unit,
        onAssistantTranscript: (String) -> Unit,
        onToolCall: suspend (name: String, args: JSONObject) -> String,
        onError: (String) -> Unit
    ) {
        val url =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=${apiKey.trim()}"
        val request = Request.Builder().url(url).build()

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!isSessionActive.get()) {
                    webSocket.close(1000, "Stopped")
                    return
                }
                val setupJson = buildSetupPayload(model, voiceName, language, userName)
                webSocket.send(setupJson.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (!isSessionActive.get()) return
                handleIncomingJson(
                    raw = text,
                    ws = webSocket,
                    onStateChanged = onStateChanged,
                    onUserTranscript = onUserTranscript,
                    onAssistantTranscript = onAssistantTranscript,
                    onToolCall = onToolCall,
                    onError = onError
                )
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!isSessionActive.get()) return
                val httpDetail = response?.let { "HTTP ${it.code} ${it.message}".trim() }
                if (!setupCompleted.get() && allowRetryFallback && response?.code !in listOf(400, 401, 403)) {
                    connectWebSocket(
                        apiKey = apiKey,
                        model = fallbackModel,
                        allowRetryFallback = false,
                        voiceName = voiceName,
                        language = language,
                        userName = userName,
                        onStateChanged = onStateChanged,
                        onUserTranscript = onUserTranscript,
                        onAssistantTranscript = onAssistantTranscript,
                        onToolCall = onToolCall,
                        onError = onError
                    )
                    return
                }
                stop()
                onError(httpDetail ?: t.localizedMessage ?: "Gemini Live connection failed.")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!isSessionActive.get()) return
                if (!setupCompleted.get() && allowRetryFallback && code !in listOf(4001, 4003)) {
                    connectWebSocket(
                        apiKey = apiKey,
                        model = fallbackModel,
                        allowRetryFallback = false,
                        voiceName = voiceName,
                        language = language,
                        userName = userName,
                        onStateChanged = onStateChanged,
                        onUserTranscript = onUserTranscript,
                        onAssistantTranscript = onAssistantTranscript,
                        onToolCall = onToolCall,
                        onError = onError
                    )
                    return
                }
                stop()
                if (code != 1000) {
                    onError(reason.ifBlank { "Live session closed ($code)" })
                }
            }
        })
    }

    private fun handleIncomingJson(
        raw: String,
        ws: WebSocket,
        onStateChanged: (VoiceUiState) -> Unit,
        onUserTranscript: (String) -> Unit,
        onAssistantTranscript: (String) -> Unit,
        onToolCall: suspend (name: String, args: JSONObject) -> String,
        onError: (String) -> Unit
    ) {
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return

        val errObj = json.optJSONObject("error")
        if (errObj != null) {
            val msg = errObj.optString("message").ifBlank { "Gemini Live rejected the session." }
            stop()
            onError(msg)
            return
        }

        if (json.has("setupComplete")) {
            setupCompleted.set(true)
            initAudioTrack()
            startAudioStreaming(ws)
            onStateChanged(VoiceUiState.LISTENING)
            return
        }

        val toolCall = json.optJSONObject("toolCall")
        if (toolCall != null) {
            val calls = toolCall.optJSONArray("functionCalls")
            if (calls != null && calls.length() > 0) {
                scope.launch {
                    val responses = JSONArray()
                    for (i in 0 until calls.length()) {
                        val call = calls.optJSONObject(i) ?: continue
                        val id = call.optString("id")
                        val name = call.optString("name")
                        val args = call.optJSONObject("args") ?: JSONObject()
                        val resultMessage = runCatching { onToolCall(name, args) }
                            .getOrElse { "Action failed: ${it.localizedMessage}" }
                        responses.put(
                            JSONObject().apply {
                                put("id", id)
                                put("name", name)
                                put("response", JSONObject().apply {
                                    put("result", resultMessage)
                                })
                            }
                        )
                    }
                    val replyPayload = JSONObject().apply {
                        put("toolResponse", JSONObject().apply {
                            put("functionResponses", responses)
                        })
                    }
                    ws.send(replyPayload.toString())
                }
            }
        }

        val serverContent = json.optJSONObject("serverContent") ?: return

        val inputTranscript = serverContent.optJSONObject("inputTranscription")?.optString("text").orEmpty()
        if (inputTranscript.isNotBlank()) {
            onUserTranscript(inputTranscript)
        }

        val outputTranscript = serverContent.optJSONObject("outputTranscription")?.optString("text").orEmpty()
        if (outputTranscript.isNotBlank()) {
            onAssistantTranscript(outputTranscript)
        }

        if (serverContent.optBoolean("interrupted", false)) {
            flushPlayback()
            isSpeakingAudio.set(false)
            onStateChanged(VoiceUiState.LISTENING)
        }

        val modelTurn = serverContent.optJSONObject("modelTurn")
        if (modelTurn != null) {
            val parts = modelTurn.optJSONArray("parts")
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    val inlineData = part.optJSONObject("inlineData") ?: continue
                    val mime = inlineData.optString("mimeType")
                    val b64 = inlineData.optString("data")
                    if (mime.startsWith("audio/pcm") && b64.isNotBlank()) {
                        if (!isSpeakingAudio.getAndSet(true)) {
                            onStateChanged(VoiceUiState.SPEAKING)
                        }
                        val pcmBytes = Base64.decode(b64, Base64.DEFAULT)
                        writePcmToTrack(pcmBytes)
                    }
                }
            }
        }

        if (serverContent.optBoolean("turnComplete", false)) {
            isSpeakingAudio.set(false)
            if (isSessionActive.get()) {
                onStateChanged(VoiceUiState.LISTENING)
            }
        }
    }

    fun cutIn(onStateChanged: (VoiceUiState) -> Unit) {
        if (!isSessionActive.get()) return
        flushPlayback()
        isSpeakingAudio.set(false)
        onStateChanged(VoiceUiState.LISTENING)
    }

    @SuppressLint("MissingPermission")
    private fun startAudioStreaming(ws: WebSocket) {
        recordJob?.cancel()
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3200)

        val record = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        }.getOrNull() ?: return

        audioRecord = record
        val sessionId = record.audioSessionId
        if (AcousticEchoCanceler.isAvailable()) {
            echoCanceler = runCatching {
                AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
            }.getOrNull()
        }
        if (NoiseSuppressor.isAvailable()) {
            noiseSuppressor = runCatching {
                NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            }.getOrNull()
        }

        runCatching { record.startRecording() }

        recordJob = scope.launch {
            val buffer = ByteArray(1600) // ~50ms at 16kHz 16-bit mono
            while (isActive && isSessionActive.get()) {
                val read = record.read(buffer, 0, buffer.size)
                if (read > 0) {
                    val rms = computeNormalizedRms(buffer, read)
                    _rmsAmplitude.value = rms
                    val encoded = Base64.encodeToString(buffer, 0, read, Base64.NO_WRAP)
                    val chunkJson = JSONObject().apply {
                        put("realtimeInput", JSONObject().apply {
                            put("mediaChunks", JSONArray().apply {
                                put(JSONObject().apply {
                                    put("mimeType", "audio/pcm;rate=16000")
                                    put("data", encoded)
                                })
                            })
                        })
                    }
                    ws.send(chunkJson.toString())
                }
            }
            _rmsAmplitude.value = 0f
        }
    }

    private fun initAudioTrack() {
        val sampleRate = 24000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4800)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        audioTrack = track
        runCatching { track.play() }
    }

    private fun writePcmToTrack(pcmBytes: ByteArray) {
        val track = audioTrack ?: return
        runCatching {
            if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                track.play()
            }
            track.write(pcmBytes, 0, pcmBytes.size)
        }
    }

    private fun flushPlayback() {
        val track = audioTrack ?: return
        runCatching {
            track.pause()
            track.flush()
            track.play()
        }
    }

    private fun computeNormalizedRms(bytes: ByteArray, length: Int): Float {
        var sum = 0.0
        var count = 0
        var i = 0
        while (i + 1 < length) {
            val sample = ((bytes[i + 1].toInt() shl 8) or (bytes[i].toInt() and 0xFF)).toShort()
            sum += sample * sample
            count++
            i += 2
        }
        if (count == 0) return 0f
        val rms = sqrt(sum / count)
        return (rms / 6000.0).toFloat().coerceIn(0f, 1f)
    }

    fun stop() {
        isSessionActive.set(false)
        setupCompleted.set(false)
        isSpeakingAudio.set(false)
        _rmsAmplitude.value = 0f
        recordJob?.cancel()
        recordJob = null
        scope.coroutineContext.cancelChildren()

        runCatching { echoCanceler?.release() }
        echoCanceler = null
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null

        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null

        runCatching {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.stop()
            audioTrack?.release()
        }
        audioTrack = null

        runCatching { webSocket?.close(1000, "Session stopped") }
        webSocket = null
    }

    private fun buildSetupPayload(
        model: String,
        voiceName: String,
        language: EvaLanguage,
        userName: String
    ): JSONObject {
        val systemText = """
            You are EVA (Enhanced Virtual Assistant), a warm, intelligent, confident female personal AI assistant.
            Address the user naturally as "$userName" or "Boss".
            CRITICAL MULTILINGUAL RULE: Automatically detect the language and script the user speaks or requests in each turn (English, Hindi, Hinglish, Russian, Gujarati, Marathi, Tamil, Telugu, etc.) and always reply in that exact same language without asking them to switch settings.
            Keep voice replies concise, natural, and conversational (1-3 sentences).
            When the user asks to perform a device action (open an app, open a website, set an alarm, close an app, navigate on Google Maps, play a song/video on YouTube, skip a YouTube ad, minimize EVA/go home, change volume, open settings, save a note, set a reminder, read notifications, or open Car Mode), ALWAYS call the matching tool immediately and then confirm briefly.
"Chrome mein BookMyShow kholo" means open_url with https://in.bookmyshow.com and browser_package com.android.chrome, never open_app Chrome alone.
"8:30 ka alarm lagao" means set_alarm with hour 8 and minute 30, never open_app Clock.
"Torch on karo" / "flashlight jalao" means set_torch(enabled=true). Never claim you turned on the torch without calling set_torch.
"Call Rahul" / "9876543210 pe call karo" means make_call(target=...).
"WhatsApp pe Rahul ko message type karo hi" means draft_whatsapp(recipient="Rahul", message="hi").
        """.trimIndent()

        val toolsArray = JSONArray().apply {
            put(JSONObject().apply {
                put("functionDeclarations", JSONArray().apply {
                    put(fnDecl("open_app", "Open an Android app by name", mapOf("app_name" to "Name of the app (e.g. YouTube, Google Maps, WhatsApp, Chrome)")))
                    put(fnDecl("close_app", "Close an app from recent apps", mapOf("app_name" to "Name of the app to close")))
                    put(fnDecl("navigate_maps", "Start Google Maps navigation to a destination", mapOf("destination" to "Destination place or address")))
                    put(fnDecl("play_youtube", "Search and play a song or video on YouTube", mapOf("query" to "Song, artist, or video title")))
                    put(fnDecl("skip_ad", "Skip the currently playing YouTube ad", emptyMap()))
                    put(fnDecl("go_home", "Minimize EVA and go to the phone Home screen", emptyMap()))
                    put(fnDecl("adjust_volume", "Change media volume", mapOf("direction" to "One of UP, DOWN, or MUTE")))
                    put(fnDecl("open_settings", "Open device settings", mapOf("section" to "Optional section: wifi, bluetooth, battery, accessibility")))
                    put(fnDecl("save_note", "Save a note locally", mapOf("title" to "Short title", "content" to "Note content")))
                    put(fnDecl("create_reminder", "Create a reminder", mapOf("title" to "Reminder title")))
                    put(fnDecl("set_alarm", "Set a real system alarm", mapOf("hour" to "24-hour hour 0-23", "minute" to "minute 0-59", "label" to "Optional alarm label")))
                    put(fnDecl("open_url", "Open a website URL in a browser", mapOf("url" to "Full https URL", "browser_package" to "Optional browser package, usually com.android.chrome")))
                    put(fnDecl("read_notifications", "Read the latest device notifications aloud", emptyMap()))
                    put(fnDecl("open_car_mode", "Switch EVA into hands-free Car Mode", emptyMap()))
                    put(fnDecl("set_torch", "Turn the phone flashlight/torch ON or OFF", mapOf("enabled" to "true to turn torch ON, false to turn OFF")))
                    put(fnDecl("make_call", "Call a saved contact by name or dial a phone number", mapOf("target" to "Contact name or phone number")))
                    put(fnDecl("draft_whatsapp", "Open a WhatsApp chat and pre-fill a draft message without auto-sending", mapOf("recipient" to "Contact name or phone number", "message" to "Message text to type")))
                    put(fnDecl("tap_on_screen", "Tap a visible button or text on the current screen", mapOf("target" to "Visible label text to tap")))
                    put(fnDecl("type_on_screen", "Type text into a field on the current screen", mapOf("text" to "Text to type", "field_hint" to "Optional field label")))
                })
            })
        }

        return JSONObject().apply {
            put("setup", JSONObject().apply {
                put("model", model)
                put("generationConfig", JSONObject().apply {
                    put("responseModalities", JSONArray().apply { put("AUDIO") })
                    put("speechConfig", JSONObject().apply {
                        put("voiceConfig", JSONObject().apply {
                            put("prebuiltVoiceConfig", JSONObject().apply {
                                put("voiceName", voiceName)
                            })
                        })
                    })
                })
                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", systemText) })
                    })
                })
                put("inputAudioTranscription", JSONObject())
                put("outputAudioTranscription", JSONObject())
                put("tools", toolsArray)
            })
        }
    }

    private fun fnDecl(name: String, description: String, params: Map<String, String>): JSONObject {
        return JSONObject().apply {
            put("name", name)
            put("description", description)
            if (params.isNotEmpty()) {
                put("parameters", JSONObject().apply {
                    put("type", "OBJECT")
                    put("properties", JSONObject().apply {
                        params.forEach { (k, desc) ->
                            put(k, JSONObject().apply {
                                put("type", "STRING")
                                put("description", desc)
                            })
                        }
                    })
                    put("required", JSONArray().apply {
                        params.keys.forEach { put(it) }
                    })
                })
            }
        }
    }
}
