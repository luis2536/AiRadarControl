package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val AegisDarkScheme = darkColorScheme(
    primary = CyanTelemetry,
    onPrimary = Color(0xFF002026),
    primaryContainer = CyanContainer,
    onPrimaryContainer = Color(0xFFB8F5FF),
    secondary = AmberUas,
    onSecondary = Color(0xFF2B1700),
    secondaryContainer = AmberContainer,
    onSecondaryContainer = Color(0xFFFDE68A),
    tertiary = EmeraldNominal,
    onTertiary = Color(0xFF002116),
    tertiaryContainer = EmeraldContainer,
    onTertiaryContainer = Color(0xFFA7F3D0),
    error = CrimsonAlert,
    onError = Color.White,
    errorContainer = CrimsonContainer,
    onErrorContainer = Color(0xFFFECACA),
    background = RadarNightBg,
    onBackground = TextPrimary,
    surface = RadarSurface,
    onSurface = TextPrimary,
    surfaceVariant = RadarSurfaceHigh,
    onSurfaceVariant = TextSecondary,
    outline = RadarOutline,
)

@Composable
fun AegisAtcTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AegisDarkScheme,
        typography = AegisTypography,
        content = content,
    )
}
