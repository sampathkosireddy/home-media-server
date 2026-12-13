package io.github.sampathkosireddy.homemediaserver.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// A Material 3 scheme built from the icon: its teal for what you can tap, its mint for soft
// fills, and its navy for the dark theme's surfaces.
val BrandTeal = Color(0xFF08BFB3)
val BrandNavy = Color(0xFF071B35)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF006A63),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB7FCE2),
    onPrimaryContainer = Color(0xFF00201D),
    secondary = Color(0xFF4A6360),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCCE8E4),
    onSecondaryContainer = Color(0xFF051F1D),
    tertiary = Color(0xFF456179),
    error = Color(0xFFBA1A1A),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF7FAF9),
    onBackground = Color(0xFF171D1C),
    surface = Color(0xFFF7FAF9),
    onSurface = Color(0xFF171D1C),
    surfaceVariant = Color(0xFFDAE5E2),
    onSurfaceVariant = Color(0xFF3F4947),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F5F3),
    surfaceContainer = Color(0xFFEAEFED),
    surfaceContainerHigh = Color(0xFFE4EAE8),
    surfaceContainerHighest = Color(0xFFDEE4E2),
    outline = Color(0xFF6F7977),
    outlineVariant = Color(0xFFBEC9C6),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF4FD8CB),
    onPrimary = Color(0xFF003733),
    primaryContainer = Color(0xFF00504A),
    onPrimaryContainer = Color(0xFFB7FCE2),
    secondary = Color(0xFFB1CCC8),
    onSecondary = Color(0xFF1C3532),
    secondaryContainer = Color(0xFF324B48),
    onSecondaryContainer = Color(0xFFCCE8E4),
    tertiary = Color(0xFFADCAE5),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0D1520),
    onBackground = Color(0xFFE0E5EC),
    surface = Color(0xFF0D1520),
    onSurface = Color(0xFFE0E5EC),
    surfaceVariant = Color(0xFF3E4854),
    onSurfaceVariant = Color(0xFFBFC8D2),
    surfaceContainerLowest = Color(0xFF080F18),
    surfaceContainerLow = Color(0xFF121B27),
    surfaceContainer = Color(0xFF16202C),
    surfaceContainerHigh = Color(0xFF202B38),
    surfaceContainerHighest = Color(0xFF2B3643),
    outline = Color(0xFF8892A0),
    outlineVariant = Color(0xFF3E4854),
)

/** Colours Material 3 has no role for: "sharing" green and warning amber. */
@Immutable
data class StatusColors(
    val good: Color,
    val goodContainer: Color,
    val onGoodContainer: Color,
    val warn: Color,
    val warnContainer: Color,
    val onWarnContainer: Color,
)

private val LightStatus = StatusColors(
    good = Color(0xFF16A34A), goodContainer = Color(0xFFD7F5DF), onGoodContainer = Color(0xFF0A4D24),
    warn = Color(0xFFB45309), warnContainer = Color(0xFFFFEBCC), onWarnContainer = Color(0xFF5A3300),
)

private val DarkStatus = StatusColors(
    good = Color(0xFF4ADE80), goodContainer = Color(0xFF173B25), onGoodContainer = Color(0xFFB4F2C8),
    warn = Color(0xFFFBBF24), warnContainer = Color(0xFF3F2E0A), onWarnContainer = Color(0xFFFFDFA3),
)

val LocalStatusColors = staticCompositionLocalOf { LightStatus }

@Composable
fun AppTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalStatusColors provides if (darkTheme) DarkStatus else LightStatus) {
        MaterialTheme(colorScheme = if (darkTheme) DarkScheme else LightScheme, content = content)
    }
}
