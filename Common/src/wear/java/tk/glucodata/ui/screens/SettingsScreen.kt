package tk.glucodata.ui.screens

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.wear.compose.material3.RadioButton
import tk.glucodata.WearOngoingActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeText
import tk.glucodata.BuildConfig
import tk.glucodata.R
import tk.glucodata.settings.observeChanges
import tk.glucodata.ui.WearNavigationRow
import tk.glucodata.ui.WearSectionTitle
import tk.glucodata.ui.util.findActivity
import tk.glucodata.ui.util.fullRestart

@Composable
fun SettingsScreen(
    onOpenAlerts: () -> Unit,
    onOpenSensor: () -> Unit,
    onOpenExchange: () -> Unit = {},
    onOpenUpdates: () -> Unit = {},
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val deltaSettings = androidx.compose.runtime.remember(context) { tk.glucodata.settings.DisplayDeltaSettings(context) }
    val deltaState by deltaSettings.state.collectAsState(tk.glucodata.settings.DisplayDeltaSettings.State())
    var ongoingIconMode by remember(context) { mutableIntStateOf(WearOngoingActivity.iconMode(context)) }
    DisposableEffect(context) {
        val prefs = WearOngoingActivity.iconPreferences(context)
        val stop = prefs.observeChanges("mode") {
            ongoingIconMode = WearOngoingActivity.iconMode(context)
        }
        onDispose(stop)
    }
    val accent = tk.glucodata.ui.theme.watchAccent()
    ScreenScaffold(timeText = { TimeText() }) {
        ScalingLazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 22.dp),
        ) {
            item {
                WearSectionTitle(stringResource(R.string.settings))
            }
            item {
                WearNavigationRow(stringResource(R.string.alarms), onClick = onOpenAlerts)
            }
            item {
                WearNavigationRow(stringResource(R.string.sensor), onClick = onOpenSensor)
            }
            item {
                WearNavigationRow(stringResource(R.string.app_updates_title), onClick = onOpenUpdates)
            }
            item {
                WearNavigationRow(
                    stringResource(R.string.restart_app),
                    onClick = { context.findActivity()?.fullRestart() },
                )
            }
            item { WearSectionTitle(stringResource(R.string.watch_accent_title)) }
            item { WatchDisplaySwitch("ambient_large_digits", false, R.string.watch_ambient_digits) }
            item { WatchDisplaySwitch("ambient_age_bar", true, R.string.watch_ambient_age) }
            if (tk.glucodata.BuildConfig.SENSOR_DEMO) {
                item {
                    var demo by remember { mutableIntStateOf(tk.glucodata.DemoGlucoseSource.selectedSensor ?: -1) }
                    WearNavigationRow(if (demo < 0) "DEMO ▶" else "DEMO ${demo + 1} →", onClick = {
                        demo = if (demo >= 3) -1 else demo + 1
                        if (demo < 0) tk.glucodata.DemoGlucoseSource.registeredFamilies()
                            .forEach(tk.glucodata.DemoGlucoseSource::removeFamily)
                        else tk.glucodata.DemoGlucoseSource.select(demo)
                    })
                }
            }
            item { WatchDisplaySwitch("home_chart", true, R.string.watch_home_chart) }
            item { WatchDisplaySwitch("large_digits", false, R.string.watch_large_digits) }
            items(tk.glucodata.ui.theme.WatchAccent.entries.size) { index ->
                val option = tk.glucodata.ui.theme.WatchAccent.entries[index]
                RadioButton(selected = accent == option,
                    onSelect = { tk.glucodata.ui.theme.watchAppearance(context).edit().putString("accent", option.name).apply() },
                    label = { Text(stringResource(option.title)) }, modifier = Modifier.fillMaxWidth())
            }
            item { WearSectionTitle(stringResource(R.string.wear_ongoing_icon_title)) }
            val iconOptions = listOf(
                R.string.wear_ongoing_icon_normal,
                R.string.wear_ongoing_icon_value,
                R.string.wear_ongoing_icon_trend,
                R.string.wear_ongoing_icon_combined,
            )
            items(iconOptions.size) { mode ->
                RadioButton(
                    selected = ongoingIconMode == mode,
                    onSelect = {
                        ongoingIconMode = mode
                        WearOngoingActivity.setIconMode(context, mode)
                    },
                    label = { Text(stringResource(iconOptions[mode])) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            // Reading colours are no longer a watch-local choice: the palette,
            // the band overrides and the "colour values by range" switch all
            // arrive from the phone, so the two surfaces cannot disagree.
            // Same for the predictive simulation, which is shown here only so
            // the state is visible from the wrist.
            item {
                val known = tk.glucodata.WearToggleSync
                    .knownEnabled(tk.glucodata.WearToggleSync.SCOPE_PREF, "prediction")
                androidx.wear.compose.material3.SwitchButton(
                    checked = known ?: tk.glucodata.ui.WearPrediction.isEnabled(),
                    onCheckedChange = { on ->
                        tk.glucodata.WearToggleSync
                            .request(tk.glucodata.WearToggleSync.SCOPE_PREF, "prediction", on)
                    },
                    label = { Text(stringResource(R.string.wear_prediction_title)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                androidx.wear.compose.material3.SwitchButton(
                    checked = deltaState.wearEnabled,
                    onCheckedChange = { on ->
                        deltaSettings.setWearEnabled(on)
                    },
                    label = { Text(stringResource(R.string.display_show_delta_title)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                WearNavigationRow(
                    stringResource(R.string.wear_exchange_title),
                    onClick = onOpenExchange,
                )
            }
            item {
                Text(stringResource(R.string.font_notice), style = MaterialTheme.typography.bodySmall)
            }
            item {
                WearNavigationRow(stringResource(R.string.font_licenses_title),
                    onClick = { tk.glucodata.FontLicenses.show(context) })
            }
            item {
                Text(
                    text = BuildConfig.VERSION_NAME,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun WatchDisplaySwitch(key: String, default: Boolean, label: Int) {
    val prefs = tk.glucodata.ui.theme.watchAppearance(androidx.compose.ui.platform.LocalContext.current)
    androidx.wear.compose.material3.SwitchButton(
        checked = tk.glucodata.ui.theme.watchDisplayFlag(key, default),
        onCheckedChange = { prefs.edit().putBoolean(key, it).apply() },
        label = { Text(stringResource(label)) },
        modifier = Modifier.fillMaxWidth()
    )
}
