package tk.glucodata.ui.designsystem

import androidx.compose.foundation.layout.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import tk.glucodata.R
import tk.glucodata.ui.components.IconTile
import tk.glucodata.ui.components.StyledRadioButton
import tk.glucodata.ui.symbols.Symbols

@Composable
internal fun IconOptions(options: Controls, change: (Controls) -> Unit) {
    val modes = listOf(R.string.design_icon_off, R.string.design_icon_pulse, R.string.design_icon_full)
    Column(Modifier.selectableGroup()) {
        modes.forEachIndexed { index, label ->
            val selected = index == options.iconMotion
            Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) {
                change(options.copy(iconMotion = index))
            }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                StyledRadioButton(selected, null)
                Text(stringResource(label), Modifier.padding(start = 12.dp))
            }
        }
    }
    if (options.iconMotion == 0) return
    ProfileSlider(R.string.design_icon_speed, options.iconSpeed, 200, "%", 50) {
        change(options.copy(iconSpeed = it))
    }
    Text(stringResource(R.string.design_icon_try), style = MaterialTheme.typography.bodyMedium)
    CompositionLocalProvider(LocalPreviewControls provides options) {
        var previewDark by remember { mutableStateOf(false) }
        val samples = listOf(
            Symbols.NotificationsActiveFilled to R.string.alarms,
            Symbols.VaccinesFilled to R.string.basal_title,
            Symbols.MedicationFilled to R.string.design_medication_icon,
            Symbols.BluetoothFilled to R.string.design_bluetooth_icon,
            Symbols.PaletteFilled to R.string.design_title,
            Symbols.SettingsFilled to R.string.settings,
            Symbols.LightModeFilled to R.string.design_mode
        )
        samples.chunked(3).forEach { group ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                group.forEach sample@{ (icon, label) ->
                    if (icon == Symbols.LightModeFilled) {
                        IconButton(onClick = { previewDark = !previewDark }) {
                            ModeIcon(previewDark, options, stringResource(label))
                        }
                        return@sample
                    }
                    var count by remember(icon) { mutableIntStateOf(0) }
                    IconButton(onClick = { count++ }) {
                        IconTile(icon, MaterialTheme.colorScheme.primary,
                            contentDescription = stringResource(label), motionTrigger = count)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ModeIcon(dark: Boolean, options: Controls, description: String? = null) {
    val modifier = Modifier.size(options.tileIconDp.dp)
    if (options.iconMotion == 0) {
        Icon(if (dark) Symbols.DarkModeFilled else Symbols.LightModeFilled, description, modifier)
        return
    }
    val phase by animateFloatAsState(if (dark) 1f else 0f,
        animationSpec = tween(48000 / options.iconSpeed), label = "LightDarkIcon")
    val detailed = options.iconMotion == 2
    Box(modifier, contentAlignment = Alignment.Center) {
        Icon(Symbols.LightModeFilled, if (dark) null else description, Modifier.fillMaxSize().graphicsLayer {
            alpha = 1f - phase
            rotationZ = if (detailed) 90f * phase else 0f
            scaleX = 1f - phase * .4f
            scaleY = scaleX
        })
        Icon(Symbols.DarkModeFilled, if (dark) description else null, Modifier.fillMaxSize().graphicsLayer {
            alpha = phase
            rotationZ = if (detailed) -60f * (1f - phase) else 0f
            scaleX = .6f + phase * .4f
            scaleY = scaleX
        })
    }
}
