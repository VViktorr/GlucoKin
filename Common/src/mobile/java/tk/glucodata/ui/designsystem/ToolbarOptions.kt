package tk.glucodata.ui.designsystem

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import tk.glucodata.ui.components.AppIcon as Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import tk.glucodata.R
import tk.glucodata.ui.symbols.Symbols
import tk.glucodata.ui.util.actionIconShapes

internal fun toolbarTitleStyle(base: TextStyle, options: Controls): TextStyle {
    val factor = options.barTitlePercent / 100f
    return base.copy(
        fontSize = if (base.fontSize == TextUnit.Unspecified) base.fontSize else base.fontSize * factor,
        lineHeight = if (base.lineHeight == TextUnit.Unspecified) base.lineHeight else base.lineHeight * factor,
        fontWeight = if (options.barBold || options.boldHeadings) FontWeight.Bold else base.fontWeight
    )
}

@Composable
internal fun ToolbarOptions(options: Controls, change: (Controls) -> Unit) {
    ProfileSlider(R.string.design_bar_size, options.barTitlePercent, 120, "%", 80) {
        change(options.copy(barTitlePercent = it))
    }
    ProfileToggle(R.string.design_bar_bold, options.barBold, options.checkmark) { change(options.copy(barBold = it)) }
    ProfileToggle(R.string.design_bar_solid, options.barSolid, options.checkmark) { change(options.copy(barSolid = it)) }
    ProfileToggle(R.string.design_bar_divider, options.barDivider, options.checkmark) { change(options.copy(barDivider = it)) }
    ProfileToggle(R.string.design_action_custom, options.actionCorners >= 0, options.checkmark) {
        change(options.copy(actionCorners = if (it) options.buttons else -1))
    }
    if (options.actionCorners >= 0) {
        ProfileSlider(R.string.design_action_radius, options.actionCorners, 50, "%") {
            change(options.copy(actionCorners = it))
        }
        ProfileSlider(R.string.design_action_pressed, options.actionPressed, 50, "%") {
            change(options.copy(actionPressed = it))
        }
    }
    CompositionLocalProvider(LocalPreviewControls provides options) {
        var alternate by remember { mutableStateOf(false) }
        Surface(color = if (options.barSolid) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Symbols.ArrowBackFilled, null)
                Text(stringResource(R.string.settings), Modifier.weight(1f).padding(horizontal = 12.dp),
                    style = toolbarTitleStyle(MaterialTheme.typography.titleLarge, options),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { alternate = !alternate }, shapes = actionIconShapes(),
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )) {
                    Icon(if (alternate) Symbols.PaletteFilled else Symbols.SettingsFilled,
                        stringResource(R.string.design_action_try))
                }
            }
        }
        if (options.barDivider) HorizontalDivider()
        Text(stringResource(R.string.design_action_try), style = MaterialTheme.typography.bodySmall)
    }
}
