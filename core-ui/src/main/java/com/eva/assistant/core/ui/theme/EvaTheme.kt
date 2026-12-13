package com.eva.assistant.core.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object EvaColors {
    val DeepRoyalTop = Color(0xFF05072E)
    val DeepRoyalMid = Color(0xFF0B1158)
    val DeepRoyalBottom = Color(0xFF04051D)

    val PurplePrimary = Color(0xFF7B4DFF)
    val PurpleSoft = Color(0xFFA27BFF)
    val PinkGlow = Color(0xFFE040FB)
    val MagentaOrb = Color(0xFFC84BFF)
    val CyanGlow = Color(0xFF26E6FF)
    val CyanSoft = Color(0xFF5CE1E6)

    val GlassSurface = Color(0x66171C5E)
    val GlassSurfaceElevated = Color(0x88202672)
    val GlassBorder = Color(0x38FFFFFF)
    val GlassBorderBright = Color(0x669C8CFF)

    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFB7BEE8)
    val TextMuted = Color(0xFF7D86B8)

    val OnlineGreen = Color(0xFF3EF2A4)
    val OfflineAmber = Color(0xFFFFB74D)
    val ErrorRed = Color(0xFFFF5C7A)

    val BackgroundBrush = Brush.verticalGradient(
        colors = listOf(DeepRoyalTop, DeepRoyalMid, DeepRoyalBottom)
    )

    val ButtonGradient = Brush.horizontalGradient(
        colors = listOf(PurplePrimary, Color(0xFF5674FF), CyanGlow)
    )

    val WordmarkGradient = Brush.horizontalGradient(
        colors = listOf(Color(0xFF7E5CFF), Color(0xFFC68BFF), Color(0xFFE4B8FF))
    )
}

private val EvaDarkColorScheme = darkColorScheme(
    primary = EvaColors.PurplePrimary,
    secondary = EvaColors.CyanGlow,
    tertiary = EvaColors.PinkGlow,
    background = EvaColors.DeepRoyalBottom,
    surface = EvaColors.GlassSurface,
    onPrimary = Color.White,
    onSecondary = Color(0xFF041028),
    onBackground = EvaColors.TextPrimary,
    onSurface = EvaColors.TextPrimary
)

private val EvaTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 36.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 2.sp,
        color = EvaColors.TextPrimary
    ),
    headlineMedium = TextStyle(
        fontSize = 26.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 32.sp,
        color = EvaColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        color = EvaColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 20.sp,
        color = EvaColors.TextPrimary
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 16.sp,
        color = EvaColors.TextSecondary
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = EvaColors.TextSecondary
    )
)

@Composable
fun EvaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = EvaDarkColorScheme,
        typography = EvaTypography,
        content = content
    )
}
