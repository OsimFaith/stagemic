package com.bona.stagemic.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object StageColors {
    val Background = Color(0xFF090B10)
    val Surface = Color(0xFF141926)
    val SurfaceElevated = Color(0xFF1D2436)
    val SurfaceBorder = Color(0xFF283148)
    val TextPrimary = Color(0xFFF5F7FB)
    val TextSecondary = Color(0xFF9BA5B8)

    val LiveEmerald = Color(0xFF10B981)
    val LiveEmeraldGlow = Color(0xFF34D399)
    val CautionAmber = Color(0xFFF59E0B)
    val AlertCoral = Color(0xFFF43F5E)

    val PresetNormal = Color(0xFF38BDF8)
    val PresetKaraoke = Color(0xFFA855F7)
    val PresetHall = Color(0xFFEC4899)
}

private val StageColorScheme = darkColorScheme(
    primary = StageColors.LiveEmerald,
    onPrimary = Color(0xFF042217),
    secondary = StageColors.PresetKaraoke,
    onSecondary = Color.White,
    background = StageColors.Background,
    onBackground = StageColors.TextPrimary,
    surface = StageColors.Surface,
    onSurface = StageColors.TextPrimary,
    surfaceVariant = StageColors.SurfaceElevated,
    onSurfaceVariant = StageColors.TextSecondary,
    error = StageColors.AlertCoral
)

private val StageTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 26.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
        color = StageColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        color = StageColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        color = StageColors.TextSecondary
    ),
    labelLarge = TextStyle(
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        color = StageColors.TextPrimary
    )
)

@Composable
fun StageMicTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StageColorScheme,
        typography = StageTypography,
        content = content
    )
}
