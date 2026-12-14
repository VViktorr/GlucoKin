package tk.glucodata.ui.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

internal enum class Accent(val light: Color, val dark: Color) {
    DEFAULT(Color.Unspecified, Color.Unspecified),
    CORAL(Color(0xFFA5372C), Color(0xFFFFB4A7)),
    ORANGE(Color(0xFF924900), Color(0xFFFFB77C)),
    AMBER(Color(0xFF795900), Color(0xFFFFD166)),
    GREEN(Color(0xFF216A42), Color(0xFF8CDBA9)),
    TEAL(Color(0xFF006B63), Color(0xFF73D9CB)),
    BLUE(Color(0xFF205DA8), Color(0xFFA8CAFF)),
    VIOLET(Color(0xFF6741A7), Color(0xFFD4BBFF)),
    PINK(Color(0xFF993564), Color(0xFFFFAFD2)),
    OCEAN(Color(0xFF006380), Color(0xFF77D5F4)),
    CUSTOM(Color.Unspecified, Color.Unspecified);

    fun color(isDark: Boolean, seed: Int, surface: Color): Color {
        if (this != CUSTOM) return if (isDark) dark else light
        val source = Color(seed).copy(alpha = 1f)
        val ink = if (isDark) Color.Black else Color.White
        val end = if (isDark) Color.White else Color.Black
        fun readable(c: Color) = contrastRatio(c, ink) >= 4.5f && contrastRatio(c, surface) >= 4.5f
        if (readable(source)) return source
        var low = 0f
        var high = 1f
        repeat(10) {
            val mid = (low + high) / 2f
            if (readable(lerp(source, end, mid))) high = mid else low = mid
        }
        return lerp(source, end, high)
    }
}

@androidx.compose.runtime.Composable
internal fun Skin.appPalette(dark: Boolean, base: ColorScheme, accent: Accent, options: Controls): ColorScheme {
    return androidx.compose.runtime.remember(this, dark, base, accent, options.amoled, options.customAccent) {
        resolvePalette(dark, base, accent, options)
    }
}

private fun Skin.resolvePalette(dark: Boolean, base: ColorScheme, accent: Accent, options: Controls): ColorScheme {
    val coastal = this == Skin.CLASSIC && (accent == Accent.OCEAN || accent == Accent.CORAL)
    val styled = if (coastal) coastalPalette(base, dark, accent == Accent.OCEAN) else palette(base, dark)
    val scheme = if (dark && options.amoled) styled.copy(
        background = Color.Black, surface = Color.Black, surfaceContainerLowest = Color.Black,
        surfaceContainerLow = Color(0xff080808), surfaceContainer = Color(0xff101010),
        surfaceContainerHigh = Color(0xff161616), surfaceContainerHighest = Color(0xff202020)
    ) else styled
    if (this == Skin.CONTRAST) return scheme
    if (coastal || accent == Accent.DEFAULT) return scheme.copy(surfaceTint = scheme.primary)
    val primary = accent.color(dark, options.customAccent, scheme.surface)
    val onPrimary = if (dark) Color.Black else Color.White
    val container = lerp(onPrimary, primary, if (dark) .27f else .16f)
    val ink = if (dark) Color.White else Color.Black
    // Remove the wallpaper hue from neutral surfaces without flattening their elevation.
    // Preserve glass opacity and leave true black untouched in AMOLED mode.
    fun toned(c: Color): Color {
        if (options.amoled && dark) return c
        val level = c.red * .2126f + c.green * .7152f + c.blue * .0722f
        val neutral = Color(level, level, level)
        val amount = minOf(.065f, level * .32f, (1f - level) * .32f)
        return lerp(neutral, primary, amount).copy(alpha = c.alpha)
    }
    return scheme.copy(
        background = toned(scheme.background), surface = toned(scheme.surface),
        surfaceDim = toned(scheme.surfaceDim), surfaceBright = toned(scheme.surfaceBright),
        surfaceContainerLowest = toned(scheme.surfaceContainerLowest),
        surfaceContainerLow = toned(scheme.surfaceContainerLow),
        surfaceContainer = toned(scheme.surfaceContainer),
        surfaceContainerHigh = toned(scheme.surfaceContainerHigh),
        surfaceContainerHighest = toned(scheme.surfaceContainerHighest),
        surfaceVariant = toned(scheme.surfaceVariant),
        outline = toned(scheme.outline), outlineVariant = toned(scheme.outlineVariant),
        primary = primary, onPrimary = onPrimary, inversePrimary = accent.color(!dark, options.customAccent, scheme.inverseSurface),
        primaryContainer = container, onPrimaryContainer = ink,
        secondaryContainer = container, onSecondaryContainer = ink,
        surfaceTint = primary
    )
}

// Only the app palette uses these surfaces. Alarm colours come from severityColorScheme.
private fun coastalPalette(base: ColorScheme, dark: Boolean, ocean: Boolean): ColorScheme {
    fun pair(light: Long, night: Long) = Color(if (dark) night else light)
    val ground = if (ocean) pair(0xFFF4FBFE, 0xFF071820) else pair(0xFFFFF8F6, 0xFF211514)
    val card = if (ocean) pair(0xFFE1F4FA, 0xFF102631) else pair(0xFFFFEFEB, 0xFF332221)
    val ink = if (ocean) pair(0xFF102F3A, 0xFFE0F4FA) else pair(0xFF41231F, 0xFFFFEBE5)
    val primary = if (ocean) pair(0xFF006380, 0xFF77D5F4) else pair(0xFFA5372C, 0xFFFFB4A7)
    val container = if (ocean) pair(0xFFB8EBFC, 0xFF09495E) else pair(0xFFFFDAD2, 0xFF672F28)
    val secondary = if (ocean) pair(0xFF255B58, 0xFF96D7CC) else pair(0xFF774C38, 0xFFF4BEA2)
    val secondaryFill = lerp(card, secondary, if (dark) .19f else .12f)
    val onAccent = if (dark) Color.Black else Color.White
    return base.copy(
        background = ground, onBackground = ink, surface = ground, onSurface = ink,
        surfaceContainerLowest = if (dark) lerp(ground, Color.Black, .25f) else Color.White,
        surfaceContainerLow = lerp(ground, card, .5f), surfaceContainer = card,
        surfaceContainerHigh = lerp(card, primary, .055f), surfaceContainerHighest = lerp(card, primary, .105f),
        surfaceVariant = secondaryFill, onSurfaceVariant = lerp(ink, card, .18f),
        outline = lerp(ink, card, .37f), outlineVariant = lerp(ink, card, .74f),
        primary = primary, onPrimary = onAccent, surfaceTint = primary,
        primaryContainer = container, onPrimaryContainer = ink,
        secondary = secondary, onSecondary = onAccent,
        secondaryContainer = secondaryFill, onSecondaryContainer = ink
    )
}
