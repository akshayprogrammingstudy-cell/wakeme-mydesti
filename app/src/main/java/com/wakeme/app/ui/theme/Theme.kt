package com.wakeme.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val WakeMeDarkColorScheme = darkColorScheme(
    primary = SkyPulse,
    onPrimary = DeepNight,
    primaryContainer = SkyPulseContainer,
    onPrimaryContainer = TextPrimary,
    secondary = AmberGlow,
    onSecondary = DeepNight,
    secondaryContainer = AmberContainer,
    onSecondaryContainer = TextPrimary,
    tertiary = EmeraldOnline,
    error = CoralAlert,
    background = DeepNight,
    onBackground = TextPrimary,
    surface = MidnightSurface,
    onSurface = TextPrimary,
    surfaceVariant = ElevatedSlate,
    onSurfaceVariant = TextSecondary,
    outline = OutlineSubtle
)

private val WakeMeLightColorScheme = lightColorScheme(
    primary = androidx.compose.ui.graphics.Color(0xFF075985),
    onPrimary = androidx.compose.ui.graphics.Color.White,
    primaryContainer = androidx.compose.ui.graphics.Color(0xFFD8F0FA),
    onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFF123B52),
    secondary = androidx.compose.ui.graphics.Color(0xFF9A5700),
    onSecondary = androidx.compose.ui.graphics.Color.White,
    secondaryContainer = androidx.compose.ui.graphics.Color(0xFFFFE7BE),
    onSecondaryContainer = androidx.compose.ui.graphics.Color(0xFF4A2A00),
    tertiary = androidx.compose.ui.graphics.Color(0xFF117A52),
    error = androidx.compose.ui.graphics.Color(0xFFB4233B),
    background = androidx.compose.ui.graphics.Color(0xFFF5F8FC),
    onBackground = androidx.compose.ui.graphics.Color(0xFF142033),
    surface = androidx.compose.ui.graphics.Color.White,
    onSurface = androidx.compose.ui.graphics.Color(0xFF182536),
    surfaceVariant = androidx.compose.ui.graphics.Color(0xFFE9EFF5),
    onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFF526174),
    outline = androidx.compose.ui.graphics.Color(0xFF9AA8B9)
)

@Composable
fun WakeMeTheme(isLight: Boolean = false, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isLight) WakeMeLightColorScheme else WakeMeDarkColorScheme,
        typography = WakeMeTypography,
        content = content
    )
}
