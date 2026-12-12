package tk.glucodata.ui.designsystem

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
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
internal fun ProfileSlider(label: Int, value: Int, max: Int, suffix: String, min: Int = 0, change: (Int) -> Unit) {
    Text(stringResource(label) + " · " + value + suffix)
    Slider(value.toFloat(), { change(it.roundToInt()) }, valueRange = min.toFloat()..max.toFloat())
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
    ProfileSlider(R.string.design_corners, options.corners, 150, "%") { change(options.copy(corners = it)) }
    ProfileSlider(R.string.design_buttons, options.buttons, 50, "%") { change(options.copy(buttons = it)) }
    ProfileSlider(R.string.design_switch_corners, options.switchCorners, 50, "%") {
        change(options.copy(switchCorners = it))
    }
    ProfileToggle(R.string.design_switch, options.checkmark, options.checkmark) { change(options.copy(checkmark = it)) }
    ProfileToggle(R.string.design_off_mark, options.offMark, options.checkmark) { change(options.copy(offMark = it)) }
    var sample by remember { mutableStateOf(true) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.design_switch_sample), Modifier.weight(1f))
        StyledSwitch(sample, { sample = it }, showCheckmark = options.checkmark,
            showOffMark = options.offMark, cornerPercent = options.switchCorners)
        StyledSwitch(false, null, enabled = false, showOffMark = options.offMark,
            cornerPercent = options.switchCorners)
    }
    ProfileSlider(R.string.design_tile_size, options.tileIconDp, 32, " dp", 18) {
        change(options.copy(tileIconDp = it))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        val symbols = tk.glucodata.ui.symbols.Symbols
        for (glyph in listOf(symbols.PaletteFilled, symbols.SettingsFilled, symbols.MedicationFilled)) {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    Icon(glyph, null, Modifier.size(options.tileIconDp.dp))
                }
            }
        }
    }
    Surface(shape = RoundedCornerShape(options.buttons), color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary) {
        Text(stringResource(R.string.design_sample), Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
    }
}

@Composable
internal fun OptionsGroup(label: Int, content: @Composable () -> Unit) {
    var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    OutlinedButton(onClick = { open = !open }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(label), Modifier.weight(1f))
        Text(if (open) "▴" else "▾")
    }
    if (open) content()
}

@Composable
internal fun TextAndLayout(profile: AppearanceProfile, skin: Skin, change: (Controls) -> Unit) {
    val options = profile.controls
    val type = skin.typography(profile.font, options)
    Surface(shape = RoundedCornerShape(skin.radius(16.dp, options.corners)),
        color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(skin.spacingFor(options))) {
            Text(stringResource(R.string.design_sample), style = type.titleMedium)
            Text(stringResource(R.string.design_example), style = type.bodyMedium)
        }
    }
    ProfileSlider(R.string.design_text_size, options.textPercent, 120, "%", 90) {
        change(options.copy(textPercent = it))
    }
    ProfileSlider(R.string.design_heading_size, options.headingPercent, 120, "%", 90) {
        change(options.copy(headingPercent = it))
    }
    ProfileToggle(R.string.design_bold, options.boldHeadings, options.checkmark) {
        change(options.copy(boldHeadings = it))
    }
    ProfileSlider(R.string.design_padding, options.paddingPercent, 125, "%", 75) {
        change(options.copy(paddingPercent = it))
    }
}

@Composable
internal fun MotionOptions(options: Controls, change: (Controls) -> Unit) {
    val labels = listOf(R.string.design_motion_skin, R.string.design_motion_standard, R.string.design_motion_expressive)
    labels.forEachIndexed { index, label ->
        Row(Modifier.fillMaxWidth().selectable(selected = options.motion == index, role = Role.RadioButton,
            onClick = { change(options.copy(motion = index)) }).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = options.motion == index, onClick = null)
            Text(stringResource(label), Modifier.padding(start = 12.dp))
        }
    }
}
