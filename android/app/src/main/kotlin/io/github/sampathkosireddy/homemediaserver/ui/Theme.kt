package io.github.sampathkosireddy.homemediaserver.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/*
 * The focus-design look shared by the user's Android apps (curved gradient header, soft cards,
 * raised pill buttons, bottom sheets, everything drawn at about 80%), in HomeStream's colours:
 * the icon's navy and teal where Focus has blue. Components are in Components.kt.
 */

/** One set of colours. Screens read colours through [Ink], never hard-coded hex. */
data class Palette(
    /** Links, the selected tab, switches, small icons. */
    val accent: Color,
    /** The raised pill button and the round add button: the icon's teal, with its navy on top. */
    val button: Color,
    val onButton: Color,
    /** The lighter (light mode) or deeper (dark mode) edge the raised button sits on. */
    val buttonEdge: Color,
    val headerTop: Color,
    val headerBottom: Color,
    /** The screen and sheet background. */
    val page: Color,
    /** Raised things that are white in light mode: the selected segment, tiles. */
    val surface: Color,
    val card: Color,
    val cardBorder: Color,
    /** Grey pills: chips, the segmented control's track, icon circles. */
    val chip: Color,
    val text: Color,
    val muted: Color,
    val faint: Color,
    val good: Color,
    val danger: Color,
    /** Needs a look, but isn't broken ("Only videos you picked"). */
    val warn: Color,
)

val LightPalette = Palette(
    accent = Color(0xFF0A7F78),
    button = Color(0xFF08BFB3), onButton = Color(0xFF071B35), buttonEdge = Color(0xFFA6ECE3),
    headerTop = Color(0xFF0B4F6E), headerBottom = Color(0xFF22BBAE),
    page = Color(0xFFFFFFFF), surface = Color(0xFFFFFFFF), card = Color(0xFFF8F8F9),
    cardBorder = Color(0xFFE5E6E9), chip = Color(0xFFEDEDEF),
    text = Color(0xFF111111), muted = Color(0xFF6B7280), faint = Color(0xFFA5AAB3),
    good = Color(0xFF3FA34D), danger = Color(0xFFD93A3A), warn = Color(0xFFB45309),
)

val DarkPalette = Palette(
    accent = Color(0xFF2CCFC2),
    button = Color(0xFF08BFB3), onButton = Color(0xFF071B35), buttonEdge = Color(0xFF075F5A),
    headerTop = Color(0xFF0A6E78), headerBottom = Color(0xFF153A47),
    page = Color(0xFF0E1015), surface = Color(0xFF242833), card = Color(0xFF181B21),
    cardBorder = Color(0xFF2A2E37), chip = Color(0xFF262A32),
    text = Color(0xFFF1F2F5), muted = Color(0xFFA3A9B4), faint = Color(0xFF6E7480),
    good = Color(0xFF55B862), danger = Color(0xFFEF5A5A), warn = Color(0xFFFBBF24),
)

/** Teal for the icon and words on the white share button, which stays white in dark mode too. */
val OnWhiteTeal = Color(0xFF0A7F78)

val LocalPalette = staticCompositionLocalOf { LightPalette }

/**
 * The current colours, light or dark with the phone. These getters are @Composable, so inside
 * drawBehind / Canvas (not composable) copy them into vals first.
 */
object Ink {
    val accent: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.accent
    val button: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.button
    val onButton: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.onButton
    val buttonEdge: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.buttonEdge
    val headerTop: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.headerTop
    val headerBottom: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.headerBottom
    val page: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.page
    val surface: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.surface
    val card: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.card
    val cardBorder: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.cardBorder
    val chip: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.chip
    val text: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.text
    val muted: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.muted
    val faint: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.faint
    val good: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.good
    val danger: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.danger
    val warn: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.warn
}

/**
 * Everything is drawn smaller than Android's default: layout at 82%, text at 0.82 × 0.94 ≈ 77%.
 * Sizes in the components and screens are written at their full value and this shrinks them;
 * if the whole app feels too big or small, change these two numbers, not individual sizes.
 */
const val LAYOUT_SCALE = 0.82f
const val TEXT_SCALE = 0.94f

/**
 * The app's scaled density. A sheet or dialog is a window of its own, and Compose gives a new
 * window the phone's density, not the one AppTheme set: everything in it would come out about 25%
 * bigger than the page behind it. [AppScale] puts this back inside such a window.
 */
val LocalAppDensity = staticCompositionLocalOf<Density?> { null }

/** Draws [content] at the app's scale. AppSheet uses it; wrap the content of any other window in it too. */
@Composable
fun AppScale(content: @Composable () -> Unit) {
    val app = LocalAppDensity.current
    if (app == null) content() else CompositionLocalProvider(LocalDensity provides app, content = content)
}

@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val p = if (dark) DarkPalette else LightPalette
    val base = LocalDensity.current
    val app = remember(base) { Density(base.density * LAYOUT_SCALE, base.fontScale * TEXT_SCALE) }
    // Material defaults (the text field, the switch's thumb, sheets) pick up these colours.
    val scheme = if (dark) {
        darkColorScheme(
            primary = p.accent, onPrimary = Color(0xFF003733), surface = p.page, background = p.page, onSurface = p.text,
            onSurfaceVariant = p.muted, surfaceContainerLow = p.page, surfaceContainer = p.page,
            surfaceContainerHigh = p.card, outline = p.cardBorder, error = p.danger,
        )
    } else {
        lightColorScheme(
            primary = p.accent, onPrimary = Color.White, surface = p.page, background = p.page, onSurface = p.text,
            onSurfaceVariant = p.muted, surfaceContainerLow = p.page, surfaceContainer = p.page,
            surfaceContainerHigh = p.page, outline = p.cardBorder, error = p.danger,
        )
    }
    CompositionLocalProvider(
        LocalPalette provides p,
        LocalDensity provides app,
        LocalAppDensity provides app,
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
