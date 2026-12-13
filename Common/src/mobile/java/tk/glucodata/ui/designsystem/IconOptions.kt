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
    if (options.iconMotion != 0) {
        ProfileSlider(R.string.design_icon_speed, options.iconSpeed, iconSpeedRange.last, "%", iconSpeedRange.first) {
            change(options.copy(iconSpeed = it))
        }
        Text(stringResource(R.string.design_icon_try), style = MaterialTheme.typography.bodyMedium)
    }
    CompositionLocalProvider(LocalPreviewControls provides options) {
        IconSamples()
    }
}

// Load only the visible page of the Material Symbols catalog.
@Composable
private fun IconSamples() {
    val pageSize = 12
    val pages = (symbolCount + pageSize - 1) / pageSize
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    val start = page * pageSize
    val end = minOf(start + pageSize, symbolCount)
    for (row in start until end step 4) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            for (index in row until minOf(row + 4, end)) key(index) {
                val icon = sampleSymbol(index)
                var plays by remember { mutableIntStateOf(0) }
                IconButton(onClick = { plays++ }) {
                    IconTile(icon, MaterialTheme.colorScheme.primary,
                        contentDescription = icon.name.removeSuffix("Filled"), motionTrigger = plays)
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        IconButton(onClick = { page-- }, enabled = page > 0) {
            tk.glucodata.ui.components.AppIcon(Symbols.ArrowBackFilled, stringResource(R.string.design_icons_previous))
        }
        Text("${start + 1}–$end / $symbolCount", style = MaterialTheme.typography.labelLarge)
        IconButton(onClick = { page++ }, enabled = page + 1 < pages) {
            tk.glucodata.ui.components.AppIcon(Symbols.ArrowForwardFilled, stringResource(R.string.design_icons_next))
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
