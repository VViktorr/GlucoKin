package tk.glucodata.ui.designsystem

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import tk.glucodata.ui.TabGlyph
import tk.glucodata.ui.TabIcon
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import tk.glucodata.ui.components.SettingsItem
import tk.glucodata.ui.components.settingsCardBorder
import tk.glucodata.ui.components.settingsCardShadow
import tk.glucodata.ui.journal.JournalMetricCard
import tk.glucodata.ui.symbols.Symbols
import tk.glucodata.data.journal.JournalEntryType
import tk.glucodata.R
import tk.glucodata.ui.sensorElapsedOverlay

// Widgets read the local display snapshot. Alarm examples never schedule notifications.
@Composable
internal fun StylePreview(area: Area, skin: Skin, model: tk.glucodata.ui.viewmodel.DashboardViewModel, alarm: AlarmSample, options: Controls, sampleMg: Int? = null, rate: Float = 0f) {
    val colors = MaterialTheme.colorScheme
    val widget = area == Area.WIDGETS
    val primary = area == Area.BARS
    val radius = when (area) {
        Area.BARS -> skin.barRadius(options, glucose = false)
        Area.ALARMS -> skin.radius(32.dp, options.corners)
        Area.SENSORS -> skin.radius(28.dp, options.corners)
        Area.STATS -> skin.radius(28.dp, options.corners)
        else -> skin.radius(16.dp, options.corners)
    }
    val ink = if (primary) colors.onPrimaryContainer else colors.onSurface
    val background = when {
        primary -> colors.primaryContainer
        widget -> colors.background
        area == Area.SETTINGS || area == Area.JOURNAL -> colors.background
        area == Area.NAV -> colors.surfaceContainer
        else -> colors.surfaceContainerHigh
    }
    val contentCard = area == Area.CHART || area == Area.BARS || area == Area.SENSORS || area == Area.STATS
    Surface(color = background, contentColor = ink,
        border = when {
            area == Area.APP -> settingsCardBorder()
            contentCard -> contentBorder(background = background)
            else -> null
        },
        shadowElevation = when {
            area == Area.APP -> settingsCardShadow()
            contentCard -> contentShadow()
            else -> 0.dp
        },
        shape = if (area == Area.STATS) profileCardShape(28.dp, 16.dp) else RoundedCornerShape(radius),
        modifier = Modifier.fillMaxWidth()) {
        val sample = if (area == Area.BARS) Modifier.fillMaxWidth().sensorElapsedOverlay(
            1f - 6.25f / 14f, colors.sensorElapsedColor(background, ink, skin)
        ) else Modifier
        Column(sample.padding(skin.spacingFor(options)), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (area != Area.HERO && !widget) Text(stringResource(R.string.design_sample), style = MaterialTheme.typography.labelMedium)
            when (area) {
                Area.SETTINGS -> SettingsItem(
                    title = stringResource(R.string.design_title),
                    subtitle = skin.label,
                    icon = Symbols.SettingsAccessibilityFilled,
                    iconTint = colors.primary
                )
                Area.JOURNAL -> JournalMetricCard(
                    title = stringResource(R.string.journal_type_food),
                    value = stringResource(R.string.unit_carbs_value, "42"),
                    detail = stringResource(R.string.journal_events_today, 2),
                    icon = Symbols.RestaurantFilled,
                    type = JournalEntryType.CARBS,
                    modifier = Modifier.fillMaxWidth()
                )
                Area.NAV -> Row(Modifier.fillMaxWidth()) {
                    val active = remember { mutableIntStateOf(2) }
                    val glyphs = listOf(TabGlyph.STATISTICS, TabGlyph.JOURNAL, TabGlyph.DASHBOARD, TabGlyph.SENSORS, TabGlyph.SETTINGS)
                    val filled = listOf(Symbols.BarChartFilled, Symbols.EditNoteFilled, Symbols.LegendToggleFilled,
                        Symbols.SensorsFilled, Symbols.SettingsFilled)
                    val tabs = listOf(
                        Symbols.BarChart to R.string.statistics_title,
                        Symbols.EditNote to R.string.journal_title,
                        Symbols.LegendToggle to R.string.dashboard,
                        Symbols.Sensors to R.string.sensors_title,
                        Symbols.Settings to R.string.settings
                    )
                    tabs.forEachIndexed { index, (icon, label) ->
                        val selected = active.intValue == index
                        Column(Modifier.weight(1f).selectable(selected, role = androidx.compose.ui.semantics.Role.Tab) {
                            active.intValue = index
                        }.heightIn(min = 48.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                            Surface(shape = RoundedCornerShape(50),
                                color = if (selected) colors.secondaryContainer else background,
                                contentColor = if (selected) colors.onSecondaryContainer else colors.onSurface) {
                                TabIcon(selected, filled[index], icon, stringResource(label), glyphs[index],
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
                            }
                            if (options.navLabels && (!options.selectedLabelOnly || selected)) Text(stringResource(label), maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                Area.CHART -> ChartStylePreview(skin, model, sampleMg, rate)
                Area.BARS -> Text("Libre 2   ·   6 d  6 h", style = MaterialTheme.typography.titleMedium)
                Area.SENSORS -> {
                    Text("Libre 2   ·   6 d  6 h",style=MaterialTheme.typography.titleMedium)
                    val progressInk = colors.primary
                    LinearProgressIndicator(progress={ 6.25f/14f },modifier=Modifier.fillMaxWidth(),
                        color=progressInk,trackColor=progressInk.copy(alpha=.18f))
                }
                Area.STATS -> {
                    Text("TIR   78%",style=MaterialTheme.typography.titleLarge)
                    LinearProgressIndicator(progress={ .78f },modifier=Modifier.fillMaxWidth())
                }
                Area.ALARMS -> {
                    Text(stringResource(alarm.title), style = MaterialTheme.typography.titleLarge)
                    if (alarm == AlarmSample.BASAL) {
                        tk.glucodata.ui.journal.PenIllustration(dose = "", height = 88.dp)
                    } else if (alarm == AlarmSample.MEDICATION) {
                        tk.glucodata.ui.journal.TabletIllustration(height = 88.dp)
                    }
                    Surface(color=colors.primary,contentColor=colors.onPrimary,shape=RoundedCornerShape(skin.radius(20.dp, options.corners))) {
                        Text(stringResource(R.string.basal_snooze_minutes, 15), Modifier.padding(horizontal=16.dp,vertical=4.dp))
                    }
                }
                Area.HERO -> GlucoseStylePreview(skin, model, options, sampleMg, rate)
                Area.WIDGETS -> WidgetStylePreview(skin, options.amoled && LocalBaseDark.current)
                Area.APP -> {
                    val checked = remember { androidx.compose.runtime.mutableStateOf(true) }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        tk.glucodata.ui.components.IconTile(Symbols.PaletteFilled, colors.primary)
                        Spacer(Modifier.width(12.dp))
                        Text(skin.label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        tk.glucodata.ui.components.StyledSwitch(checked.value, { checked.value = it })
                    }
                }
            }
        }
    }
}
