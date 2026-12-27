package com.openbadge.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Original OpenBadge color palette. A single teal accent with dark/light
 * variants, defined here so screens never hard-code brand colors.
 */
private val OpenBadgeTeal = Color(0xFF00897B)
private val OpenBadgeTealDark = Color(0xFF4DB6AC)
private val OpenBadgeInk = Color(0xFF0F1416)
private val OpenBadgeSurfaceLight = Color(0xFFFBFDFA)
private val OpenBadgeSurfaceDark = Color(0xFF101413)

private val LightColors = lightColorScheme(
    primary = OpenBadgeTeal,
    onPrimary = Color.White,
    secondary = OpenBadgeTealDark,
    background = OpenBadgeSurfaceLight,
    surface = OpenBadgeSurfaceLight,
    onBackground = OpenBadgeInk,
    onSurface = OpenBadgeInk,
)

private val DarkColors = darkColorScheme(
    primary = OpenBadgeTealDark,
    onPrimary = OpenBadgeInk,
    secondary = OpenBadgeTeal,
    background = OpenBadgeSurfaceDark,
    surface = OpenBadgeSurfaceDark,
)

/**
 * Application root theme. Wraps Material 3 so every screen shares one source
 * of brand styling.
 */
@Composable
fun OpenBadgeTheme(
    darkTheme: Boolean? = null,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme ?: isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}
