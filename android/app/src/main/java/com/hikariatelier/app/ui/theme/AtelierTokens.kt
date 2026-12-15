package com.hikariatelier.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

@Immutable
data class AtelierExtendedColors(
    val atmosphereTopGlow: Color,
    val atmosphereBottomTint: Color,
    val surfaceElevated: Color,
    val hairline: Color,
    val statusRunning: Color,
    val statusPaused: Color,
    val statusError: Color,
    val statusPending: Color
)

val LocalAtelierColors = staticCompositionLocalOf {
    AtelierExtendedColors(
        atmosphereTopGlow = Color.Transparent,
        atmosphereBottomTint = Color.Transparent,
        surfaceElevated = Color.Unspecified,
        hairline = Color.Unspecified,
        statusRunning = Color(0xFF14687A),
        statusPaused = Color(0xFF747880),
        statusError = Color(0xFFBA1A1A),
        statusPending = Color(0xFF8A5A12)
    )
}

object AtelierTheme {
    val colors: AtelierExtendedColors
        @Composable get() = LocalAtelierColors.current
}

internal fun atelierColorsFor(
    themeMode: AppThemeMode,
    darkTheme: Boolean,
    primary: Color,
    surfaceContainer: Color,
    outlineVariant: Color,
    error: Color,
    tertiary: Color,
    outline: Color
): AtelierExtendedColors {
    val topGlowAlpha = when (themeMode) {
        AppThemeMode.AURORA -> 0.11f
        AppThemeMode.SUMI, AppThemeMode.DARK -> 0.06f
        AppThemeMode.KINARI, AppThemeMode.LIGHT -> 0.055f
        AppThemeMode.SYSTEM, AppThemeMode.CUSTOM -> if (darkTheme) 0.06f else 0.05f
    }
    val bottomTintColor = when (themeMode) {
        AppThemeMode.AURORA -> Color(0xFF1E1B4B).copy(alpha = 0.18f)
        AppThemeMode.SUMI -> Color(0xFF1F1B1A).copy(alpha = 0.22f)
        AppThemeMode.KINARI -> Color(0xFFDAD2C2).copy(alpha = 0.25f)
        AppThemeMode.DARK -> Color(0xFF0E131F).copy(alpha = 0.24f)
        AppThemeMode.LIGHT -> Color(0xFFE3E8EE).copy(alpha = 0.30f)
        AppThemeMode.SYSTEM, AppThemeMode.CUSTOM -> primary.copy(alpha = if (darkTheme) 0.04f else 0.03f)
    }
    val topGlowColor = when (themeMode) {
        AppThemeMode.KINARI -> Color(0xFFFFFDF7).copy(alpha = 0.50f)
        else -> primary.copy(alpha = topGlowAlpha)
    }
    return AtelierExtendedColors(
        atmosphereTopGlow = topGlowColor,
        atmosphereBottomTint = bottomTintColor,
        surfaceElevated = surfaceContainer,
        hairline = outlineVariant.copy(alpha = if (darkTheme) 0.7f else 0.75f),
        statusRunning = primary,
        statusPaused = outline,
        statusError = error,
        statusPending = tertiary
    )
}

/**
 * Subtle studio lighting over the solid theme background: a soft top-left glow
 * and gentle bottom depth tint so surfaces feel lit without distracting from code or canvas.
 */
fun Modifier.atelierAtmosphere(
    baseColor: Color,
    atelierColors: AtelierExtendedColors
): Modifier = drawBehind {
    drawRect(baseColor)
    val glowRadius = maxOf(size.width, size.height) * 0.75f
    if (glowRadius > 0f) {
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(atelierColors.atmosphereTopGlow, Color.Transparent),
                center = Offset(size.width * 0.18f, size.height * 0.06f),
                radius = glowRadius
            )
        )
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, atelierColors.atmosphereBottomTint),
                startY = size.height * 0.45f,
                endY = size.height
            )
        )
    }
}
