package tk.glucodata.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import tk.glucodata.ui.designsystem.LocalSkin
import tk.glucodata.ui.designsystem.Skin
import tk.glucodata.ui.designsystem.contrastRatio

internal data class SensorBarColors(
    val remaining: Color,
    val elapsed: Color,
    val content: Color,
)

// Change the tone of the selected accent, keeping the result opaque even in Glass.
// Search in the rendered colour space because alpha is not linear in luminance.
private fun Color.atLuminance(target: Float): Color {
    val source = copy(alpha = 1f)
    val lighten = source.luminance() < target
    val endpoint = if (lighten) Color.White else Color.Black
    var low = 0f
    var high = 1f
    repeat(10) {
        val mid = (low + high) / 2f
        val tone = endpoint.copy(alpha = mid).compositeOver(source)
        if ((tone.luminance() < target) == lighten) low = mid else high = mid
    }
    return endpoint.copy(alpha = high).compositeOver(source)
}

@Composable
internal fun sensorBarColors(warmingUp: Boolean = false, expiring: Boolean = false): SensorBarColors {
    val scheme = MaterialTheme.colorScheme
    val dark = isAppInDarkTheme()
    val contrast = LocalSkin.current == Skin.CONTRAST
    val accent = when {
        warmingUp -> scheme.error
        expiring -> scheme.tertiary
        else -> scheme.primary
    }
    val surface = scheme.surface
    return remember(accent, surface, dark, contrast) {
        val paper = if (dark) Color.Black else Color.White
        val ink = if (dark) Color.White else Color.Black
        // Text can straddle the moving edge. Keep one ink above 4.5:1 on both
        // sides (7:1 in High Contrast), with about 3:1 between the two areas.
        val target = when {
            contrast && dark -> 0.096f
            contrast -> 0.307f
            dark -> 0.14f
            else -> 0.225f
        }
        val remaining = accent.atLuminance(target)
        val track = surface.compositeOver(paper)
        val elapsed = if (contrast || contrastRatio(track, remaining) < 3f ||
            contrastRatio(track, ink) < 4.5f
        ) paper else track
        SensorBarColors(remaining, elapsed, ink)
    }
}
