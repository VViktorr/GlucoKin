package tk.glucodata.ui.components

import tk.glucodata.ui.designsystem.controlStiffness
import tk.glucodata.ui.designsystem.effectControls
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.indication
import androidx.compose.material3.ripple
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SwitchColors
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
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
    showCheckmark: Boolean = tk.glucodata.ui.designsystem.effectControls().checkmark,
    showOffMark: Boolean = tk.glucodata.ui.designsystem.effectControls().offMark,
    cornerPercent: Int = tk.glucodata.ui.designsystem.effectControls().switchCorners
) {
    val colors = SwitchDefaults.colors(
        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
        checkedIconColor = MaterialTheme.colorScheme.primary
    )
    val mark: (@Composable () -> Unit)? = if ((checked && showCheckmark) || (!checked && showOffMark)) {
        {
            val symbol = if (checked) Symbols.CheckFilled else Symbols.CloseFilled
            val tint = when {
                checked && enabled -> colors.checkedIconColor
                checked -> colors.disabledCheckedIconColor
                enabled -> colors.uncheckedIconColor
                else -> colors.disabledUncheckedIconColor
            }
            // Animate the mark on state changes without a separate tap listener.
            Icon(
                imageVector = symbol,
                contentDescription = null,
                modifier = Modifier.size(SwitchDefaults.IconSize)
                    .iconMotion(symbol.name, checked, tint),
                tint = tint
            )
        }
    } else null
    val controls = effectControls()
    val scale = controls.switchPercent / 100f
    // Keep the original hit area when shrinking and reserve room for larger tracks.
    val extra = (scale - 1f).coerceAtLeast(0f)
    val sized = if (scale == 1f) modifier else modifier
        .padding(horizontal = 26.dp * extra, vertical = if (onCheckedChange == null) 16.dp * extra else 0.dp)
        .scaleDrawing(scale, scale)
    if (cornerPercent == 50 && controls.animationSpeed == 100) {
        Switch(checked = checked, onCheckedChange = onCheckedChange, modifier = sized,
            enabled = enabled, interactionSource = interactionSource, colors = colors, thumbContent = mark)
    } else {
        ShapedSwitch(checked, onCheckedChange, sized, enabled, interactionSource, colors, cornerPercent, mark)
    }
}

@Composable
private fun ShapedSwitch(
    checked: Boolean,
    onChange: ((Boolean) -> Unit)?,
    modifier: Modifier,
    enabled: Boolean,
    source: MutableInteractionSource?,
    colors: SwitchColors,
    corners: Int,
    mark: (@Composable () -> Unit)?
) {
    val interactions = source ?: remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    // Rows with their own toggle keep sole ownership of the action and accessibility role.
    val input = if (onChange == null) modifier else modifier
        .toggleable(value = checked, interactionSource = interactions, indication = null,
            enabled = enabled, role = Role.Switch, onValueChange = onChange)
        .heightIn(min = 48.dp)
    val shape = RoundedCornerShape(corners.coerceIn(0, 50))
    val stiffness = controlStiffness()
    val track by animateColorAsState(when {
        checked && enabled -> colors.checkedTrackColor
        checked -> colors.disabledCheckedTrackColor
        enabled -> colors.uncheckedTrackColor
        else -> colors.disabledUncheckedTrackColor
    }, animationSpec = androidx.compose.animation.core.spring(stiffness = stiffness), label = "SwitchTrack")
    val thumb by animateColorAsState(when {
        checked && enabled -> colors.checkedThumbColor
        checked -> colors.disabledCheckedThumbColor
        enabled -> colors.uncheckedThumbColor
        else -> colors.disabledUncheckedThumbColor
    }, animationSpec = androidx.compose.animation.core.spring(stiffness = stiffness), label = "SwitchThumb")
    val outline = when {
        checked && enabled -> colors.checkedBorderColor
        checked -> colors.disabledCheckedBorderColor
        enabled -> colors.uncheckedBorderColor
        else -> colors.disabledUncheckedBorderColor
    }
    val diameter by animateDpAsState(when {
        pressed && enabled -> 28.dp
        checked || mark != null -> 24.dp
        else -> 16.dp
    }, animationSpec = androidx.compose.animation.core.spring(stiffness = stiffness), label = "SwitchSize")
    val travel by animateDpAsState(if (checked) 20.dp else 0.dp, animationSpec = androidx.compose.animation.core.spring(stiffness = stiffness), label = "SwitchPosition")
    Box(input, contentAlignment = Alignment.Center) {
        Box(Modifier.size(52.dp, 32.dp).background(track, shape).border(2.dp, outline, shape),
            contentAlignment = Alignment.CenterStart) {
            Box(Modifier.offset(x = 16.dp + travel.coerceIn(0.dp, 20.dp) - diameter / 2f)
                .size(diameter)
                .then(if (enabled && (onChange != null || source != null)) Modifier.indication(interactions,
                    ripple(bounded = false, radius = 20.dp)) else Modifier)
                .background(thumb, shape), contentAlignment = Alignment.Center) {
                mark?.invoke()
            }
        }
    }
}
