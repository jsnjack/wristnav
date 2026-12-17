package io.github.jsnjack.wristnav.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * Wristnav's own colours, seeded from the launcher icon's green (#00AA55),
 * light or dark with the system. A fixed scheme instead of the wallpaper's
 * keeps the map, the route and the buttons looking the same on every phone.
 */
private val Light = lightColorScheme(
    primary = Color(0xFF006D3A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF7DFBA5),
    onPrimaryContainer = Color(0xFF00210C),
    secondary = Color(0xFF4F6352),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD2E8D3),
    onSecondaryContainer = Color(0xFF0D1F12),
    tertiary = Color(0xFF3A646F),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFBEEAF6),
    onTertiaryContainer = Color(0xFF001F26),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF8FAF4),
    onBackground = Color(0xFF191C19),
    surface = Color(0xFFF8FAF4),
    onSurface = Color(0xFF191C19),
    surfaceVariant = Color(0xFFDDE5DA),
    onSurfaceVariant = Color(0xFF414941),
    outline = Color(0xFF717970),
    outlineVariant = Color(0xFF717970),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF2F4EE),
    surfaceContainer = Color(0xFFECEEE8),
    surfaceContainerHigh = Color(0xFFE6E9E3),
    surfaceContainerHighest = Color(0xFFE1E3DD),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF5FDE8B),
    onPrimary = Color(0xFF00391B),
    primaryContainer = Color(0xFF00522A),
    onPrimaryContainer = Color(0xFF7DFBA5),
    secondary = Color(0xFFB6CCB8),
    onSecondary = Color(0xFF223526),
    secondaryContainer = Color(0xFF384B3C),
    onSecondaryContainer = Color(0xFFD2E8D3),
    tertiary = Color(0xFFA2CEDA),
    onTertiary = Color(0xFF02363F),
    tertiaryContainer = Color(0xFF214C57),
    onTertiaryContainer = Color(0xFFBEEAF6),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF111411),
    onBackground = Color(0xFFE1E3DD),
    surface = Color(0xFF111411),
    onSurface = Color(0xFFE1E3DD),
    surfaceVariant = Color(0xFF414941),
    onSurfaceVariant = Color(0xFFC1C9BF),
    outline = Color(0xFF8B9389),
    outlineVariant = Color(0xFF8B9389),
    surfaceContainerLowest = Color(0xFF0C0F0C),
    surfaceContainerLow = Color(0xFF191C19),
    surfaceContainer = Color(0xFF1D201D),
    surfaceContainerHigh = Color(0xFF282B27),
    surfaceContainerHighest = Color(0xFF323532),
)

/**
 * Lines that only part one thing from the next. Material draws the edges of
 * chips and buttons in outlineVariant, which therefore has the outline's
 * contrast of at least 3: those edges say where to press.
 */
val ColorScheme.divider: Color
    get() = if (surface.luminance() > 0.5f) Color(0xFFC1C9BF) else Color(0xFF414941)

/** Black or white, whichever has the higher contrast on [background]; operators' own text colours can be too faint. */
fun inkOn(background: Color): Color {
    val light = background.luminance()
    // WCAG's contrast with black against that with white.
    return if ((light + 0.05f) / 0.05f >= 1.05f / (light + 0.05f)) Color.Black else Color.White
}

/** The route on the map: the watch's magenta, so both screens show the same line. */
val RouteColor = Color(0xFFD100D1)

/**
 * A bike route on the map, and the time cycling in History: blue, so a
 * route planned for the wrong mode shows before it goes to the watch.
 */
val CyclingColor = Color(0xFF1A73E8)

/** The route's colour on the map: magenta, or blue for a bike. */
fun routeColor(ride: Boolean): Color = if (ride) CyclingColor else RouteColor

/** The walker's position: the blue dot every map app uses. */
val HereColor = Color(0xFF1A73E8)

/** The way walked, in History: the watch's light blue track. */
val WalkedColor = Color(0xFF0088E0)

/** Where the walker left the route, in History. */
val RerouteColor = Color(0xFFD32F2F)

/** Where the walker stopped, in History: amber, apart from the reroutes' red. */
val StopColor = Color(0xFFF9A825)

@Composable
fun WristnavTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
