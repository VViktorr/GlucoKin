@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package tk.glucodata.widgets

import androidx.compose.material3.IconButton
import tk.glucodata.ui.components.StyledSwitch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope

import tk.glucodata.ui.components.AppSlider

import tk.glucodata.ui.util.SettingsChoiceChip
import tk.glucodata.ui.util.appButtonShapes

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import tk.glucodata.ui.components.StyledSettingsCard
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import tk.glucodata.ui.components.AppTopBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import tk.glucodata.composeFamily
import tk.glucodata.WidgetAppearance
import tk.glucodata.ui.designsystem.widgetStyle
import tk.glucodata.GlucoseWidget
import tk.glucodata.R
import tk.glucodata.ui.symbols.Symbols
import tk.glucodata.widget.ExpressiveWidgetReceiver

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetSettingsScreen(navController: NavController) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf<WidgetSettingsKind?>(null) }
    var weatherPermissionGranted by remember {
        mutableStateOf(
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        )
    }
    val locationRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        weatherPermissionGranted = granted
        if (granted) {
            WidgetUpdater.requestUpdateAll(context)
            ExpressiveWidgetReceiver.updateAll(context)
        }
    }

    BackHandler(enabled = selected != null) { selected = null }

    Scaffold(
        topBar = {
            AppTopBar(
                title = selected?.let { stringResource(it.labelRes) }
                    ?: stringResource(R.string.widget_settings_title),
                onNavigateBack = {
                    if (selected != null) selected = null else navController.popBackStack()
                }
            )
        }
    ) { padding ->
        if (selected == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                var globalFont by remember { mutableStateOf(WidgetConfigStore.load(context, WidgetSettingsKind.BASIC).fontFamily) }
                Text(stringResource(R.string.widget_font_title), style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WidgetFontFamily.values().forEach { family ->
                        SettingsChoiceChip(
                            selected = globalFont == family,
                            onClick = {
                                globalFont = family
                                WidgetConfigStore.selectFont(context, family)
                            },
                            label = { Text(family.displayName(context), fontFamily = family.composeFamily(context)) }
                        )
                    }
                }
                WidgetSettingsKind.entries.forEach { kind ->
                    WidgetCard(kind = kind, onClick = { selected = kind })
                }
                Text(
                    stringResource(R.string.widget_settings_data_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
        } else {
            val kind = selected!!
            var config by remember(kind) { mutableStateOf(WidgetConfigStore.load(context, kind)) }
            WidgetDetailSettings(
                modifier = Modifier.padding(padding),
                kind = kind,
                config = config,
                hasLocationPermission = weatherPermissionGranted,
                onLocationPermission = { locationRequest.launch(Manifest.permission.ACCESS_COARSE_LOCATION) },
                onSettingsFinished = { refreshWidget(context, kind) },
                onChange = {
                    config = it
                    WidgetConfigStore.save(context, kind, it)
                    refreshWidget(context, kind)
                }
            )
        }
    }
}

/** Keep unsnapped drag position separate from persisted integer percentages.
 * Feeding rounded preferences straight back into a continuous Slider resets
 * its thumb offset on every recomposition, swallowing small drag movements.
 */
@Composable
private fun WidgetSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onValueChangeFinished: () -> Unit
) {
    var dragValue by remember { mutableStateOf(value) }
    var dragging by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(value, dragging) {
        if (!dragging) dragValue = value
    }
    AppSlider(
        value = dragValue,
        valueRange = valueRange,
        steps = steps,
        onValueChange = {
            dragging = true
            dragValue = it
            onValueChange(it)
        },
        onValueChangeFinished = {
            // Commit the final thumb position before requesting the last render.
            onValueChange(dragValue)
            dragging = false
            onValueChangeFinished()
        }
    )
}

@Composable
private fun WidgetCard(kind: WidgetSettingsKind, onClick: () -> Unit) {
    StyledSettingsCard(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(kind.labelRes), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(kind.descriptionRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(Symbols.ChevronRightFilled, contentDescription = null)
        }
    }
}

private fun refreshWidget(context: android.content.Context, kind: WidgetSettingsKind) {
    when (kind) {
        WidgetSettingsKind.BASIC -> GlucoseWidget.refreshSettings()
        WidgetSettingsKind.CHART -> ExpressiveWidgetReceiver.updateAll(context)
        WidgetSettingsKind.RANGE, WidgetSettingsKind.CLOCK_WEATHER ->
            WidgetUpdater.requestUpdateAll(context)
    }
}

@Composable
private fun WidgetDetailSettings(
    modifier: Modifier,
    kind: WidgetSettingsKind,
    config: WidgetConfig,
    onChange: (WidgetConfig) -> Unit,
    hasLocationPermission: Boolean,
    onLocationPermission: () -> Unit,
    onSettingsFinished: () -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(stringResource(kind.descriptionRes), color = MaterialTheme.colorScheme.onSurfaceVariant)
        ApplyOtherWidgets(kind, config)

        Text(stringResource(R.string.widget_section_appearance), style = MaterialTheme.typography.titleMedium)
        val context = LocalContext.current
        val displayed = widgetStyle(config)
        if (config.appearanceOverrides != 0) {
            TextButton(onClick = { onChange(WidgetConfigStore.inheritAppearance(context, kind, config)) }) {
                Text(stringResource(R.string.design_widget_inherit))
            }
        }
        Text(stringResource(R.string.widget_font_weight), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(300, 400, 500, 600, 700).forEach { weight ->
                SettingsChoiceChip(
                    selected = displayed.primaryFontWeight == weight,
                    onClick = { onChange(config.copy(primaryFontWeight = weight, secondaryFontWeight = weight,
                        appearanceOverrides = config.appearanceOverrides or WidgetAppearance.WEIGHT)) },
                    label = { Text(weight.toString()) })
            }
        }


        Text(if (kind.hasWeather) stringResource(R.string.widget_clock_detail_size_value, config.detailScale) else stringResource(R.string.widget_detail_size_value, config.detailScale))
        WidgetSlider(
            onValueChangeFinished = onSettingsFinished,
            value = config.detailScale.toFloat(),
            onValueChange = { onChange(config.copy(detailScale = (it / 5f).toInt() * 5)) },
            valueRange = 70f..180f
        )

        Text(if (kind.hasWeather) stringResource(R.string.widget_clock_glucose_size_value, config.glucoseScale) else stringResource(R.string.widget_glucose_size_value, config.glucoseScale))
        WidgetSlider(
            onValueChangeFinished = onSettingsFinished,
            value = config.glucoseScale.toFloat(),
            onValueChange = { onChange(config.copy(glucoseScale = (it / 5f).toInt() * 5)) },
            valueRange = 70f..180f
        )

        Text(stringResource(R.string.widget_corner_radius_value, displayed.cornerRadiusDp))
        WidgetSlider(
            onValueChangeFinished = onSettingsFinished,
            value = displayed.cornerRadiusDp.toFloat(),
            onValueChange = { onChange(config.copy(appearanceOverrides = config.appearanceOverrides or WidgetAppearance.RADIUS, cornerRadiusDp = it.toInt().coerceIn(0, 24))) },
            valueRange = 0f..24f,
            steps = 23
        )

        Text(stringResource(R.string.widget_background), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            BackgroundChip(WidgetBackground.SURFACE, R.string.widget_bg_surface, config, onChange)
            BackgroundChip(WidgetBackground.RANGE, R.string.widget_bg_range, config, onChange)
            BackgroundChip(WidgetBackground.TRANSPARENT, R.string.widget_bg_none, config, onChange)
        }

        if (config.background != WidgetBackground.TRANSPARENT) {
            Text(stringResource(R.string.widget_opacity_value, displayed.opacity))
            WidgetSlider(
                onValueChangeFinished = onSettingsFinished,
                value = displayed.opacity.toFloat(),
                onValueChange = { onChange(config.copy(appearanceOverrides = config.appearanceOverrides or WidgetAppearance.OPACITY, opacity = (it / 5f).toInt() * 5)) },
                valueRange = 20f..100f
            )
        }

        HorizontalDivider()
        Text(stringResource(R.string.widget_section_visibility), style = MaterialTheme.typography.titleMedium)
        WidgetSwitch(stringResource(R.string.widget_show_arrow), config.showArrow) {
            onChange(config.copy(showArrow = it))
        }

        if (kind != WidgetSettingsKind.BASIC) {
            WidgetSwitch(stringResource(R.string.widget_range_colors), config.rangeColors) {
                onChange(config.copy(rangeColors = it))
            }
        }

        WidgetSwitch(stringResource(R.string.widget_show_time), config.showTime) {
            onChange(config.copy(showTime = it))
        }

        if (kind != WidgetSettingsKind.BASIC) {
            WidgetSwitch(stringResource(R.string.widget_show_delta), config.showDelta) {
                onChange(config.copy(showDelta = it))
            }
            WidgetSwitch(stringResource(R.string.widget_show_unit), config.showUnit) {
                onChange(config.copy(showUnit = it))
            }


        }

        if (kind == WidgetSettingsKind.CHART || kind == WidgetSettingsKind.CLOCK_WEATHER) {
            WidgetSwitch(stringResource(R.string.widget_show_sensor_days), config.showSensorDays) {
                onChange(config.copy(showSensorDays = it))
            }
        }

        if (kind.hasWeather) {
            HorizontalDivider()
            Text(stringResource(R.string.widget_section_components), style = MaterialTheme.typography.titleMedium)

            WidgetSwitch(stringResource(R.string.widget_show_date), config.showDate) {
                onChange(config.copy(showDate = it))
            }
            WidgetSwitch(stringResource(R.string.widget_show_weather), config.showWeather) {
                onChange(config.copy(showWeather = it))
            }
            if (config.showWeather) {
                Text(stringResource(R.string.widget_weather_size_value, config.weatherScale))
                WidgetSlider(
                    onValueChangeFinished = onSettingsFinished,
                    value = config.weatherScale.toFloat(),
                    onValueChange = { onChange(config.copy(weatherScale = (it / 5f).toInt() * 5)) },
                    valueRange = 70f..200f
                )

                Text(stringResource(R.string.widget_weather_icon_size_value, config.weatherIconScale))
                WidgetSlider(
                    onValueChangeFinished = onSettingsFinished,
                    value = config.weatherIconScale.toFloat(),
                    onValueChange = { onChange(config.copy(weatherIconScale = (it / 5f).toInt() * 5)) },
                    valueRange = 70f..220f
                )

                Text(stringResource(R.string.widget_temperature_size_value, config.temperatureScale))
                WidgetSlider(
                    onValueChangeFinished = onSettingsFinished,
                    value = config.temperatureScale.toFloat(),
                    onValueChange = { onChange(config.copy(temperatureScale = (it / 5f).toInt() * 5)) },
                    valueRange = 70f..200f
                )

                Text(stringResource(R.string.widget_weather_shift_value, config.weatherShiftDp))
                WidgetSlider(
                    onValueChangeFinished = onSettingsFinished,
                    value = config.weatherShiftDp.toFloat(),
                    onValueChange = { onChange(config.copy(weatherShiftDp = it.toInt())) },
                    valueRange = 0f..80f
                )

                WidgetSwitch(stringResource(R.string.widget_show_weather_icon), config.showWeatherIcon) {
                    onChange(config.copy(showWeatherIcon = it))
                }
                WidgetSwitch(stringResource(R.string.widget_show_temperature), config.showTemperature) {
                    onChange(config.copy(showTemperature = it))
                }
                if (!hasLocationPermission) {
                    TextButton(shapes = appButtonShapes(), onClick = onLocationPermission) {
                        Text(stringResource(R.string.widget_weather_permission))
                    }
                }
                Text(
                    stringResource(R.string.widget_weather_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (kind.hasGraph) {
            HorizontalDivider()
            Text(stringResource(R.string.widget_graph_hours), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(1, 3, 6, 12, 24).forEach { hours ->
                    SettingsChoiceChip(
                        selected = config.graphHours == hours,
                        onClick = { onChange(config.copy(graphHours = hours)) },
                        label = { Text(stringResource(R.string.widget_hours_short, hours)) }
                    )
                }
            }
            WidgetSwitch(stringResource(R.string.widget_target_band), config.showTargetBand) {
                onChange(config.copy(showTargetBand = it))
            }
        }

        if (kind.hasStats) {
            HorizontalDivider()
            Text(stringResource(R.string.widget_period), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    WidgetStatsPeriod.TODAY to R.string.widget_period_today,
                    WidgetStatsPeriod.DAY to R.string.widget_period_24h,
                    WidgetStatsPeriod.WEEK to R.string.widget_period_7d
                ).forEach { (period, label) ->
                    SettingsChoiceChip(
                        selected = config.statsPeriod == period,
                        onClick = { onChange(config.copy(statsPeriod = period)) },
                        label = { Text(stringResource(label)) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ApplyOtherWidgets(kind: WidgetSettingsKind, config: WidgetConfig) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    TextButton(shapes = appButtonShapes(), onClick = {
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                WidgetConfigStore.applyToOthers(context, kind, config)
            }
            android.widget.Toast.makeText(
                context,
                if (saved) R.string.widget_applied_to_others else R.string.widget_apply_failed,
                android.widget.Toast.LENGTH_SHORT,
            ).show()
        }
    }) {
        Text(stringResource(R.string.widget_apply_all_to_others))
    }
}

@Composable
private fun BackgroundChip(
    background: WidgetBackground,
    label: Int,
    config: WidgetConfig,
    onChange: (WidgetConfig) -> Unit
) {
    SettingsChoiceChip(
        selected = config.background == background,
        onClick = { onChange(config.copy(background = background)) },
        label = { Text(stringResource(label)) }
    )
}

@Composable
private fun WidgetSwitch(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    tk.glucodata.ui.components.SettingsSwitchItem(
        title = title,
        checked = checked,
        onCheckedChange = onCheckedChange,
    )
}
