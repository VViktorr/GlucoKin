package tk.glucodata.ui.designsystem

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import tk.glucodata.R
import tk.glucodata.ui.components.StableModalBottomSheet

@Composable
internal fun StyledDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val options = effectControls()
    if (options.customSurfaces) {
        DropdownMenu(expanded, onDismissRequest, modifier = modifier,
            shape = RoundedCornerShape(options.menuDp.dp), content = content)
    } else {
        DropdownMenu(expanded, onDismissRequest, modifier = modifier, content = content)
    }
}

private enum class SampleSurface { DIALOG, SHEET, MENU }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SurfaceOptions(options: Controls, change: (Controls) -> Unit) {
    ProfileToggle(R.string.design_surface_custom, options.customSurfaces, options.checkmark) {
        change(options.copy(customSurfaces = it))
    }
    if (!options.customSurfaces) return
    ProfileSlider(R.string.design_dialog_radius, options.dialogDp, 40, " dp") { change(options.copy(dialogDp = it)) }
    ProfileSlider(R.string.design_sheet_radius, options.sheetDp, 40, " dp") { change(options.copy(sheetDp = it)) }
    ProfileSlider(R.string.design_field_radius, options.fieldDp, 24, " dp") { change(options.copy(fieldDp = it)) }
    ProfileSlider(R.string.design_menu_radius, options.menuDp, 24, " dp") { change(options.copy(menuDp = it)) }

    var visible by remember { mutableStateOf<SampleSurface?>(null) }
    val close = { visible = null }
    CompositionLocalProvider(LocalPreviewControls provides options) {
        MaterialTheme(shapes = LocalSkin.current.shapes(options)) {
            OutlinedTextField(
                value = stringResource(R.string.design_sample), onValueChange = {},
                readOnly = true, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.design_field_radius)) }
            )
            OutlinedButton({ visible = SampleSurface.DIALOG }, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.design_try_dialog))
            }
            OutlinedButton({ visible = SampleSurface.SHEET }, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.design_try_sheet))
            }
            Box {
                OutlinedButton({ visible = SampleSurface.MENU }, Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.design_try_menu))
                }
                StyledDropdownMenu(visible == SampleSurface.MENU, close) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.design_sample)) }, onClick = close)
                    DropdownMenuItem(text = { Text(stringResource(android.R.string.cancel)) }, onClick = close)
                }
            }
            when (visible) {
                SampleSurface.DIALOG -> AlertDialog(
                    onDismissRequest = close,
                    title = { Text(stringResource(R.string.design_dialog_radius)) },
                    text = { Text(stringResource(R.string.design_sample)) },
                    confirmButton = { TextButton(close) { Text(stringResource(android.R.string.ok)) } }
                )
                SampleSurface.SHEET -> StableModalBottomSheet(onDismissRequest = close) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(stringResource(R.string.design_sheet_radius), style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.design_sample))
                        Button(close, Modifier.fillMaxWidth()) { Text(stringResource(android.R.string.ok)) }
                    }
                }
                else -> Unit
            }
        }
    }
}
