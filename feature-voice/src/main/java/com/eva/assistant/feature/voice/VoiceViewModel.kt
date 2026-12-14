package com.eva.assistant.feature.voice

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eva.assistant.core.ai.AccessibilityCommand
import com.eva.assistant.core.ai.AutomationRequest
import com.eva.assistant.core.ai.EvaActionTagParser
import com.eva.assistant.core.ai.EvaAccessibilityBridge
import com.eva.assistant.core.ai.EvaLanguageDetector
import com.eva.assistant.core.ai.EvaMicCoordinator
import com.eva.assistant.core.ai.VolumeDirection
import com.eva.assistant.ai.gemini.GeminiLiveClient
import com.eva.assistant.core.data.ai.EvaAiRouter
import com.eva.assistant.core.data.network.NetworkMonitor
import com.eva.assistant.core.data.preferences.EvaPreferencesRepository
import com.eva.assistant.core.data.remote.EvaBackendClient
import com.eva.assistant.core.data.repository.EvaDataRepository
import com.eva.assistant.core.model.ChatMessage
import com.eva.assistant.core.model.EvaConnectionMode
import com.eva.assistant.core.model.EvaLanguage
import com.eva.assistant.core.model.MessageRole
import com.eva.assistant.core.model.UserPreferences
import com.eva.assistant.core.model.VoiceUiState
import com.eva.assistant.feature.automation.SafeActionExecutor
import com.eva.assistant.offline.LocalCommandProcessor
import com.eva.assistant.voice.CarMediaAction
import com.eva.assistant.voice.EvaAudioFocusManager
import com.eva.assistant.voice.EvaSpeechRecognizer
import com.eva.assistant.voice.EvaTextToSpeech
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import javax.inject.Inject

data class VoiceAssistantUiState(
    val voiceState: VoiceUiState = VoiceUiState.IDLE,
    val amplitude: Float = 0f,
    val transcript: String = "",
    val assistantReply: String = "",
    val isOnline: Boolean = true,
    val isCarAudioConnected: Boolean = false,
    val shouldOpenCarMode: Boolean = false,
    val preferences: UserPreferences = UserPreferences(),
    val continuousConversation: Boolean = true,
    val showTranscriptCard: Boolean = false
)

@HiltViewModel
class VoiceViewModel @Inject constructor(
    private val speechRecognizer: EvaSpeechRecognizer,
    private val textToSpeech: EvaTextToSpeech,
    private val audioFocusManager: EvaAudioFocusManager,
    private val geminiLiveClient: GeminiLiveClient,
    private val aiRouter: EvaAiRouter,
    private val localCommandProcessor: LocalCommandProcessor,
    private val actionExecutor: SafeActionExecutor,
    private val dataRepository: EvaDataRepository,
    private val preferencesRepository: EvaPreferencesRepository,
    private val networkMonitor: NetworkMonitor,
    private val evaBackendClient: EvaBackendClient
) : ViewModel() {

    private val voiceState = MutableStateFlow(VoiceUiState.IDLE)
    private val transcript = MutableStateFlow("")
    private val assistantReply = MutableStateFlow("")
    private val continuousMode = MutableStateFlow(true)
    private val showTranscriptCard = MutableStateFlow(false)
    private val isCarAudioConnected = MutableStateFlow(false)
    private val shouldOpenCarMode = MutableStateFlow(false)
    private var voiceConversationId: Long? = null
    private var restartJob: Job? = null
    private var listenJob: Job? = null
    private var queryJob: Job? = null
    private var hasAutoStarted = false
    private var awaitingMapDestination = false
    private var awaitingAlarmTime = false
    private var pendingAlarmLabel: String? = null
    private var consecutiveSpeechErrors = 0
    private var manuallyPaused = false
    private var lastObservedMode: EvaConnectionMode? = null

    init {
        // When a hands-free screen plan finishes, hand the mic back to the user.
        viewModelScope.launch {
            EvaAccessibilityBridge.planProgress.collect { progress ->
                if (progress != null && progress.finished) {
                    if (continuousMode.value && voiceState.value != VoiceUiState.PAUSED) {
                        scheduleContinuousRestart(800L)
                    }
                }
            }
        }
        // Reset error lock when connection mode changes so mic never stays stuck PAUSED.
        viewModelScope.launch {
            preferencesRepository.preferencesFlow.collect { prefs ->
                val prev = lastObservedMode
                lastObservedMode = prefs.connectionMode
                if (prev != null && prev != prefs.connectionMode) {
                    consecutiveSpeechErrors = 0
                    manuallyPaused = false
                    if (voiceState.value == VoiceUiState.PAUSED) {
                        continuousMode.value = true
                        startListeningInternal()
                    }
                }
            }
        }
    }

    val uiState: StateFlow<VoiceAssistantUiState> = combine(
        voiceState,
        combine(speechRecognizer.rmsAmplitude, geminiLiveClient.rmsAmplitude) { a, b -> maxOf(a, b) },
        speechRecognizer.partialText,
        transcript,
        assistantReply,
        networkMonitor.isOnlineFlow,
        preferencesRepository.preferencesFlow,
        continuousMode,
        showTranscriptCard,
        isCarAudioConnected,
        shouldOpenCarMode
    ) { values ->
        val currentState = values[0] as VoiceUiState
        val rms = values[1] as Float
        val partial = values[2] as String
        val finalTranscript = values[3] as String
        VoiceAssistantUiState(
            voiceState = currentState,
            amplitude = if (currentState == VoiceUiState.LISTENING) rms else 0f,
            transcript = partial.ifBlank { finalTranscript },
            assistantReply = values[4] as String,
            isOnline = values[5] as Boolean,
            preferences = values[6] as UserPreferences,
            continuousConversation = values[7] as Boolean,
            showTranscriptCard = values[8] as Boolean,
            isCarAudioConnected = values[9] as Boolean,
            shouldOpenCarMode = values[10] as Boolean
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = VoiceAssistantUiState()
    )

    fun consumeCarModeNavigation() {
        shouldOpenCarMode.value = false
    }

    fun ensureLiveListening() {
        isCarAudioConnected.value = audioFocusManager.isCarOrBluetoothAudioConnected()
        audioFocusManager.startCarMediaSession { action ->
            when (action) {
                CarMediaAction.TOGGLE_MIC -> onMicButtonPressed()
                CarMediaAction.SKIP_AD -> runQuickAutomation(AutomationRequest.SkipAd)
            }
        }
        if (hasAutoStarted) {
            if (voiceState.value == VoiceUiState.PAUSED && !manuallyPaused) {
                consecutiveSpeechErrors = 0
                continuousMode.value = true
                startListeningInternal()
            }
            return
        }
        hasAutoStarted = true
        manuallyPaused = false
        consecutiveSpeechErrors = 0
        continuousMode.value = true
        startListeningInternal()
    }

    fun onMicButtonPressed() {
        restartJob?.cancel()
        isCarAudioConnected.value = audioFocusManager.isCarOrBluetoothAudioConnected()
        when (voiceState.value) {
            VoiceUiState.SPEAKING -> {
                manuallyPaused = false
                consecutiveSpeechErrors = 0
                textToSpeech.stop()
                continuousMode.value = true
                startListeningInternal()
            }
            VoiceUiState.LISTENING -> {
                manuallyPaused = true
                continuousMode.value = false
                geminiLiveClient.stop()
                speechRecognizer.stopListening()
                voiceState.value = VoiceUiState.PAUSED
            }
            VoiceUiState.PAUSED, VoiceUiState.IDLE -> {
                manuallyPaused = false
                consecutiveSpeechErrors = 0
                continuousMode.value = true
                startListeningInternal()
            }
            VoiceUiState.THINKING -> {
                queryJob?.cancel()
                manuallyPaused = false
                consecutiveSpeechErrors = 0
                continuousMode.value = true
                startListeningInternal()
            }
        }
    }

    fun togglePause() {
        restartJob?.cancel()
        queryJob?.cancel()
        if (voiceState.value == VoiceUiState.PAUSED) {
            manuallyPaused = false
            consecutiveSpeechErrors = 0
            continuousMode.value = true
            startListeningInternal()
        } else {
            manuallyPaused = true
            continuousMode.value = false
            geminiLiveClient.stop()
            speechRecognizer.cancel()
            textToSpeech.stop()
            voiceState.value = VoiceUiState.PAUSED
        }
    }

    fun cycleLanguage() {
        viewModelScope.launch {
            val current = preferencesRepository.preferencesFlow.first().preferredLanguage
            val next = when (current) {
                EvaLanguage.ENGLISH -> EvaLanguage.HINDI
                EvaLanguage.HINDI -> EvaLanguage.HINGLISH
                EvaLanguage.HINGLISH -> EvaLanguage.RUSSIAN
                EvaLanguage.RUSSIAN -> EvaLanguage.ENGLISH
            }
            preferencesRepository.setLanguage(next)
        }
    }

    fun toggleTranscriptConverter() {
        showTranscriptCard.value = !showTranscriptCard.value
    }

    fun saveTranscriptAsNote() {
        val text = transcript.value.trim()
        if (text.isEmpty()) return
        viewModelScope.launch {
            dataRepository.saveNote(
                title = "Voice Note (${text.take(28)})",
                content = text
            )
            assistantReply.value = "Saved your voice transcript to Notes, Boss."
        }
    }

    fun submitPromptDirectly(prompt: String) {
        speechRecognizer.cancel()
        transcript.value = prompt
        handleSpokenQuery(prompt)
    }

    fun runQuickAutomation(request: AutomationRequest) {
        viewModelScope.launch {
            speechRecognizer.cancel()
            val prefs = preferencesRepository.preferencesFlow.first()
            val res = actionExecutor.execute(request, userConfirmed = false)
            val convId = voiceConversationId ?: run {
                val id = dataRepository.createConversation("Car / Quick Action")
                voiceConversationId = id
                id
            }
            speakAndRecord(convId, res.message, isOffline = true, model = "Local Automation", prefs = prefs)
        }
    }

    fun startListeningInternal() {
        restartJob?.cancel()
        listenJob?.cancel()
        EvaMicCoordinator.acquireForegroundMic()
        listenJob = viewModelScope.launch {
            isCarAudioConnected.value = audioFocusManager.isCarOrBluetoothAudioConnected()
            audioFocusManager.startCarMediaSession { action ->
                when (action) {
                    CarMediaAction.TOGGLE_MIC -> onMicButtonPressed()
                    CarMediaAction.SKIP_AD -> runQuickAutomation(AutomationRequest.SkipAd)
                }
            }
            geminiLiveClient.stop()
            val prefs = preferencesRepository.preferencesFlow.first()
            val online = networkMonitor.isCurrentlyOnline()
            val preferOffline = prefs.connectionMode == EvaConnectionMode.OFFLINE_ONLY || !online
            voiceState.value = VoiceUiState.LISTENING
            speechRecognizer.startListening(
                language = prefs.preferredLanguage,
                preferOffline = preferOffline,
                allowOnlineFallback = prefs.connectionMode != EvaConnectionMode.OFFLINE_ONLY && online,
                onResult = { spoken ->
                    consecutiveSpeechErrors = 0
                    transcript.value = spoken
                    handleSpokenQuery(spoken)
                },
                onError = { errMsg ->
                    val isPerm = errMsg.contains("permission", true)
                    val noPack = errMsg.contains("offline pack", true) ||
                        errMsg.contains("offline voice pack", true) ||
                        errMsg.contains("not available", true)
                    val isTrans = errMsg.contains("busy", true) ||
                        errMsg.contains("Reconnecting mic", true) ||
                        errMsg.contains("catch", true) ||
                        errMsg.contains("timed out", true)
                    if (!isTrans || consecutiveSpeechErrors >= 2) {
                        assistantReply.value = errMsg
                    }
                    val retry = continuousMode.value &&
                        !manuallyPaused &&
                        voiceState.value != VoiceUiState.PAUSED &&
                        !isPerm && !noPack && consecutiveSpeechErrors < 5
                    if (retry) {
                        consecutiveSpeechErrors += 1
                        val ms = minOf(1200L + consecutiveSpeechErrors * 500L, 3800L)
                        scheduleContinuousRestart(ms)
                    } else {
                        voiceState.value = VoiceUiState.PAUSED
                    }
                }
            )
        }
    }


    private fun startGeminiLiveSession(prefs: UserPreferences) {
        speechRecognizer.cancel()
        textToSpeech.stop()
        audioFocusManager.requestDuplexCarFocus()
        val liveReplyBuffer = StringBuilder()
        val liveUserBuffer = StringBuilder()

        geminiLiveClient.start(
            apiKey = prefs.geminiApiKey,
            voiceName = prefs.liveVoiceName,
            language = prefs.preferredLanguage,
            userName = prefs.userName,
            onStateChanged = { newState ->
                if (newState == VoiceUiState.LISTENING && liveReplyBuffer.isNotEmpty()) {
                    liveReplyBuffer.clear()
                    liveUserBuffer.clear()
                }
                voiceState.value = newState
            },
            onUserTranscript = { chunk ->
                liveUserBuffer.append(chunk)
                transcript.value = liveUserBuffer.toString().trim()
            },
            onAssistantTranscript = { chunk ->
                liveReplyBuffer.append(chunk)
                assistantReply.value = liveReplyBuffer.toString().trim()
            },
            onToolCall = { toolName, args ->
                val req: AutomationRequest? = when (toolName) {
                    "open_app" -> args.optString("app_name").takeIf { it.isNotBlank() }?.let { AutomationRequest.OpenApp(it) }
                    "close_app" -> args.optString("app_name").takeIf { it.isNotBlank() }?.let { AutomationRequest.CloseApp(it) }
                    "navigate_maps" -> args.optString("destination").takeIf { it.isNotBlank() }?.let { AutomationRequest.NavigateTo(it) }
                        ?: AutomationRequest.OpenApp("Google Maps")
                    "play_youtube" -> args.optString("query").takeIf { it.isNotBlank() }?.let { AutomationRequest.PlayYouTube(it) }
                        ?: AutomationRequest.OpenApp("YouTube")
                    "skip_ad" -> AutomationRequest.SkipAd
                    "go_home" -> AutomationRequest.AccessibilityAction(AccessibilityCommand.GO_HOME)
                    "adjust_volume" -> when (args.optString("direction").uppercase(java.util.Locale.ROOT)) {
                        "UP" -> AutomationRequest.AdjustVolume(VolumeDirection.UP)
                        "DOWN" -> AutomationRequest.AdjustVolume(VolumeDirection.DOWN)
                        "MUTE" -> AutomationRequest.AdjustVolume(VolumeDirection.MUTE)
                        else -> null
                    }
                    "open_settings" -> AutomationRequest.OpenSettings(args.optString("section").takeIf { it.isNotBlank() })
                    "set_alarm" -> {
                        val hour = args.optInt("hour", -1)
                        val minute = args.optInt("minute", -1)
                        val label = args.optString("label").takeIf { it.isNotBlank() }
                        if (hour in 0..23 && minute in 0..59) {
                            AutomationRequest.SetAlarm(hour = hour, minute = minute, label = label)
                        } else {
                            AutomationRequest.SetAlarm(hour = null, minute = null, label = label)
                        }
                    }
                    "open_url" -> {
                        val raw = buildString {
                            append(args.optString("url"))
                            val pkg = args.optString("browser_package")
                            if (pkg.isNotBlank()) append("|").append(pkg)
                        }
                        EvaActionTagParser.parseUrlArg(raw)
                    }
                    "read_notifications" -> AutomationRequest.ReadNotifications()
                    "save_note" -> AutomationRequest.SaveNote(
                        title = args.optString("title").ifBlank { "Note from Boss" },
                        content = args.optString("content").ifBlank { "Quick note" }
                    )
                    "create_reminder" -> AutomationRequest.CreateReminder(
                        title = args.optString("title").ifBlank { "Reminder" }
                    )
                    "open_car_mode" -> {
                        shouldOpenCarMode.value = true
                        AutomationRequest.OpenCarMode
                    }
                    "set_torch" -> {
                        val raw = args.optString("enabled").trim().lowercase(java.util.Locale.ROOT)
                        val enabled = raw != "false" && raw != "off" && raw != "0"
                        AutomationRequest.SetTorch(enabled)
                    }
                    "make_call" -> args.optString("target").trim().takeIf { it.isNotBlank() }?.let {
                        AutomationRequest.MakeCall(it)
                    }
                    "draft_whatsapp" -> {
                        val recipient = args.optString("recipient").trim().takeIf { it.isNotBlank() }
                        val message = args.optString("message").trim()
                        AutomationRequest.DraftWhatsApp(recipient = recipient, message = message)
                    }
                    "tap_on_screen" -> args.optString("target").trim().takeIf { it.isNotBlank() }?.let {
                        AutomationRequest.TapOnScreen(it)
                    }
                    "type_on_screen" -> args.optString("text").trim().takeIf { it.isNotBlank() }?.let {
                        AutomationRequest.TypeOnScreen(
                            text = it,
                            intoHint = args.optString("field_hint").trim().takeIf { h -> h.isNotBlank() }
                        )
                    }
                    else -> null
                }
                if (req != null) {
                    actionExecutor.execute(req, userConfirmed = false).message
                } else {
                    "Unsupported tool: $toolName"
                }
            },
            onError = { errMsg ->
                assistantReply.value = errMsg
                // Automatic fallback to standard SpeechRecognizer + Termux/Offline
                viewModelScope.launch {
                    val online = networkMonitor.isCurrentlyOnline()
                    val preferOffline = prefs.connectionMode == EvaConnectionMode.OFFLINE_ONLY || !online
                    voiceState.value = VoiceUiState.LISTENING
                    speechRecognizer.startListening(
                        language = prefs.preferredLanguage,
                        preferOffline = preferOffline,
                        allowOnlineFallback = prefs.connectionMode != EvaConnectionMode.OFFLINE_ONLY && online,
                        onResult = { spoken ->
                            consecutiveSpeechErrors = 0
                            transcript.value = spoken
                            handleSpokenQuery(spoken)
                        },
                        onError = { err ->
                            assistantReply.value = err
                            val retry = continuousMode.value &&
                                voiceState.value != VoiceUiState.PAUSED &&
                                !err.contains("offline pack", true) &&
                                consecutiveSpeechErrors < 2
                            if (retry) {
                                consecutiveSpeechErrors += 1
                                val ms = minOf(1500L + consecutiveSpeechErrors * 600L, 4200L)
                                scheduleContinuousRestart(ms)
                            } else {
                                voiceState.value = VoiceUiState.PAUSED
                            }
                        }
                    )
                }
            }
        )
    }

    private fun scheduleContinuousRestart(delayMs: Long = 600L) {
        restartJob?.cancel()
        restartJob = viewModelScope.launch {
            delay(delayMs)
            if (continuousMode.value &&
                voiceState.value != VoiceUiState.PAUSED &&
                voiceState.value != VoiceUiState.SPEAKING &&
                voiceState.value != VoiceUiState.THINKING
            ) {
                startListeningInternal()
            }
        }
    }

    private fun handleSpokenQuery(spoken: String) {
        queryJob?.cancel()
        queryJob = viewModelScope.launch {
            voiceState.value = VoiceUiState.THINKING
            val prefs = preferencesRepository.preferencesFlow.first()

            val convId = voiceConversationId ?: run {
                val id = dataRepository.createConversation("Voice: ${spoken.take(32)}")
                voiceConversationId = id
                id
            }

            dataRepository.addMessage(
                ChatMessage(
                    conversationId = convId,
                    role = MessageRole.USER,
                    content = spoken
                )
            )

            if (awaitingAlarmTime) {
                val parsedClock = EvaActionTagParser.parseClockTime(spoken)
                if (parsedClock != null) {
                    awaitingAlarmTime = false
                    val label = pendingAlarmLabel
                    pendingAlarmLabel = null
                    val res = actionExecutor.execute(
                        AutomationRequest.SetAlarm(parsedClock.first, parsedClock.second, label),
                        userConfirmed = false
                    )
                    speakAndRecord(convId, res.message, isOffline = true, model = "Local Automation", prefs = prefs)
                    return@launch
                }
                awaitingAlarmTime = false
                pendingAlarmLabel = null
            }

            val detectedLangCode = EvaLanguageDetector.detect(spoken, prefs.preferredLanguage).code
            val cmd = localCommandProcessor.parseAutomationCommand(spoken)
            if (cmd != null) {
                awaitingMapDestination = cmd is AutomationRequest.OpenApp &&
                    cmd.appName.contains("map", ignoreCase = true)
                if (cmd is AutomationRequest.SetAlarm && (cmd.hour == null || cmd.minute == null)) {
                    awaitingAlarmTime = true
                    pendingAlarmLabel = cmd.label
                    val promptReply = when (detectedLangCode) {
                        "ru" -> "На какое время поставить будильник, Босс?"
                        "hi" -> "बॉस, कितने बजे का अलार्म लगाऊँ?"
                        "hinglish" -> "Boss, kitne baje ka alarm lagana hai?"
                        else -> "What time should I set the alarm for, Boss?"
                    }
                    actionExecutor.execute(cmd, userConfirmed = false, languageCode = detectedLangCode)
                    speakAndRecord(convId, promptReply, isOffline = true, model = "Local Automation", prefs = prefs)
                    return@launch
                }
                if (cmd is AutomationRequest.OpenCarMode) {
                    shouldOpenCarMode.value = true
                }
                val res = actionExecutor.execute(cmd, userConfirmed = false, languageCode = detectedLangCode)
                speakAndRecord(convId, res.message, isOffline = true, model = "Local Automation", prefs = prefs)
                return@launch
            }

            if (awaitingMapDestination && spoken.split(" ").size <= 4) {
                awaitingMapDestination = false
                val res = actionExecutor.execute(AutomationRequest.NavigateTo(spoken.trim()), userConfirmed = false)
                speakAndRecord(convId, res.message, isOffline = true, model = "Local Automation", prefs = prefs)
                return@launch
            }
            awaitingMapDestination = false

            // Optional Termux planner: turn a complex goal into verifiable screen steps.
            if (evaBackendClient.isReachable()) {
                val plannedSteps = evaBackendClient.screenPlan(spoken).getOrNull()
                if (!plannedSteps.isNullOrEmpty()) {
                    val planRequest = AutomationRequest.RunScreenPlan(spoken, plannedSteps)
                    val planResult = actionExecutor.execute(planRequest, userConfirmed = false)
                    if (planResult.success) {
                        speakAndRecord(convId, planResult.message, isOffline = true, model = "EVA Planner", prefs = prefs)
                        return@launch
                    }
                }
            }

            val history = dataRepository.getMessagesOnce(convId).dropLast(1)
            val memories = if (prefs.memoryEnabled) dataRepository.getMemoriesOnce() else emptyList()

            var spokenFromPartial = false
            try {
                aiRouter.respond(
                    prompt = spoken,
                    history = history,
                    memories = memories,
                    language = prefs.preferredLanguage,
                    modelOption = prefs.selectedModel,
                    concise = true
                ).collect { event ->
                    when (event) {
                        is EvaAiRouter.RouteEvent.Partial -> {
                            spokenFromPartial = true
                            // Never let a half-written [ACTION:...] tag flash on screen.
                            assistantReply.value = EvaActionTagParser.sanitize(event.accumulated)
                        }
                        is EvaAiRouter.RouteEvent.Reset -> {
                            assistantReply.value = ""
                        }
                        is EvaAiRouter.RouteEvent.Completed -> {
                            val parsed = EvaActionTagParser.parse(event.text)
                            var lastFailure: String? = null
                            parsed.actions.forEach { action ->
                                if (action is AutomationRequest.OpenCarMode) {
                                    shouldOpenCarMode.value = true
                                }
                                val res = actionExecutor.execute(action, userConfirmed = false)
                                if (!res.success && res.message.isNotBlank()) {
                                    lastFailure = res.message
                                }
                            }
                            val reply = when {
                                lastFailure != null -> lastFailure.orEmpty()
                                parsed.text.isNotBlank() -> parsed.text
                                parsed.actions.isNotEmpty() -> "Done, Boss."
                                else -> event.text
                            }
                            speakAndRecord(
                                convId,
                                reply,
                                isOffline = event.isOffline,
                                model = event.modelUsed,
                                prefs = prefs
                            )
                        }
                        is EvaAiRouter.RouteEvent.Exhausted -> {
                            speakAndRecord(
                                convId,
                                event.text,
                                isOffline = true,
                                model = "Fallback",
                                prefs = prefs
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                // Router already handles provider failures; this is the last-resort guard.
                val reply = if (spokenFromPartial) {
                    "Boss, I lost the connection mid-reply. Please say that again."
                } else {
                    "Boss, I couldn't reach any AI engine. Check the Termux backend on port 8765."
                }
                speakAndRecord(convId, reply, isOffline = true, model = "Fallback", prefs = prefs)
            }
        }
    }

    private fun extractActionFromAiReply(rawReply: String): Pair<String, AutomationRequest?> {
        val parsed = EvaActionTagParser.parse(rawReply)
        return parsed.text to parsed.primaryAction
    }

    private suspend fun speakAndRecord(
        convId: Long,
        reply: String,
        isOffline: Boolean,
        model: String,
        prefs: UserPreferences
    ) {
        // Ensure mic is completely off before TTS starts so EVA never hears herself
        speechRecognizer.cancel()
        assistantReply.value = reply
        dataRepository.addMessage(
            ChatMessage(
                conversationId = convId,
                role = MessageRole.ASSISTANT,
                content = reply,
                isOffline = isOffline,
                modelUsed = model
            )
        )
        voiceState.value = VoiceUiState.SPEAKING
        textToSpeech.speak(
            text = reply,
            language = prefs.preferredLanguage,
            voiceName = prefs.selectedVoiceName,
            speechRate = prefs.speechRate,
            speechPitch = prefs.speechPitch,
            onDone = {
                if (continuousMode.value && voiceState.value != VoiceUiState.PAUSED) {
                    scheduleContinuousRestart(900L)
                } else {
                    voiceState.value = VoiceUiState.IDLE
                }
            }
        )
    }

    fun stopAllVoice() {
        restartJob?.cancel()
        listenJob?.cancel()
        queryJob?.cancel()
        hasAutoStarted = false
        manuallyPaused = false
        consecutiveSpeechErrors = 0
        awaitingAlarmTime = false
        pendingAlarmLabel = null
        continuousMode.value = false
        geminiLiveClient.stop()
        speechRecognizer.cancel()
        textToSpeech.stop()
        audioFocusManager.stopCarMediaSession()
        audioFocusManager.abandonFocus()
        EvaMicCoordinator.releaseForegroundMic()
        voiceState.value = VoiceUiState.IDLE
    }

    override fun onCleared() {
        super.onCleared()
        restartJob?.cancel()
        listenJob?.cancel()
        queryJob?.cancel()
        geminiLiveClient.stop()
        speechRecognizer.cancel()
        textToSpeech.stop()
        audioFocusManager.stopCarMediaSession()
        audioFocusManager.abandonFocus()
        EvaMicCoordinator.releaseForegroundMic()
    }
}
