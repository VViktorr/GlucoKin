package tk.glucodata.ui.designsystem

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.stringResource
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
        tk.glucodata.ui.components.SettingsItem(title = stringResource(R.string.design_copy_skin),
            icon = tk.glucodata.ui.symbols.Symbols.ContentCopyFilled, onClick = { menu = true })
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

@Composable
internal fun ContrastNotice() {
    val c = MaterialTheme.colorScheme
    val ratio = minOf(contrastRatio(c.onSurface, c.surface), contrastRatio(c.onPrimary, c.primary),
        contrastRatio(c.onPrimaryContainer, c.primaryContainer.compositeOver(c.surface)),
        contrastRatio(c.onSurface, c.surfaceContainerHigh.compositeOver(c.surface)))
    if (ratio < 4.5f) Text(stringResource(R.string.design_contrast_warning, ratio),
        color = c.error, style = MaterialTheme.typography.bodyMedium)
}
