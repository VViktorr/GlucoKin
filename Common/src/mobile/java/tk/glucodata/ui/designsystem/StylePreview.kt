package tk.glucodata.ui.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import tk.glucodata.ui.components.SettingsItem
import tk.glucodata.ui.journal.JournalMetricCard
import tk.glucodata.ui.symbols.Symbols
import tk.glucodata.data.journal.JournalEntryType
import tk.glucodata.R
import tk.glucodata.WidgetAppearance

// Illustrative data only. Never subscribe to a sensor or schedule an alarm from settings.
@Composable
internal fun StylePreview(area: Area, skin: Skin) {
    val colors = MaterialTheme.colorScheme
    val widget = area == Area.WIDGETS
    val primary = area == Area.HERO || area == Area.BARS
    val radius = when (area) {
        Area.WIDGETS -> WidgetAppearance.resolve(skin.name,"cornerRadiusDp",16).coerceIn(0,24).dp
        Area.ALARMS -> skin.radius(32.dp)
        Area.STATS -> skin.radius(20.dp)
        else -> skin.radius(16.dp)
    }
    val background = when {
        primary -> colors.primaryContainer
        widget -> colors.surfaceContainerHigh.copy(alpha = WidgetAppearance.resolve(skin.name,"opacity",92)/100f)
        area == Area.SETTINGS || area == Area.JOURNAL -> colors.background
        area == Area.NAV -> colors.surfaceContainer
        else -> colors.surfaceContainerHigh
    }
    Surface(color = background, contentColor = if (primary) colors.onPrimaryContainer else colors.onSurface,
        shape = RoundedCornerShape(radius), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(skin.spacing), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.design_sample), style = MaterialTheme.typography.labelMedium)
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
                Area.NAV -> Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                    listOf("▥","≡","↗","◉","⚙").forEachIndexed { index, symbol ->
                        Surface(shape=RoundedCornerShape(50),
                            color=if (index==2) colors.secondaryContainer else background,
                            contentColor=if (index==2) colors.onSecondaryContainer else colors.onSurface) {
                            Text(symbol,Modifier.padding(horizontal=7.dp,vertical=3.dp))
                        }
                    }
                }
                Area.CHART -> Canvas(Modifier.fillMaxWidth().height(52.dp)) {
                    val samples = listOf(.6f,.68f,.53f,.25f,.31f,.57f,.5f,.39f,.48f)
                    for (y in listOf(.2f,.8f)) drawLine(colors.outlineVariant,Offset(0f,size.height*y),
                        Offset(size.width,size.height*y),1.dp.toPx())
                    val step = size.width / samples.lastIndex
                    for (i in 1..samples.lastIndex) drawLine(colors.primary,
                        Offset((i-1)*step,samples[i-1]*size.height), Offset(i*step,samples[i]*size.height),
                        3.dp.toPx(),StrokeCap.Round)
                }
                Area.BARS, Area.SENSORS -> {
                    Text("Libre 2   ·   6 d  6 h",style=MaterialTheme.typography.titleMedium)
                    val ink = if (primary) colors.onPrimaryContainer else colors.primary
                    LinearProgressIndicator(progress={ 6.25f/14f },modifier=Modifier.fillMaxWidth(),
                        color=ink,trackColor=ink.copy(alpha=.18f))
                }
                Area.STATS -> {
                    Text("TIR   78%",style=MaterialTheme.typography.titleLarge)
                    LinearProgressIndicator(progress={ .78f },modifier=Modifier.fillMaxWidth())
                }
                Area.ALARMS -> {
                    Text(stringResource(R.string.design_alarm_sample),style=MaterialTheme.typography.titleLarge)
                    Surface(color=colors.primary,contentColor=colors.onPrimary,shape=RoundedCornerShape(skin.radius(20.dp))) {
                        Text("15 min",Modifier.padding(horizontal=16.dp,vertical=4.dp))
                    }
                }
                Area.HERO, Area.WIDGETS -> Text("124 → mg/dL",style=MaterialTheme.typography.titleLarge,
                    fontWeight=if (widget) FontWeight(WidgetAppearance.resolve(skin.name,"primaryFontWeight",400)) else null)
                Area.APP -> {
                    Text(skin.label,style=MaterialTheme.typography.titleLarge)
                    LinearProgressIndicator(progress={ .68f },modifier=Modifier.fillMaxWidth())
                }
            }
        }
    }
}
