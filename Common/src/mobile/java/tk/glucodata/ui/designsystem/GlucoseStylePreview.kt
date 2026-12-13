package tk.glucodata.ui.designsystem

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tk.glucodata.GlucoseRangeColors
import tk.glucodata.GlucoseValueTone
import tk.glucodata.R
import tk.glucodata.TrendProjection
import tk.glucodata.logic.TrendEngine
import tk.glucodata.ui.components.TrendIndicator
import tk.glucodata.ui.GlucosePaletteState
import tk.glucodata.ui.viewmodel.DashboardViewModel
import java.util.Locale

/** Samples depend on display settings only. No live reading or alarm is produced. */
@Composable
internal fun GlucoseStylePreview(skin: Skin, model: DashboardViewModel, options: Controls, sampleMg: Int? = null, sampleRate: Float = 0f) {
    val unit by model.unit.collectAsStateWithLifecycle()
    val low by model.targetLow.collectAsStateWithLifecycle()
    val high by model.targetHigh.collectAsStateWithLifecycle()
    val veryLow by model.veryLowThreshold.collectAsStateWithLifecycle()
    val veryHigh by model.veryHighThreshold.collectAsStateWithLifecycle()
    val colorValue by model.glucoseValueRangeColorsEnabled.collectAsStateWithLifecycle()
    val forecast by model.glucoseArrowForecastColorsEnabled.collectAsStateWithLifecycle()
    val dark = LocalBaseDark.current
    val mmol = tk.glucodata.ui.util.GlucoseFormatter.isMmol(unit)
    val factor = if (mmol) 18.016f else 1f
    val colors = MaterialTheme.colorScheme
    @Suppress("UNUSED_VARIABLE")
    val paletteRevision = GlucosePaletteState.revision
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.design_sample) + " · " + unit,
            style = MaterialTheme.typography.labelMedium, color = colors.onSurface,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp))
        val samples = if (sampleMg != null) listOf(tk.glucodata.ui.util.GlucoseFormatter.displayFromMgDl(sampleMg.toFloat(), mmol) to sampleRate) else listOf((low + veryLow) / 2f to -1.5f, (low + high) / 2f to 0f,
            (high + veryHigh) / 2f to 1.5f)
        for ((value, rate) in samples) {
            val tone = GlucoseValueTone.heroTone(value, dark, mmol, low, high, veryLow, veryHigh)
            val fill = if (tone == null) colors.primaryContainer else
                lerp(colors.primaryContainer, Color(tone.tintArgb), tone.blendFraction)
            val ink = Color(GlucoseValueTone.valueColorArgb(value, dark, mmol, low, high,
                veryLow, veryHigh, colors.onPrimaryContainer.toArgb(), colorValue))
            val arrow = if (!forecast) ink else when (TrendProjection.classify(
                value * factor, rate, TrendProjection.DEFAULT_HORIZON_MINUTES,
                low * factor, high * factor, veryLow * factor, veryHigh * factor
            )) {
                TrendProjection.OUT -> Color(GlucoseRangeColors.valueOut(dark))
                TrendProjection.BORDERLINE -> Color(GlucoseRangeColors.valueBorderline(dark))
                else -> ink
            }
            val backdrop = fill.compositeOver(colors.surfaceContainerHigh.compositeOver(colors.surface))
            val contrast = minOf(contrastRatio(ink, backdrop), contrastRatio(arrow, backdrop))
            if (contrast < 4.5f) Text(stringResource(R.string.design_contrast_warning, contrast),
                style = MaterialTheme.typography.bodySmall, color = colors.error)
            val base = skin.barRadius(options, glucose = true)
            Surface(color = fill, border = contentBorder(), shadowElevation = contentShadow(),
                shape = RoundedCornerShape(
                topStart = base, bottomStart = base,
                topEnd = skin.trendRadius(options, tk.glucodata.ui.trendRightCornerRadius(rate, true)),
                bottomEnd = skin.trendRadius(options, tk.glucodata.ui.trendRightCornerRadius(rate, false))
            )) {
                Row(Modifier.fillMaxWidth().padding(horizontal = skin.spacingFor(options), vertical = 4.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Text(String.format(Locale.getDefault(), if (mmol) "%.1f" else "%.0f", value),
                        color = ink, style = readingStyle(MaterialTheme.typography.titleLarge, options))
                    Spacer(Modifier.width(10.dp))
                    TrendIndicator(
                        trendResult = TrendEngine.TrendResult(TrendEngine.stateFor(rate), rate,
                            acceleration = 0f, confidence = 1f),
                        modifier = Modifier.size(26.dp),
                        color = arrow,
                        animate = false
                    )
                }
            }
        }
    }
}
