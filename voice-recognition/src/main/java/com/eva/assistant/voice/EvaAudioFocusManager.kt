package com.eva.assistant.voice

import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.view.KeyEvent
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

enum class CarMediaAction {
    TOGGLE_MIC,
    SKIP_AD
}

@Singleton
class EvaAudioFocusManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    private var currentFocusRequest: AudioFocusRequest? = null
    private var scoActive = false
    private var mediaSession: MediaSession? = null
    private var lastMediaEventMs = 0L

    fun requestListeningFocus() {
        abandonFocus()
        routeCarOrBluetoothMicIfConnected()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener { }
                .build()
            currentFocusRequest = req
            audioManager.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                null,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
            )
        }
    }

    fun requestDuplexCarFocus() {
        requestListeningFocus()
    }

    fun requestSpeakingFocus() {
        abandonFocus()
        // Speak over A2DP / car stereo / speaker rather than narrowband HFP phone call audio.
        clearCarBluetoothMicRoute()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener { }
                .build()
            currentFocusRequest = req
            audioManager.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                null,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            )
        }
    }

    fun abandonFocus() {
        clearCarBluetoothMicRoute()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            currentFocusRequest?.let { req ->
                runCatching { audioManager.abandonAudioFocusRequest(req) }
            }
            currentFocusRequest = null
        } else {
            @Suppress("DEPRECATION")
            runCatching { audioManager.abandonAudioFocus(null) }
        }
    }

    fun isCarOrBluetoothAudioConnected(): Boolean {
        val inCarUi = runCatching {
            uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_CAR
        }.getOrDefault(false)
        if (inCarUi) return true

        val outputs = runCatching { audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull()
        val inputs = runCatching { audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS) }.getOrNull()
        val devices = buildList {
            if (outputs != null) addAll(outputs)
            if (inputs != null) addAll(inputs)
        }
        return devices.any { device ->
            device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                device.type == AudioDeviceInfo.TYPE_AUX_LINE ||
                device.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && device.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
    }

    fun startCarMediaSession(onAction: (CarMediaAction) -> Unit) {
        if (mediaSession != null) return
        runCatching {
            val session = MediaSession(context, "EVA_CAR_SESSION")
            @Suppress("DEPRECATION")
            session.setFlags(
                MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS
            )
            session.setPlaybackState(
                PlaybackState.Builder()
                    .setActions(
                        PlaybackState.ACTION_PLAY_PAUSE or
                            PlaybackState.ACTION_PLAY or
                            PlaybackState.ACTION_PAUSE or
                            PlaybackState.ACTION_SKIP_TO_NEXT
                    )
                    .setState(PlaybackState.STATE_PAUSED, 0L, 1f)
                    .build()
            )
            session.setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    dispatchMediaAction(CarMediaAction.TOGGLE_MIC, onAction)
                }

                override fun onPause() {
                    dispatchMediaAction(CarMediaAction.TOGGLE_MIC, onAction)
                }

                override fun onSkipToNext() {
                    dispatchMediaAction(CarMediaAction.SKIP_AD, onAction)
                }

                override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                    val event: KeyEvent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                    }
                    if (event == null || event.action != KeyEvent.ACTION_DOWN) {
                        return super.onMediaButtonEvent(mediaButtonIntent)
                    }
                    return when (event.keyCode) {
                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                        KeyEvent.KEYCODE_MEDIA_PLAY,
                        KeyEvent.KEYCODE_MEDIA_PAUSE,
                        KeyEvent.KEYCODE_HEADSETHOOK,
                        KeyEvent.KEYCODE_VOICE_ASSIST -> {
                            dispatchMediaAction(CarMediaAction.TOGGLE_MIC, onAction)
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_NEXT -> {
                            dispatchMediaAction(CarMediaAction.SKIP_AD, onAction)
                            true
                        }
                        else -> super.onMediaButtonEvent(mediaButtonIntent)
                    }
                }
            })
            session.isActive = true
            mediaSession = session
        }
    }

    fun stopCarMediaSession() {
        runCatching {
            mediaSession?.isActive = false
            mediaSession?.release()
        }
        mediaSession = null
    }

    private fun dispatchMediaAction(action: CarMediaAction, callback: (CarMediaAction) -> Unit) {
        val now = System.currentTimeMillis()
        if (now - lastMediaEventMs < 350L) return
        lastMediaEventMs = now
        callback(action)
    }

    private fun routeCarOrBluetoothMicIfConnected() {
        val hasScoOrBle = runCatching {
            val inputs = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
            inputs.any {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
            }
        }.getOrDefault(false)
        if (!hasScoOrBle) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                val commDevices = audioManager.availableCommunicationDevices
                val preferred = commDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }
                    ?: commDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
                if (preferred != null) {
                    audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                    if (audioManager.setCommunicationDevice(preferred)) {
                        scoActive = true
                    }
                }
            }
        } else {
            runCatching {
                @Suppress("DEPRECATION")
                if (!audioManager.isBluetoothScoOn) {
                    audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                    @Suppress("DEPRECATION")
                    audioManager.startBluetoothSco()
                    @Suppress("DEPRECATION")
                    audioManager.isBluetoothScoOn = true
                    scoActive = true
                }
            }
        }
    }

    private fun clearCarBluetoothMicRoute() {
        if (!scoActive) return
        scoActive = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                audioManager.clearCommunicationDevice()
                audioManager.mode = AudioManager.MODE_NORMAL
            }
        } else {
            runCatching {
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = false
                @Suppress("DEPRECATION")
                audioManager.stopBluetoothSco()
                audioManager.mode = AudioManager.MODE_NORMAL
            }
        }
    }
}
