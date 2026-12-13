package com.eva.assistant.feature.voice

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.eva.assistant.core.model.EvaLanguage
import com.eva.assistant.core.model.VoiceUiState
import com.eva.assistant.core.ui.components.EvaAuroraWave
import com.eva.assistant.core.ui.components.EvaBottomTab
import com.eva.assistant.core.ui.components.EvaCircleIconButton
import com.eva.assistant.core.ui.components.EvaGlassCard
import com.eva.assistant.core.ui.components.EvaGlowingOrb
import com.eva.assistant.core.ui.theme.EvaColors
import kotlin.math.sin

@Composable
fun VoiceAssistantScreen(
    state: VoiceAssistantUiState,
    onBack: () -> Unit,
    onAutoStartLive: () -> Unit = {},
    onStopVoiceOnLeave: () -> Unit = {},
    onMicClick: () -> Unit,
    onPauseClick: () -> Unit,
    onCycleLanguage: () -> Unit,
    onToggleTranscriptConverter: () -> Unit,
    onSaveTranscriptNote: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCarMode: () -> Unit = {},
    onSuggestionClick: (String) -> Unit = {},
    onTabSelected: (EvaBottomTab) -> Unit
) {
    val context = LocalContext.current
    val isRussian = state.preferences.preferredLanguage == EvaLanguage.RUSSIAN

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onMicClick()
        }
    }

    DisposableEffect(Unit) {
        onDispose { onStopVoiceOnLeave() }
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

    val handleMicTap = {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            onMicClick()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val statusText = when (state.voiceState) {
        VoiceUiState.LISTENING -> if (isRussian) "Слушаю..." else "I'm listening..."
        VoiceUiState.THINKING -> if (isRussian) "Думаю..." else "Thinking..."
        VoiceUiState.SPEAKING -> if (isRussian) "Отвечаю..." else "Speaking..."
        VoiceUiState.PAUSED -> if (isRussian) "Пауза" else "Paused"
        VoiceUiState.IDLE -> if (isRussian) "Нажмите на микрофон" else "Tap mic to speak..."
    }

    val suggestions = if (isRussian) {
        listOf("Объясни квантовую физику", "Идеи полезного ужина", "Напиши короткий рассказ")
    } else {
        listOf("Explain quantum computing", "Healthy meal ideas", "Write a short story")
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(EvaColors.BackgroundBrush)
            .systemBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top bar matching target mockup
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                EvaCircleIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    onClick = onBack
                )

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "EVA Assistant",
                        style = MaterialTheme.typography.titleMedium,
                        color = EvaColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (state.isOnline) EvaColors.OnlineGreen else EvaColors.OfflineAmber)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (state.isOnline) (if (isRussian) "Онлайн" else "Online") else (if (isRussian) "Офлайн" else "Offline"),
                            style = MaterialTheme.typography.labelSmall,
                            color = EvaColors.TextSecondary
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EvaCircleIconButton(
                        icon = Icons.Rounded.DirectionsCar,
                        contentDescription = "Car Mode",
                        onClick = onOpenCarMode
                    )
                    EvaCircleIconButton(
                        icon = Icons.Rounded.Tune,
                        contentDescription = "Settings",
                        onClick = onOpenSettings
                    )
                }
            }

            // Huge Glowing Orb + Aurora Wave
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(230.dp),
                contentAlignment = Alignment.Center
            ) {
                EvaAuroraWave(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp),
                    alpha = 0.72f
                )
                Box(modifier = Modifier.clickable(onClick = handleMicTap)) {
                    EvaGlowingOrb(
                        size = 200.dp,
                        voiceState = state.voiceState,
                        amplitude = state.amplitude
                    )
                }
            }

            // Status & Live Transcript
            Column(
                modifier = Modifier.padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.headlineSmall,
                    color = EvaColors.TextPrimary,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = state.transcript.ifBlank {
                        if (isRussian) "Спросите что угодно" else "Ask me anything"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = EvaColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                AnimatedVisibility(visible = state.assistantReply.isNotBlank()) {
                    EvaGlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        shape = RoundedCornerShape(18.dp),
                        backgroundColor = EvaColors.GlassSurfaceElevated,
                        borderColor = EvaColors.GlassBorderBright
                    ) {
                        Text(
                            text = state.assistantReply,
                            style = MaterialTheme.typography.bodyMedium,
                            color = EvaColors.CyanGlow,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            // 3 Frosted Glass Prompt Suggestion Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                suggestions.forEach { chipText ->
                    EvaGlassCard(
                        modifier = Modifier
                            .weight(1f)
                            .height(74.dp),
                        shape = RoundedCornerShape(16.dp),
                        backgroundColor = EvaColors.GlassSurface,
                        borderColor = EvaColors.GlassBorder,
                        onClick = { onSuggestionClick(chipText) }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = chipText,
                                style = MaterialTheme.typography.bodySmall,
                                color = EvaColors.TextPrimary,
                                textAlign = TextAlign.Center,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Bottom Control Bar: Keyboard | Waveform + Glowing Mic | Close
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                EvaAudioWaveformBar(
                    voiceState = state.voiceState,
                    amplitude = state.amplitude,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .padding(horizontal = 52.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    EvaCircleIconButton(
                        icon = Icons.Outlined.Keyboard,
                        contentDescription = "Switch to Chat",
                        onClick = { onTabSelected(EvaBottomTab.CHAT) },
                        size = 48.dp
                    )

                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .shadow(16.dp, CircleShape, ambientColor = EvaColors.PurplePrimary, spotColor = EvaColors.CyanGlow)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(EvaColors.PurplePrimary, EvaColors.PinkGlow)
                                )
                            )
                            .clickable(onClick = handleMicTap),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (state.voiceState == VoiceUiState.LISTENING) Icons.Rounded.Pause else Icons.Rounded.Mic,
                            contentDescription = "Mic",
                            tint = Color.White,
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    EvaCircleIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Close Voice",
                        onClick = onBack,
                        size = 48.dp
                    )
                }
            }
        }
    }
}

@Composable
private fun EvaAudioWaveformBar(
    voiceState: VoiceUiState,
    amplitude: Float,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 6.283f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart),
        label = "phase"
    )
    Canvas(modifier = modifier) {
        val midY = size.height / 2f
        val activeAmp = when (voiceState) {
            VoiceUiState.LISTENING -> (0.28f + amplitude * 0.72f)
            VoiceUiState.SPEAKING -> 0.55f
            else -> 0.12f
        }
        val bars = 36
        val step = size.width / bars
        for (i in 0 until bars) {
            val x = i * step + step / 2f
            val h = (sin(phase + i * 0.45f) * 0.5f + 0.5f) * (size.height * 0.8f * activeAmp) + 4f
            drawLine(
                color = if (i % 2 == 0) EvaColors.CyanGlow.copy(alpha = 0.8f) else EvaColors.PurpleSoft.copy(alpha = 0.8f),
                start = Offset(x, midY - h / 2f),
                end = Offset(x, midY + h / 2f),
                strokeWidth = 3f,
                cap = StrokeCap.Round
            )
        }
    }
}
