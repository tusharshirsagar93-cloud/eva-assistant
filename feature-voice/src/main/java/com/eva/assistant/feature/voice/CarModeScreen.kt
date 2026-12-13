package com.eva.assistant.feature.voice

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.eva.assistant.core.ai.AutomationRequest
import com.eva.assistant.core.model.VoiceUiState
import com.eva.assistant.core.ui.components.EvaGlowingOrb
import com.eva.assistant.core.ui.theme.EvaColors

@Composable
fun CarModeScreen(
    state: VoiceAssistantUiState,
    onExitCarMode: () -> Unit,
    onAutoStartLive: () -> Unit,
    onStopVoiceOnLeave: () -> Unit,
    onMicClick: () -> Unit,
    onPauseClick: () -> Unit,
    onQuickAction: (AutomationRequest) -> Unit
) {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val isLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE || config.screenWidthDp >= 600

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onMicClick()
    }

    // Keep Car Head Unit / Dashboard screen awake while in Car Mode
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onStopVoiceOnLeave()
        }
    }

    LaunchedEffect(Unit) {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            onAutoStartLive()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val statusText = when (state.voiceState) {
        VoiceUiState.LISTENING -> "Listening (Media Paused)..."
        VoiceUiState.THINKING -> "Thinking..."
        VoiceUiState.SPEAKING -> "EVA Speaking..."
        VoiceUiState.PAUSED -> "Mic Paused — Tap Orb"
        VoiceUiState.IDLE -> "Tap Orb to Speak"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(EvaColors.DeepRoyalBottom)
            .systemBarsPadding()
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        // Top Driving Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = EvaColors.GlassSurface,
                    border = BorderStroke(1.dp, EvaColors.GlassBorder),
                    modifier = Modifier.clickable(onClick = onExitCarMode)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Exit Car Mode",
                            tint = EvaColors.TextPrimary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Exit",
                            style = MaterialTheme.typography.titleSmall,
                            color = EvaColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Icon(
                    imageVector = Icons.Rounded.DirectionsCar,
                    contentDescription = null,
                    tint = EvaColors.CyanGlow,
                    modifier = Modifier.size(26.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "EVA Car Mode",
                    style = MaterialTheme.typography.titleLarge,
                    color = EvaColors.TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (state.isCarAudioConnected) EvaColors.CyanGlow.copy(alpha = 0.18f) else EvaColors.GlassSurface,
                border = BorderStroke(
                    1.dp,
                    if (state.isCarAudioConnected) EvaColors.CyanGlow else EvaColors.GlassBorder
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BluetoothAudio,
                        contentDescription = null,
                        tint = if (state.isCarAudioConnected) EvaColors.CyanGlow else EvaColors.TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (state.isCarAudioConnected) "Car Audio Active" else "Phone Speaker",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (state.isCarAudioConnected) EvaColors.CyanGlow else EvaColors.TextSecondary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (isLandscape) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(modifier = Modifier.clickable(onClick = onMicClick)) {
                        EvaGlowingOrb(
                            voiceState = state.voiceState,
                            amplitude = state.amplitude,
                            size = 180.dp
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.titleMedium,
                        color = EvaColors.CyanGlow,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1.3f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    CarTranscriptBox(state = state, modifier = Modifier.weight(1f))
                    Spacer(modifier = Modifier.height(12.dp))
                    CarQuickControls(
                        isPaused = state.voiceState == VoiceUiState.PAUSED,
                        onPauseClick = onPauseClick,
                        onQuickAction = onQuickAction
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(modifier = Modifier.clickable(onClick = onMicClick)) {
                        EvaGlowingOrb(
                            voiceState = state.voiceState,
                            amplitude = state.amplitude,
                            size = 190.dp
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.titleMedium,
                        color = EvaColors.CyanGlow,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                CarTranscriptBox(
                    state = state,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(vertical = 12.dp)
                )

                CarQuickControls(
                    isPaused = state.voiceState == VoiceUiState.PAUSED,
                    onPauseClick = onPauseClick,
                    onQuickAction = onQuickAction
                )
            }
        }
    }
}

@Composable
private fun CarTranscriptBox(
    state: VoiceAssistantUiState,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = EvaColors.GlassSurface,
        border = BorderStroke(1.dp, EvaColors.GlassBorder)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = if (state.transcript.isNotBlank()) "You: ${state.transcript}" else "Say: \"YouTube par gaana bajao\" or \"Navigate to Airport\"",
                style = MaterialTheme.typography.titleMedium,
                color = EvaColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (state.assistantReply.isNotBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "EVA: ${state.assistantReply}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = EvaColors.CyanGlow,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun CarQuickControls(
    isPaused: Boolean,
    onPauseClick: () -> Unit,
    onQuickAction: (AutomationRequest) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CarActionButton(
                label = "Maps",
                icon = Icons.Rounded.Map,
                accent = EvaColors.CyanGlow,
                modifier = Modifier.weight(1f),
                onClick = { onQuickAction(AutomationRequest.OpenApp("Google Maps")) }
            )
            CarActionButton(
                label = "YouTube",
                icon = Icons.Rounded.PlayCircle,
                accent = EvaColors.PurplePrimary,
                modifier = Modifier.weight(1f),
                onClick = { onQuickAction(AutomationRequest.OpenApp("YouTube")) }
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CarActionButton(
                label = "Skip Ad",
                icon = Icons.Rounded.FastForward,
                accent = EvaColors.CyanGlow,
                modifier = Modifier.weight(1f),
                onClick = { onQuickAction(AutomationRequest.SkipAd) }
            )
            CarActionButton(
                label = if (isPaused) "Resume Mic" else "Pause Mic",
                icon = if (isPaused) Icons.Rounded.Mic else Icons.Rounded.Pause,
                accent = EvaColors.TextPrimary,
                modifier = Modifier.weight(1f),
                onClick = onPauseClick
            )
        }
    }
}

@Composable
private fun CarActionButton(
    label: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(64.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = EvaColors.GlassSurface,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(imageVector = icon, contentDescription = label, tint = accent, modifier = Modifier.size(26.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                color = EvaColors.TextPrimary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}
