package com.hos.app.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.hos.app.core.datastore.DEFAULT_AUTO_DARK_START
import com.hos.app.core.datastore.DEFAULT_AUTO_LIGHT_START
import com.hos.app.core.datastore.ThemeMode
import com.hos.app.ui.Motion
import com.hos.app.ui.motionSpec
import java.util.Calendar
import kotlinx.coroutines.delay

/** True when now (minute-of-day) falls in the light window [lightStart, darkStart),
 *  wrapping past midnight when darkStart <= lightStart. */
private fun isDaylightNow(lightStart: Int, darkStart: Int): Boolean {
    val now = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
    return if (lightStart <= darkStart) now in lightStart until darkStart
    else now >= lightStart || now < darkStart
}

val LocalHosColors = compositionLocalOf { LightHosColors }

object HosTheme {
    val colors: HosColorTokens
        @Composable get() = LocalHosColors.current
}

/** Resolves the user's [ThemeMode] against the system dark/light signal, or
 *  (for [ThemeMode.AUTO_TIME]) the wall clock. The clock read is re-checked
 *  once a minute so a session left open across the light/dark boundary flips
 *  without needing a restart. */
@Composable
fun ThemeMode.resolveIsDark(
    autoLightStart: Int = DEFAULT_AUTO_LIGHT_START,
    autoDarkStart: Int = DEFAULT_AUTO_DARK_START,
): Boolean = when (this) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
    ThemeMode.AUTO_TIME -> {
        val isDaylight by produceState(
            initialValue = isDaylightNow(autoLightStart, autoDarkStart),
            autoLightStart,
            autoDarkStart,
        ) {
            while (true) {
                value = isDaylightNow(autoLightStart, autoDarkStart)
                delay(60_000L)
            }
        }
        !isDaylight
    }
}

@Composable
fun HosTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
    strongBorders: Boolean = true,
    highContrast: Boolean = false,
    autoLightStart: Int = DEFAULT_AUTO_LIGHT_START,
    autoDarkStart: Int = DEFAULT_AUTO_DARK_START,
    reducedMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    val darkTheme = themeMode.resolveIsDark(autoLightStart, autoDarkStart)
    val useDynamic = dynamicColor && supportsDynamicColor() && !highContrast
    val context = LocalContext.current
    val rawTokens = when {
        highContrast -> if (darkTheme) HighContrastDarkHosColors else HighContrastLightHosColors
        useDynamic -> dynamicHosColors(context, darkTheme, strongBorders)
        darkTheme -> DarkHosColors.let { if (strongBorders) it.withStrongBorders() else it }
        else -> LightHosColors.let { if (strongBorders) it.withStrongBorders() else it }
    }
    // Crossfades every token when the palette switches (manual toggle, the
    // AUTO_TIME boundary, system dark-mode, dynamic-color on/off) instead of
    // every themed color snapping to its new value on the next frame.
    val spec = motionSpec<Color>(reducedMotion, Motion.STANDARD_MS)
    val tokens = HosColorTokens(
        bg = animateColorAsState(rawTokens.bg, spec).value,
        surface = animateColorAsState(rawTokens.surface, spec).value,
        card = animateColorAsState(rawTokens.card, spec).value,
        text = animateColorAsState(rawTokens.text, spec).value,
        dim = animateColorAsState(rawTokens.dim, spec).value,
        faint = animateColorAsState(rawTokens.faint, spec).value,
        line = animateColorAsState(rawTokens.line, spec).value,
        sage = animateColorAsState(rawTokens.sage, spec).value,
        sageSoft = animateColorAsState(rawTokens.sageSoft, spec).value,
        sageMid = animateColorAsState(rawTokens.sageMid, spec).value,
        terra = animateColorAsState(rawTokens.terra, spec).value,
        terraSoft = animateColorAsState(rawTokens.terraSoft, spec).value,
        track = animateColorAsState(rawTokens.track, spec).value,
        onSage = animateColorAsState(rawTokens.onSage, spec).value,
    )
    // Material3's default colorScheme (background ~white, surface ~white) is
    // otherwise left untouched by HosColorTokens — components that read it
    // directly instead of HosTheme.colors (Scaffold's containerColor,
    // NavigationBar's default containerColor, etc.) paint that default
    // regardless of dark/light app theme. Mapping the two closest fields onto
    // it is what keeps Scaffold's own background — the area under the status
    // bar, which app content never draws into — from showing as a stray white
    // strip in dark mode.
    val colorScheme = when {
        useDynamic -> dynamicColorScheme(context, darkTheme)
        darkTheme -> darkColorScheme(background = tokens.bg, surface = tokens.surface)
        else -> lightColorScheme(background = tokens.bg, surface = tokens.surface)
    }
    CompositionLocalProvider(LocalHosColors provides tokens) {
        MaterialTheme(colorScheme = colorScheme, typography = HosTypography, content = content)
    }
}
