package tk.glucodata.ui

import androidx.compose.ui.graphics.Color
import tk.glucodata.GlucoseRangeColors

internal data class ChartRangeThresholds(
    val veryLow: Float,
    val low: Float,
    val high: Float,
    val veryHigh: Float
)

internal data class ChartRangePalette(
    val veryLow: Color,
    val low: Color,
    val inRange: Color,
    val high: Color,
    val veryHigh: Color
)

internal fun chartRangeThresholds(
    isMmol: Boolean,
    targetLow: Float,
    targetHigh: Float,
    veryLowThreshold: Float,
    veryHighThreshold: Float
): ChartRangeThresholds {
    val low = targetLow.takeIf { it.isFinite() && it > 0f } ?: GlucoseRangeColors.defaultLow(isMmol)
    val highCandidate = targetHigh.takeIf { it.isFinite() && it > low } ?: GlucoseRangeColors.defaultHigh(isMmol)
    val high = highCandidate.coerceAtLeast(low + 0.1f)
    val veryLow = (veryLowThreshold.takeIf { it.isFinite() && it > 0f } ?: GlucoseRangeColors.defaultVeryLow(isMmol))
        .coerceAtMost(low - 0.1f)
    val veryHigh = (veryHighThreshold.takeIf { it.isFinite() && it > 0f } ?: GlucoseRangeColors.defaultVeryHigh(isMmol))
        .coerceAtLeast(high + 0.1f)
    return ChartRangeThresholds(
        veryLow = veryLow,
        low = low,
        high = high,
        veryHigh = veryHigh
    )
}

// The five band colors a glucose trace is stroked with. The dashboard resolves
// this once and hands it to the preview navigator, so the strip cannot drift
// from the trace above it.
//
// [lowTintBase] / [highTintBase] are the out-of-range tones used when the
// app-range-color setting is off. They are parameters rather than
// GlucoseRangeColors lookups because the caller owns them: today the dashboard
// happens to define them as exactly that, but retuning them there must move
// both surfaces, not silently split them.
internal fun chartRangePalette(
    isDark: Boolean,
    appChartRangeColors: Boolean,
    primaryColor: Color,
    lowTintBase: Color,
    highTintBase: Color
): ChartRangePalette = ChartRangePalette(
    veryLow = Color(GlucoseRangeColors.veryLow(isDark)),
    low = if (appChartRangeColors) Color(GlucoseRangeColors.low(isDark)) else lowTintBase,
    inRange = if (appChartRangeColors) Color(GlucoseRangeColors.inRange(isDark)) else primaryColor,
    high = if (appChartRangeColors) Color(GlucoseRangeColors.high(isDark)) else highTintBase,
    veryHigh = Color(GlucoseRangeColors.veryHigh(isDark))
)

// The main trace's five band colours once its sensor's colour is applied.
// A picked colour is applied the way a peer trace is: the identity colour toned
// toward the neutral token, re-tinted at each band so a low still reads as a
// low, blended less than a peer because this is the main trace. Without one, the
// band palette is nudged toward the hash-assigned identity colour by
// [identityTintFraction] (zero for a lone sensor).
internal fun primaryTracePalette(
    bandPalette: ChartRangePalette,
    isDark: Boolean,
    pickedColor: Color?,
    identityColor: Color,
    identityTintFraction: Float,
    neutralBase: Color,
    lowTintBase: Color,
    highTintBase: Color
): ChartRangePalette {
    if (pickedColor != null) {
        val base = androidx.compose.ui.graphics.lerp(
            pickedColor,
            neutralBase,
            tk.glucodata.SensorVisuals.PRIMARY_TEXT_BLEND,
        )
        return ChartRangePalette(
            veryLow = androidx.compose.ui.graphics.lerp(base, Color(GlucoseRangeColors.veryLow(isDark)), 0.58f),
            low = androidx.compose.ui.graphics.lerp(base, lowTintBase, 0.48f),
            inRange = base,
            high = androidx.compose.ui.graphics.lerp(base, highTintBase, 0.48f),
            veryHigh = androidx.compose.ui.graphics.lerp(base, Color(GlucoseRangeColors.veryHigh(isDark)), 0.58f),
        )
    }
    if (identityTintFraction <= 0f) return bandPalette
    fun tinted(color: Color): Color = androidx.compose.ui.graphics.lerp(color, identityColor, identityTintFraction)
    return ChartRangePalette(
        veryLow = tinted(bandPalette.veryLow),
        low = tinted(bandPalette.low),
        inRange = tinted(bandPalette.inRange),
        high = tinted(bandPalette.high),
        veryHigh = tinted(bandPalette.veryHigh),
    )
}
