package tk.glucodata.widgets

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import tk.glucodata.Applic
import tk.glucodata.CurrentDisplaySource
import tk.glucodata.DisplayDataState
import tk.glucodata.GlucosePoint
import tk.glucodata.R
import tk.glucodata.ui.DisplayValues
import tk.glucodata.ui.util.SettingsChoiceChip
import java.util.Locale

@Composable
internal fun WidgetAppearancePreview(kind: WidgetSettingsKind, config: WidgetConfig) {
    val label = stringResource(R.string.widget_sample_title)
    Text(label, style = MaterialTheme.typography.titleMedium)
    var fresh by rememberSaveable(kind) { mutableStateOf(true) }
    var wide by rememberSaveable(kind) { mutableStateOf(true) }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(true, false).forEach { state ->
            SettingsChoiceChip(selected = fresh == state, onClick = { fresh = state },
                label = { Text(stringResource(if (state) R.string.widget_sample_fresh else R.string.widget_sample_stale)) })
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(false, true).forEach { size ->
            SettingsChoiceChip(selected = wide == size, onClick = { wide = size },
                label = { Text(stringResource(if (size) R.string.widget_sample_wide else R.string.widget_sample_compact)) })
        }
    }
    val isMmol = Applic.unit == 1
    val staleLabel = stringResource(R.string.widget_sample_stale)
    val snapshot = remember(isMmol, fresh, staleLabel) {
        val now = System.currentTimeMillis()
        val timestamp = if (fresh) now else now - 60 * 60_000L
        val scale = if (isMmol) 18.0182f else 1f
        val value = 126f / scale
        val formatted = if (isMmol) String.format(Locale.getDefault(), "%.1f", value) else "126"
        val current = if (fresh) CurrentDisplaySource.Snapshot(
            timeMillis = timestamp, rate = 0f, sensorId = null, sensorGen = 0, index = 0,
            viewMode = 0, source = "preview", autoValue = value, rawValue = value,
            sharedDisplayValue = value, sharedMgdl = 126, isMmol = isMmol,
            displayValues = DisplayValues(value, primaryStr = formatted, fullFormatted = formatted)
        ) else null
        WidgetSnapshot(now, current,
            List(24) { i -> GlucosePoint(timestamp - (23 - i) * 60_000L, (103f + i) / scale) },
            DisplayDataState.resolve(true, timestamp, timestamp, 5 * 60_000L, now),
            null, 0, false, if (fresh) null else staleLabel, if (fresh) 0f else null,
            WidgetRange(54f / scale, 70f / scale, 180f / scale, 250f / scale), isMmol, sensorDays = WidgetSensorDays(total = 14, remaining = 4))
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val maxPreviewWidth = (if (wide) 400.dp else if (kind.widgetKind == null) 174.dp else 200.dp)
        val width = maxWidth.coerceAtMost(maxPreviewWidth).value.coerceAtLeast(1f)
        WidgetPreviewContent(kind, config, snapshot, label, width, fresh)
    }
}

@Composable
private fun WidgetPreviewContent(
    kind: WidgetSettingsKind,
    config: WidgetConfig,
    snapshot: WidgetSnapshot,
    label: String,
    width: Float,
    fresh: Boolean,
) {
    val context = LocalContext.current
    val rendererKind = kind.widgetKind
    if (rendererKind == null) {
        val palette = MaterialTheme.colorScheme
        val surface = when (config.background) {
            WidgetBackground.SURFACE -> palette.surfaceContainerHigh
            WidgetBackground.RANGE -> if (fresh) palette.secondaryContainer else palette.surfaceContainerHigh
            WidgetBackground.TRANSPARENT -> Color.Transparent
        }
        val radius = when (config.shape) {
            WidgetShape.SQUARE -> 0
            WidgetShape.PILL -> 48
            WidgetShape.ROUND -> 24
            WidgetShape.SYSTEM -> 16
        }
        Column(Modifier.width(width.dp).background(surface.copy(alpha = surface.alpha * config.opacity / 100f),
            RoundedCornerShape((config.cornerRadiusDp.takeIf { it > 0 } ?: radius).dp)).padding(12.dp)) {
            val value = buildString {
                append(snapshot.valueText)
                if (fresh && config.showArrow) append(" →")
                if (config.showUnit) append(" ${snapshot.unitText}")
            }
            Text(value, fontSize = (30f * config.glucoseScale / 100f).sp)
            if (config.showTime) {
                val time = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(snapshot.history.last().timestamp))
                Text(time, style = MaterialTheme.typography.labelSmall)
            }
            if (kind == WidgetSettingsKind.CHART) {
                if (config.showSensorDays) {
                    snapshot.sensorDays?.let { days ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            repeat(days.total) { day ->
                                val color = if (day < days.remaining) Color.White else Color(0x407F7F7F)
                                Spacer(Modifier.weight(1f).height(2.dp).background(color, RoundedCornerShape(1.dp)))
                            }
                        }
                    }
                }
                val color = palette.primary.toArgb()
                val graph = remember(context, snapshot, width, color) {
                    tk.glucodata.widget.WidgetBitmapGenerators.generateChartBitmap(
                        context, snapshot.history.map { tk.glucodata.ui.GlucosePoint(it.value, "", it.timestamp) },
                        width.toInt(), 64, color, snapshot.isMmol)
                }
                Image(graph.asImageBitmap(), label, Modifier.fillMaxWidth().height(64.dp))
            }
        }
        return
    }
    val height = rendererKind.defaultHeightDp
    val bitmap = remember(rendererKind, context, config, snapshot, width) {
        val renderer = WidgetRenderer(context)
        if (rendererKind == WidgetKind.CLOCK_WEATHER) {
            renderer.renderClockHeader(config, snapshot, width, height, 1.5f,
                WidgetWeather(17, 1, snapshot.now), true, snapshot.valueText, false)
        } else renderer.render(rendererKind, config, snapshot, width, height, 1.5f)
    }
    Image(bitmap.asImageBitmap(), label, Modifier.width(width.dp).aspectRatio(width / height))
}
