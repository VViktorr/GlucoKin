package tk.glucodata.ui.designsystem

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import tk.glucodata.FontCatalog
import tk.glucodata.R
import tk.glucodata.composeFamily
import tk.glucodata.ui.ThemeMode
import tk.glucodata.ui.components.StyledSwitch

@Composable
internal fun ProfileToggle(label: Int, checked: Boolean, mark: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f).padding(end = 8.dp))
        StyledSwitch(checked, null, enabled = enabled, showCheckmark = mark)
    }
}

@Composable
internal fun ProfileSlider(label: Int, value: Int, max: Int, suffix: String, change: (Int) -> Unit) {
    Text(stringResource(label) + " · " + value + suffix)
    Slider(value.toFloat(), { change(it.roundToInt()) }, valueRange = 0f..max.toFloat())
}

@Composable
internal fun DisplayOptions(profile: AppearanceProfile, update: (AppearanceProfile) -> Unit) {
    val context = LocalContext.current
    val options = profile.controls
    val modes = mapOf(ThemeMode.SYSTEM to R.string.theme_system, ThemeMode.LIGHT to R.string.theme_light,
        ThemeMode.DARK to R.string.theme_dark)
    var modeMenu by remember { mutableStateOf(false) }
    var fonts by remember { mutableStateOf(false) }
    Text(stringResource(R.string.design_mode), style = MaterialTheme.typography.titleMedium)
    Box {
        OutlinedButton({ modeMenu = true }, Modifier.fillMaxWidth()) {
            Text(stringResource(modes.getValue(profile.mode)) + " ▾")
        }
        DropdownMenu(modeMenu, { modeMenu = false }) {
            modes.forEach { (mode, label) ->
                DropdownMenuItem(text = { Text(stringResource(label)) },
                    onClick = { update(profile.copy(mode = mode)); modeMenu = false })
            }
        }
    }
    ProfileToggle(R.string.design_black, profile.mode != ThemeMode.LIGHT && options.amoled,
        options.checkmark, profile.mode != ThemeMode.LIGHT) {
        update(profile.copy(controls = options.copy(amoled = it)))
    }
    Text(stringResource(R.string.app_font_title), style = MaterialTheme.typography.titleMedium)
    Box {
        OutlinedButton({ fonts = true }, Modifier.fillMaxWidth()) {
            Text(profile.font.displayName(context) + " ▾", fontFamily = profile.font.composeFamily(context))
        }
        DropdownMenu(fonts, { fonts = false }) {
            FontCatalog.Family.values().forEach { family ->
                DropdownMenuItem(text = { Text(family.displayName(context), fontFamily = family.composeFamily(context)) },
                    onClick = { update(profile.copy(font = family)); fonts = false })
            }
        }
    }
    ProfileToggle(R.string.compact_lists, profile.compact, options.checkmark) { update(profile.copy(compact = it)) }
}

@Composable
internal fun ShapeOptions(options: Controls, change: (Controls) -> Unit) {
    Text(stringResource(R.string.design_geometry), style = MaterialTheme.typography.titleMedium)
    ProfileSlider(R.string.design_corners, options.corners, 150, "%") { change(options.copy(corners = it)) }
    ProfileSlider(R.string.design_buttons, options.buttons, 50, "%") { change(options.copy(buttons = it)) }
    ProfileToggle(R.string.design_switch, options.checkmark, options.checkmark) { change(options.copy(checkmark = it)) }
    Surface(shape = RoundedCornerShape(options.buttons), color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary) {
        Text(stringResource(R.string.design_sample), Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
    }
}
