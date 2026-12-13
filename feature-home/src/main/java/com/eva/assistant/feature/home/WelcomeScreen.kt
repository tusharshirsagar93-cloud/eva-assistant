package com.eva.assistant.feature.home

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eva.assistant.core.model.EvaConstants
import com.eva.assistant.core.model.VoiceUiState
import com.eva.assistant.core.ui.components.EvaAuroraWave
import com.eva.assistant.core.ui.components.EvaGlowingOrb
import com.eva.assistant.core.ui.theme.EvaColors

@Composable
fun WelcomeScreen(
    onContinueWithGoogle: () -> Unit,
    onContinueAsGuest: () -> Unit,
    authStatusMessage: String? = null
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(EvaColors.BackgroundBrush)
            .systemBarsPadding()
    ) {
        // Flowing aurora wave matching reference Screen 1
        EvaAuroraWave(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
                .align(Alignment.Center)
                .padding(top = 48.dp),
            alpha = 0.72f
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Spacer(modifier = Modifier.height(16.dp))

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                EvaGlowingOrb(
                    size = 190.dp,
                    voiceState = VoiceUiState.IDLE
                )
                Spacer(modifier = Modifier.height(22.dp))
                Text(
                    text = EvaConstants.APP_NAME,
                    style = TextStyle(
                        brush = EvaColors.WordmarkGradient,
                        fontSize = 46.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 6.sp
                    )
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = EvaConstants.TAGLINE,
                    style = MaterialTheme.typography.bodyMedium,
                    color = EvaColors.TextSecondary
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (!authStatusMessage.isNullOrBlank()) {
                    Text(
                        text = authStatusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = EvaColors.OfflineAmber
                    )
                }

                // Continue with Google pill
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onContinueWithGoogle),
                    shape = RoundedCornerShape(50),
                    color = EvaColors.GlassSurfaceElevated,
                    border = BorderStroke(1.dp, EvaColors.GlassBorderBright)
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color.White),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "G",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF4285F4)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Continue with Google",
                            style = MaterialTheme.typography.titleMedium,
                            color = EvaColors.TextPrimary
                        )
                    }
                }

                // Optional Guest Access pill
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onContinueAsGuest),
                    shape = RoundedCornerShape(50),
                    color = EvaColors.GlassSurface,
                    border = BorderStroke(1.dp, EvaColors.GlassBorder)
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PersonOutline,
                            contentDescription = "Guest Access",
                            tint = EvaColors.TextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Continue as Guest",
                            style = MaterialTheme.typography.titleMedium,
                            color = EvaColors.TextPrimary
                        )
                    }
                }
            }
        }
    }
}
