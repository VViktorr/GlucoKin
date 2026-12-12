package tk.glucodata.ui.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

internal fun contrastRatio(a: Color, b: Color): Float {
    val first = a.luminance()
    val second = b.luminance()
    return (maxOf(first, second) + .05f) / (minOf(first, second) + .05f)
}

/** Only adjust the spent portion. The remaining fill can convey a sensor warning. */
internal fun ColorScheme.sensorElapsedColor(
    fill: Color,
    text: Color,
    skin: Skin,
    preferred: Color = surfaceVariant
): Color {
    val remaining = fill.compositeOver(background)
    val original = preferred.compositeOver(remaining)
    val target = if (skin == Skin.CONTRAST) 2f else 1.35f
    if (contrastRatio(remaining, original) >= target && contrastRatio(text, original) >= 4.5f) {
        return preferred
    }
    // Move the neutral surface toward the ink only while the label remains legible.
    var best = original
    var bestRatio = if (contrastRatio(text, original) >= 4.5f) contrastRatio(remaining, original) else 0f
    for (step in 0..20) {
        val candidate = lerp(background, text, step / 20f)
        if (contrastRatio(text, candidate) < 4.5f) break
        val ratio = contrastRatio(remaining, candidate)
        if (ratio > bestRatio) {
            best = candidate
            bestRatio = ratio
            if (ratio >= target) break
        }
    }
    return best
}
