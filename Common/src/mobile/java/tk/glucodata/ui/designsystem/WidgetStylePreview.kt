package tk.glucodata.ui.designsystem

import android.graphics.Bitmap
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
    var kind by rememberSaveable { mutableStateOf(WidgetKind.CLOCK_WEATHER) }
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(kind.labelRes) + " ▾")
        }
        StyledDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            WidgetKind.entries.forEach { option ->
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
        WidgetConfigStore.load(context, WidgetSettingsKind.from(kind))
    }
    val config = widgetStyle(saved, skin, black)
    // Switching skins redraws the same snapshot without loading the history again.
    key(kind, tick, clock, saved.statsPeriod, configuration) {
        val snapshot by produceState<Result<WidgetSnapshot>?>(null) {
            value = withContext(Dispatchers.IO) {
                runCatching { WidgetDataSource.preview(context, WidgetUpdater.historyWindow(kind, saved)) }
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
                            val w = kind.defaultWidthDp
                            val h = kind.defaultHeightDp
                            if (kind == WidgetKind.CLOCK_WEATHER) {
                                val weather = if (config.showWeather) WidgetWeatherSource.cached(context) else null
                                renderer.renderClockHeader(config, data, w, h, density, weather, true, data.valueText, false)
                            } else renderer.render(kind, config, data, w, h, density)
                        }.onFailure { if (it is CancellationException) throw it }
                    }
                }
                val bitmap = frame?.getOrNull()
                if (bitmap == null) {
                    Text(stringResource(if (frame == null) R.string.loading_data else R.string.novalue))
                } else {
                    Image(bitmap.asImageBitmap(), renderer.describe(data), Modifier.fillMaxWidth()
                        .aspectRatio(kind.defaultWidthDp / kind.defaultHeightDp))
                }
            }
        }
    }
}
