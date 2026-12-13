package com.eva.assistant.core.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eva.assistant.core.model.VoiceUiState
import com.eva.assistant.core.ui.theme.EvaColors
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun EvaGlowingOrb(
    modifier: Modifier = Modifier,
    size: Dp = 180.dp,
    voiceState: VoiceUiState = VoiceUiState.IDLE,
    amplitude: Float = 0f
) {
    val infiniteTransition = rememberInfiniteTransition(label = "eva_orb")
    val pulseDuration = when (voiceState) {
        VoiceUiState.LISTENING -> 1100
        VoiceUiState.SPEAKING -> 850
        VoiceUiState.THINKING -> 700
        VoiceUiState.PAUSED -> 2800
        VoiceUiState.IDLE -> 2200
    }

    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(pulseDuration, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    val ringRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (voiceState == VoiceUiState.THINKING) 3200 else 8000,
                easing = LinearEasing
            )
        ),
        label = "ring_rotation"
    )

    val ampBoost = (amplitude.coerceIn(0f, 1f) * 0.14f)
    val scale = pulse + ampBoost

    Box(modifier = modifier.size(size)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val baseRadius = (this.size.minDimension / 2f) * 0.62f * scale

            // Outer ambient halo
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        EvaColors.PinkGlow.copy(alpha = 0.36f),
                        EvaColors.CyanGlow.copy(alpha = 0.22f),
                        EvaColors.PurplePrimary.copy(alpha = 0.08f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = baseRadius * 1.68f
                ),
                radius = baseRadius * 1.68f,
                center = center
            )

            // Core cosmic sphere
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFFF88E8),
                        EvaColors.PinkGlow.copy(alpha = 0.85f),
                        EvaColors.PurplePrimary.copy(alpha = 0.9f),
                        Color(0xFF13227A)
                    ),
                    center = Offset(center.x - baseRadius * 0.22f, center.y - baseRadius * 0.22f),
                    radius = baseRadius * 1.15f
                ),
                radius = baseRadius,
                center = center
            )

            // Cyan inner rim highlight
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.Transparent,
                        EvaColors.CyanGlow.copy(alpha = 0.45f)
                    ),
                    center = Offset(center.x + baseRadius * 0.2f, center.y + baseRadius * 0.2f),
                    radius = baseRadius
                ),
                radius = baseRadius,
                center = center,
                blendMode = BlendMode.Plus
            )

            // Orbital Ring 1 (Cyan)
            rotate(degrees = ringRotation, pivot = center) {
                drawOval(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            EvaColors.CyanGlow.copy(alpha = 0.9f),
                            EvaColors.PurplePrimary.copy(alpha = 0.2f),
                            EvaColors.PinkGlow.copy(alpha = 0.7f),
                            EvaColors.CyanGlow.copy(alpha = 0.9f)
                        ),
                        center = center
                    ),
                    topLeft = Offset(center.x - baseRadius * 1.24f, center.y - baseRadius * 0.92f),
                    size = androidx.compose.ui.geometry.Size(baseRadius * 2.48f, baseRadius * 1.84f),
                    style = Stroke(width = 2.6.dp.toPx())
                )
            }

            // Orbital Ring 2 (Pink/Purple counter-tilt)
            rotate(degrees = -ringRotation * 0.7f + 42f, pivot = center) {
                drawOval(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            EvaColors.PinkGlow.copy(alpha = 0.75f),
                            Color.Transparent,
                            EvaColors.CyanSoft.copy(alpha = 0.5f),
                            EvaColors.PinkGlow.copy(alpha = 0.75f)
                        ),
                        center = center
                    ),
                    topLeft = Offset(center.x - baseRadius * 1.18f, center.y - baseRadius * 1.04f),
                    size = androidx.compose.ui.geometry.Size(baseRadius * 2.36f, baseRadius * 2.08f),
                    style = Stroke(width = 1.8.dp.toPx())
                )
            }
        }
    }
}

@Composable
fun EvaAuroraWave(
    modifier: Modifier = Modifier,
    alpha: Float = 0.55f
) {
    val infiniteTransition = rememberInfiniteTransition(label = "aurora_wave")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = LinearEasing)
        ),
        label = "wave_phase"
    )

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val midY = h * 0.5f

        for (layer in 0..3) {
            val path = Path()
            val layerOffset = layer * 0.85f
            val amp = h * (0.22f + layer * 0.05f)
            val freq = 2.0f + layer * 0.35f

            path.moveTo(0f, midY)
            var x = 0f
            val step = (w / 48f).coerceAtLeast(8f)
            while (x <= w + step) {
                val normX = x / w
                val y = midY + sin(normX * freq * PI.toFloat() + phase + layerOffset) *
                    amp * sin(normX * PI.toFloat())
                path.lineTo(x, y)
                x += step
            }

            val color = when (layer) {
                0 -> EvaColors.PurplePrimary.copy(alpha = alpha * 0.85f)
                1 -> EvaColors.PinkGlow.copy(alpha = alpha * 0.65f)
                2 -> EvaColors.CyanGlow.copy(alpha = alpha * 0.5f)
                else -> EvaColors.PurpleSoft.copy(alpha = alpha * 0.4f)
            }

            drawPath(
                path = path,
                color = color,
                style = Stroke(width = (3.5f - layer * 0.5f).dp.toPx())
            )
        }
    }
}
