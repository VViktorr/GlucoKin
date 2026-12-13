@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package tk.glucodata.ui.designsystem

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import tk.glucodata.ui.components.AppIcon as Icon
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import tk.glucodata.R
import tk.glucodata.ui.components.StyledRadioButton
import tk.glucodata.ui.symbols.Symbols

internal data class FabColors(val background: Color, val ink: Color, val openBackground: Color, val openInk: Color)

@Composable
internal fun fabColors(options: Controls = effectControls(), secondaryDefault: Boolean = false): FabColors {
    val c = MaterialTheme.colorScheme
    return when (if (secondaryDefault && options.fabTone == 0) 2 else options.fabTone) {
        1 -> FabColors(c.primary, c.onPrimary, c.primaryContainer, c.onPrimaryContainer)
        2 -> FabColors(c.secondaryContainer, c.onSecondaryContainer, c.secondary, c.onSecondary)
        3 -> FabColors(c.tertiaryContainer, c.onTertiaryContainer, c.tertiary, c.onTertiary)
        else -> FabColors(c.primaryContainer, c.onPrimaryContainer, c.primary, c.onPrimary)
    }
}

@Composable
internal fun Modifier.fabIconScale(): Modifier {
    val factor = effectControls().fabScale / 100f
    return if (factor == 1f) this else graphicsLayer { scaleX = factor; scaleY = factor }
}

internal fun Modifier.journalFabMotion(options: Controls, progress: () -> Float) = graphicsLayer {
    scaleX = options.fabScale / 100f
    scaleY = scaleX
    rotationZ = if (options.fabSpin && options.iconMotion != 0) 90f * progress() else 0f
}

@Composable
internal fun FabOptions(options: Controls, change: (Controls) -> Unit) {
    val tones = listOf(R.string.design_fab_default, R.string.design_fab_bold,
        R.string.design_fab_soft, R.string.design_fab_alt)
    Column(Modifier.selectableGroup()) {
        tones.forEachIndexed { index, label ->
            val selected = index == options.fabTone
            Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) {
                change(options.copy(fabTone = index))
            }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                StyledRadioButton(selected, null)
                Text(stringResource(label), Modifier.padding(start = 12.dp))
            }
        }
    }
    ProfileSlider(R.string.design_fab_scale, options.fabScale, 120, "%", 80) {
        change(options.copy(fabScale = it))
    }
    ProfileToggle(R.string.design_fab_spin, options.fabSpin && options.iconMotion != 0,
        options.checkmark, enabled = options.iconMotion != 0) { change(options.copy(fabSpin = it)) }
    val fab = fabColors(options)
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
        ToggleFloatingActionButton(checked = open, onCheckedChange = { open = it },
            containerColor = ToggleFloatingActionButtonDefaults.containerColor(
                initialColor = fab.background, finalColor = fab.openBackground)
        ) {
            val icon by remember { derivedStateOf { if (checkedProgress > .5f) Symbols.CloseFilled else Symbols.AddFilled } }
            Icon(icon, stringResource(if (open) R.string.close else R.string.additem),
                Modifier.journalFabMotion(options) { checkedProgress }.animateIcon(
                    checkedProgress = { checkedProgress },
                    color = ToggleFloatingActionButtonDefaults.iconColor(
                        initialColor = fab.ink, finalColor = fab.openInk)
                ))
        }
    }
}
