package tk.glucodata.ui.designsystem

import android.graphics.Bitmap
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.roundToInt
import tk.glucodata.GlucoseWidget
import tk.glucodata.NotificationChartDrawer
import tk.glucodata.WidgetAppearance
import tk.glucodata.widget.ChartWidgetSizing
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tk.glucodata.GlucoseUpdateBroadcaster
import tk.glucodata.R
import tk.glucodata.widgets.*

@Composable
internal fun WidgetStylePreview(skin: Skin, black: Boolean) {
    var kind by rememberSaveable { mutableStateOf(WidgetSettingsKind.CLOCK_WEATHER) }
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(kind.labelRes) + " ▾")
        }
        StyledDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            WidgetSettingsKind.entries.forEach { option ->
                DropdownMenuItem(text = { Text(stringResource(option.labelRes)) },
                    onClick = { kind = option; expanded = false })
            }
        }
    }

    val context = LocalContext.current
    val tick by GlucoseUpdateBroadcaster.tick.collectAsStateWithLifecycle()
    val revision by WidgetConfigStore.revision.collectAsStateWithLifecycle()
    val clock by WidgetClockRefresh.revision.collectAsStateWithLifecycle()
    val density = LocalDensity.current.density
    val configuration = LocalConfiguration.current
    val saved = remember(context, kind, revision) {
        WidgetConfigStore.load(context, kind)
    }
    val config = widgetStyle(saved, skin, black)
    if (kind == WidgetSettingsKind.BASIC) {
        key(tick, clock, config, density, configuration) {
            val result by produceState<Result<Bitmap?>?>(null) {
                value = withContext(Dispatchers.IO) {
                    runCatching { GlucoseWidget.preview(config.renderSkin, density) }
                        .onFailure { if (it is CancellationException) throw it }
                }
            }
            val image = result?.getOrNull()
            if (image == null) Text(stringResource(if (result == null) R.string.loading_data else R.string.novalue))
            else Image(image.asImageBitmap(), stringResource(kind.labelRes),
                Modifier.fillMaxWidth().aspectRatio(image.width.toFloat() / image.height))
        }
        return
    }
    val provider = kind.widgetKind
    val isChart = kind == WidgetSettingsKind.CHART
    val width = provider?.defaultWidthDp ?: 320f
    val height = provider?.defaultHeightDp ?: 210f
    // Switching skins redraws the same snapshot without loading the history again.
    key(kind, tick, clock, saved.statsPeriod, saved.graphHours, configuration) {
        val snapshot by produceState<Result<WidgetSnapshot>?>(null) {
            value = withContext(Dispatchers.IO) {
                runCatching { WidgetDataSource.preview(context, if (isChart) saved.graphHours * 3_600_000L else WidgetUpdater.historyWindow(requireNotNull(provider), saved)) }
                    .onFailure { if (it is CancellationException) throw it }
            }
        }
        val data = snapshot?.getOrNull()
        if (data == null) {
            Text(stringResource(if (snapshot == null) R.string.loading_data else R.string.novalue))
        } else {
            val renderer = remember(context) { WidgetRenderer(context) }
            key(config, density) {
                val frame by produceState<Result<Bitmap>?>(null) {
                    value = withContext(Dispatchers.Default) {
                        runCatching {
                            val weather = if (kind.hasWeather && config.showWeather) WidgetWeatherSource.cached(context) else null
                            when {
                                isChart -> chartPreview(context, renderer, config, data, width, height, density, weather)
                                kind == WidgetSettingsKind.CLOCK_WEATHER ->
                                    renderer.renderClockHeader(config, data, width, height, density, weather, true, data.valueText, false)
                                else -> renderer.render(requireNotNull(provider), config, data, width, height, density)
                            }
                        }.onFailure { if (it is CancellationException) throw it }
                    }
                }
                val bitmap = frame?.getOrNull()
                if (bitmap == null) {
                    Text(stringResource(if (frame == null) R.string.loading_data else R.string.novalue))
                } else {
                    Image(bitmap.asImageBitmap(), renderer.describe(data), Modifier.fillMaxWidth()
                        .aspectRatio(width / height))
                }
            }
        }
    }
}

// Same header sizing, trace and history window as ExpressiveAppWidget. No weather fetch.
private fun chartPreview(
    context: Context, renderer: WidgetRenderer, config: WidgetConfig, data: WidgetSnapshot,
    width: Float, height: Float, density: Float, weather: WidgetWeather?
): Bitmap {
    val resources = context.resources.configuration
    val headerDp = ChartWidgetSizing.headerHeightDp(height, config, resources.fontScale)
    val chartDp = ChartWidgetSizing.chartHeightDp(height, headerDp)
    val header = renderer.renderClockHeader(config, data, width, headerDp, density, weather,
        false, data.current?.fullFormatted ?: data.valueText, true)
    val image = Bitmap.createBitmap(header.width, (height * density).roundToInt(), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(image)
    val night = resources.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    val background = when (config.background) {
        WidgetBackground.TRANSPARENT -> null
        WidgetBackground.SURFACE -> WidgetAppearance.surface(config.renderSkin, night)
        WidgetBackground.RANGE -> NotificationChartDrawer.getGlucoseColor(context, data.current?.primaryValue ?: 0f, data.isMmol)
    }
    val radius = config.cornerRadiusDp.coerceIn(0, 24) * density
    val bounds = RectF(0f, 0f, image.width.toFloat(), image.height.toFloat())
    if (background != null) canvas.drawRoundRect(bounds, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = background
        alpha = (config.opacity * 2.55f).roundToInt().coerceIn(0, 255)
    })
    canvas.drawBitmap(header, 0f, 0f, null)
    if (data.history.size >= 2 && chartDp >= 60f) {
        val chartContext = if (night || config.renderSkin != "AMOLED" || config.background != WidgetBackground.SURFACE)
            context else context.createConfigurationContext(Configuration(resources).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
            })
        bounds.top = (headerDp + ChartWidgetSizing.GAP_DP) * density
        val trace = NotificationChartDrawer.drawWidgetChart(chartContext, data.history, image.width,
            (chartDp * density).roundToInt(), data.isMmol, data.viewMode, config.showTargetBand,
            data.hasCalibration, data.sensorSerial, config.graphHours * 3_600_000L)
        if (trace != null) {
            canvas.clipPath(android.graphics.Path().apply { addRoundRect(bounds, radius, radius, android.graphics.Path.Direction.CW) })
            canvas.drawBitmap(trace, null, bounds, Paint(Paint.FILTER_BITMAP_FLAG))
        }
    }
    return image
}
