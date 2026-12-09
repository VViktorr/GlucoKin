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
import androidx.compose.ui.res.painterResource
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
    val rendererKind = kind.widgetKind
    if (rendererKind == null) {
        val image = if (kind == WidgetSettingsKind.CHART) R.drawable.widget_preview_expressive_static
                    else R.drawable.widget_preview_basic_static
        Image(painterResource(image), label, Modifier.fillMaxWidth().height(100.dp))
        return
    }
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
    val context = LocalContext.current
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
            List(24) { i -> GlucosePoint((100f + i * 2) / scale, "", timestamp - (23 - i) * 60_000L) },
            DisplayDataState.resolve(true, timestamp, timestamp, 5 * 60_000L, now),
            null, 0, false, if (fresh) null else staleLabel, if (fresh) 0f else null,
            WidgetRange(54f / scale, 70f / scale, 180f / scale, 250f / scale), isMmol)
    }
    val width = if (wide) rendererKind.defaultWidthDp else 200f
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
