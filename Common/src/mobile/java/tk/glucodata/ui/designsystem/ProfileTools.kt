package tk.glucodata.ui.designsystem

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import tk.glucodata.R
import tk.glucodata.FontCatalog
import tk.glucodata.ui.ThemeMode

internal fun AppearanceProfile.resetArea(area: Area): AppearanceProfile {
    val o = controls
    val defaults = Controls()
    val remaining = styles - area
    return when (area) {
        Area.APP -> AppearanceProfile(ThemeMode.SYSTEM, FontCatalog.Family.IBM_PLEX, false,
            styles = remaining, controls = defaults.copy(
                glucoseRadius = o.glucoseRadius, sensorRadius = o.sensorRadius,
                readingSize = o.readingSize, readingFont = o.readingFont, readingBold = o.readingBold,
                navLabels = o.navLabels, navIconDp = o.navIconDp, selectedLabelOnly = o.selectedLabelOnly))
        Area.NAV -> copy(styles = remaining, controls = o.copy(navLabels = defaults.navLabels,
            navIconDp = defaults.navIconDp, selectedLabelOnly = defaults.selectedLabelOnly))
        Area.HERO -> copy(styles = remaining, controls = o.copy(glucoseRadius = defaults.glucoseRadius,
            readingSize = defaults.readingSize, readingFont = defaults.readingFont, readingBold = defaults.readingBold))
        Area.BARS -> copy(styles = remaining, controls = o.copy(sensorRadius = defaults.sensorRadius))
        else -> copy(styles = remaining)
    }
}

@Composable
internal fun AreaTools(area: Area, labels: Array<String>, profile: AppearanceProfile, change: (AppearanceProfile) -> Unit) {
    var menu by remember(area) { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.design_copy_skin))
        }
        StyledDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            for (source in Area.entries) {
                val style = profile.styles[source] ?: profile.styles[Area.APP] ?: Skin.CLASSIC
                if (source == area || (area == Area.ALARMS && style in listOf(Skin.OCEAN, Skin.CORAL))) continue
                DropdownMenuItem(text = { Text(labels[source.ordinal] + " · " + style.label) }, onClick = {
                    change(profile.copy(styles = profile.styles + (area to style)))
                    menu = false
                })
            }
        }
    }
    val reset = profile.resetArea(area)
    TextButton(onClick = { change(reset) }, enabled = reset != profile) {
        Text(stringResource(R.string.design_reset_section, labels[area.ordinal]))
    }
}

private val searchGroups = mapOf(
    R.string.design_text_layout to listOf(R.string.design_text_size, R.string.design_heading_size, R.string.design_bold, R.string.design_padding),
    R.string.design_geometry to listOf(R.string.design_corners, R.string.design_buttons, R.string.design_switch_corners,
        R.string.design_tile_size, R.string.design_settings_border, R.string.design_settings_shadow,
        R.string.design_content_shadow, R.string.design_content_border, R.string.design_switch, R.string.design_off_mark),
    R.string.design_fab to listOf(R.string.design_fab_scale, R.string.design_fab_spin),
    R.string.design_toolbar to listOf(R.string.design_bar_size, R.string.design_bar_bold, R.string.design_bar_solid,
        R.string.design_bar_divider, R.string.design_action_radius, R.string.design_action_pressed),
    R.string.design_surfaces to listOf(R.string.design_dialog_radius, R.string.design_sheet_radius, R.string.design_menu_radius, R.string.design_field_radius),
    R.string.design_inputs to listOf(R.string.design_slider_height, R.string.design_choice_size),
    R.string.design_icon_motion to listOf(R.string.design_icon_speed, R.string.design_icon_pulse),
    R.string.design_motion to listOf(R.string.design_speed, R.string.design_reduce_motion),
    R.string.haptics to listOf(R.string.tile_feedback, R.string.navigation_feedback, R.string.chart_feedback)
)

private data class SearchEntry(val title: String, val area: Area, val group: Int, val terms: List<String>)

private fun searchIndex(resources: android.content.res.Resources, labels: Array<String>): List<SearchEntry> = buildList {
    for (area in Area.entries) {
        val extra = when (area) {
            Area.APP -> listOf(R.string.design_mode,R.string.design_accent,R.string.design_black,R.string.design_style,R.string.app_font_title,R.string.compact_lists)
            Area.CHART -> listOf(R.string.design_simulate, R.string.design_sim_trend)
            Area.HERO -> listOf(R.string.design_simulate,R.string.design_reading_font,R.string.design_reading_size,R.string.design_reading_bold,R.string.design_custom_radius,R.string.design_trend)
            Area.BARS -> listOf(R.string.design_custom_radius,R.string.design_base_radius)
            Area.NAV -> listOf(R.string.design_nav_labels,R.string.design_nav_size,R.string.design_active_label)
            else -> emptyList()
        }
        add(SearchEntry(labels[area.ordinal],area,0,extra.map { resources.getString(it) }))
    }
    for ((id,children) in searchGroups) {
        add(SearchEntry(resources.getString(id),Area.APP,id,children.map { resources.getString(it) }))
    }
}

@Composable
internal fun ProfileSearch(labels: Array<String>, select: (Area, Int) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    OutlinedTextField(value = input, onValueChange = { input = it }, singleLine = true,
        label = { Text(stringResource(R.string.design_search)) }, modifier = Modifier.fillMaxWidth(),
        trailingIcon = { if (input.isNotEmpty()) TextButton(onClick = { input = "" }) { Text("×") } })
    val term = input.trim()
    if (term.isEmpty()) return
    val resources = androidx.compose.ui.platform.LocalContext.current.resources
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val index = remember(resources, configuration, labels.toList()) {
        searchIndex(resources, labels)
    }
    val hits = remember(index,term) {
        index.mapNotNull { entry ->
            val match = entry.terms.firstOrNull { it.contains(term,true) }
            when {
                entry.title.contains(term,true) -> Triple(entry.title, entry.area, entry.group)
                match != null -> Triple(entry.title + " · " + match.substringBefore('%').trimEnd(' ', '·'),entry.area,entry.group)
                else -> null
            }
        }
    }
    if (hits.isEmpty()) Text(stringResource(R.string.design_no_matches))
    for ((label,area,id) in hits) TextButton(onClick = {
        focus.clearFocus()
        input = ""
        select(area,id)
    }) { Text(label) }
}

@Composable
internal fun ContrastNotice() {
    val c = MaterialTheme.colorScheme
    val ratio = minOf(contrastRatio(c.onSurface, c.surface), contrastRatio(c.onPrimary, c.primary),
        contrastRatio(c.onPrimaryContainer, c.primaryContainer.compositeOver(c.surface)),
        contrastRatio(c.onSurface, c.surfaceContainerHigh.compositeOver(c.surface)))
    if (ratio < 4.5f) Text(stringResource(R.string.design_contrast_warning, ratio),
        color = c.error, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun SearchableGroup(target: Int, clear: () -> Unit, label: Int, content: @Composable () -> Unit) {
    if (target == 0) OptionsGroup(label, content)
    else if (target == label) {
        TextButton(onClick = clear) { Text(stringResource(R.string.design_all_options)) }
        Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
        content()
    }
}
