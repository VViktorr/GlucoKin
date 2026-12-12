package tk.glucodata.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import tk.glucodata.ui.symbols.Symbols

/**
 * M3 Expressive styled Switch with checkmark icon when checked.
 * Use this everywhere instead of the regular Switch() for consistent styling.
 *
 * @param interactionSource Pass the one of a row that toggles this switch, so pressing the row
 * shows on the switch.
 */
@Composable
fun StyledSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    showCheckmark: Boolean = tk.glucodata.ui.designsystem.Design.controls.checkmark,
    showOffMark: Boolean = tk.glucodata.ui.designsystem.Design.controls.offMark
) {
    val colors = SwitchDefaults.colors(
        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
        checkedIconColor = MaterialTheme.colorScheme.primary
    )
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        interactionSource = interactionSource,
        colors = colors,
        thumbContent = if ((checked && showCheckmark) || (!checked && showOffMark)) {
            {
                Icon(
                    imageVector = if (checked) Symbols.CheckFilled else Symbols.CloseFilled,
                    contentDescription = null,
                    modifier = Modifier.size(SwitchDefaults.IconSize),
                    tint = when {
                        checked && enabled -> colors.checkedIconColor
                        checked -> colors.disabledCheckedIconColor
                        enabled -> colors.uncheckedIconColor
                        else -> colors.disabledUncheckedIconColor
                    }
                )
            }
        } else null
    )
}
