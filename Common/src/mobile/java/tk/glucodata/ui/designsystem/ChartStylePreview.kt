package tk.glucodata.ui.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tk.glucodata.GlucoseRangeColors
import tk.glucodata.SensorVisuals
import tk.glucodata.ui.GlucoseChartBands
import tk.glucodata.ui.GlucoseChartDots
import tk.glucodata.ui.GlucosePaletteState
import tk.glucodata.ui.chartRangePalette
import tk.glucodata.ui.chartRangeThresholds
import tk.glucodata.ui.primaryTracePalette
import tk.glucodata.ui.viewmodel.DashboardViewModel
import java.util.Locale

/** Illustrative single-sensor trace. No history query or live sensor subscription. */
@Composable
internal fun ChartStylePreview(skin: Skin, model: DashboardViewModel, sampleMg: Int? = null, rate: Float = 0f) {
    val unit by model.unit.collectAsStateWithLifecycle()
    val low by model.targetLow.collectAsStateWithLifecycle()
    val high by model.targetHigh.collectAsStateWithLifecycle()
    val veryLow by model.veryLowThreshold.collectAsStateWithLifecycle()
    val veryHigh by model.veryHighThreshold.collectAsStateWithLifecycle()
    val rangeColors by model.glucoseAppChartRangeColorsEnabled.collectAsStateWithLifecycle()
    val sensor by model.sensorName.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val dark = LocalBaseDark.current
    val mmol = tk.glucodata.ui.util.GlucoseFormatter.isMmol(unit)
    val limits = chartRangeThresholds(mmol, low, high, veryLow, veryHigh)
    @Suppress("UNUSED_VARIABLE")
    val revision = GlucosePaletteState.revision
    val lowTint = Color(GlucoseRangeColors.low(dark))
    val highTint = Color(GlucoseRangeColors.high(dark))
    val palette = primaryTracePalette(
        bandPalette = chartRangePalette(dark, rangeColors, colors.primary, lowTint, highTint),
        isDark = dark,
        pickedColor = SensorVisuals.colorOverrideArgb(sensor)?.let { Color(it) },
        identityColor = colors.primary,
        identityTintFraction = 0f,
        neutralBase = colors.onSurfaceVariant,
        lowTintBase = lowTint,
        highTintBase = highTint
    )
    val band = Color(GlucoseRangeColors.targetBackground(dark)).copy(alpha = .12f)
    val label = if (mmol) "%.1f – %.1f %s" else "%.0f – %.0f %s"
    Text(String.format(Locale.getDefault(), label, limits.low, limits.high, unit),
        style = MaterialTheme.typography.labelLarge,
        color = if (dark) colors.onSurface else colors.onSurfaceVariant)
    Canvas(Modifier.fillMaxWidth().height(96.dp)) {
        if (size.minDimension <= 0f) return@Canvas
        val simulated = sampleMg?.let { current ->
            (0..9).map { tk.glucodata.ui.util.GlucoseFormatter.displayFromMgDl((current - rate * (9 - it) * 2f).coerceIn(50f, 300f), mmol) }
        }
        val ceiling = maxOf(limits.veryHigh, simulated?.maxOrNull() ?: limits.veryHigh)
        val floor = minOf(limits.veryLow, simulated?.minOrNull() ?: limits.veryLow)
        val span = (ceiling - floor).coerceAtLeast(.01f)
        fun y(value: Float) = size.height * (.10f + .8f * (ceiling - value) / span)
        val top = y(limits.high)
        val bottom = y(limits.low)
        drawRect(band, Offset(0f, top), Size(size.width, bottom - top))
        val grid = colors.onSurface.copy(alpha = (if (dark) .16f else .08f) * GlucoseChartDots.gridContrast)
        for (line in listOf(top, bottom)) drawLine(grid, Offset(0f, line), Offset(size.width, line), 1.dp.toPx())
        val stops = GlucoseChartBands.verticalStops(
            palette.veryHigh, palette.high, palette.inRange, palette.low, palette.veryLow,
            y(limits.veryHigh), top, bottom, y(limits.veryLow), size.height,
            minOf(size.height * .025f, GlucoseChartBands.DEFAULT_FADE_PX)
        )
        val brush = Brush.verticalGradient(*stops.toTypedArray(), startY = 0f, endY = size.height)
        val middle = (top + bottom) / 2f
        val heights = simulated?.map { y(it) } ?: listOf(middle, bottom, size.height * .94f, bottom, middle, top,
            size.height * .06f, top, middle, middle)
        val step = size.width / (heights.size - 1)
        val dots = GlucoseChartDots.streamEnabled
        val stroke = 2.5.dp.toPx() * GlucoseChartDots.lineWidth
        for (i in 0 until heights.lastIndex) {
            val a = Offset(i * step, heights[i])
            val b = Offset((i + 1) * step, heights[i + 1])
            if (dots) {
                for (j in 0..3) drawCircle(brush, stroke * GlucoseChartDots.scale / 2f, a + (b - a) * (j / 4f))
                if (i == heights.lastIndex - 1) drawCircle(brush, stroke * GlucoseChartDots.scale / 2f, b)
            } else drawLine(brush, a, b, stroke, StrokeCap.Round)
        }
    }
}
