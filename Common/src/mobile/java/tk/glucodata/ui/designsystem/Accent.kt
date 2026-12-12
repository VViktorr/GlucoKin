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
    PINK(Color(0xFF993564), Color(0xFFFFAFD2));

    fun color(isDark: Boolean) = if (isDark) dark else light
}

internal fun Skin.appPalette(dark: Boolean, base: ColorScheme, accent: Accent, amoled: Boolean): ColorScheme {
    val styled = palette(base, dark)
    val scheme = if (dark && amoled) styled.copy(
        background = Color.Black, surface = Color.Black, surfaceContainerLowest = Color.Black,
        surfaceContainerLow = Color(0xff080808), surfaceContainer = Color(0xff101010),
        surfaceContainerHigh = Color(0xff161616), surfaceContainerHighest = Color(0xff202020)
    ) else styled
    if (accent == Accent.DEFAULT || this == Skin.CONTRAST) return scheme
    val primary = accent.color(dark)
    val onPrimary = if (dark) Color.Black else Color.White
    val container = lerp(onPrimary, primary, if (dark) .27f else .16f)
    val ink = if (dark) Color.White else Color.Black
    return scheme.copy(
        primary = primary, onPrimary = onPrimary, inversePrimary = accent.color(!dark),
        primaryContainer = container, onPrimaryContainer = ink,
        secondaryContainer = container, onSecondaryContainer = ink,
        surfaceTint = primary
    )
}
