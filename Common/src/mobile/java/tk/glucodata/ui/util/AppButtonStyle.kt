package tk.glucodata.ui.util

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import tk.glucodata.ui.designsystem.effectControls
import androidx.compose.ui.graphics.Color

/** Shared pill silhouette for actions and choices, including their pressed state. */
internal val AppButtonShape get() = RoundedCornerShape(tk.glucodata.ui.designsystem.Design.controls.buttons)

@Composable
internal fun appButtonShapes() = with(effectControls()) {
    val outline = RoundedCornerShape(buttons)
    ButtonDefaults.shapes(shape = outline, pressedShape = outline)
}

@Composable
internal fun appIconButtonShapes() = actionIconShapes(matchButton = true)

@Composable
internal fun actionIconShapes(matchButton: Boolean = false) = with(effectControls()) {
    when {
        actionCorners >= 0 -> IconButtonDefaults.shapes(
            shape = RoundedCornerShape(actionCorners),
            pressedShape = RoundedCornerShape(actionPressed)
        )
        matchButton -> IconButtonDefaults.shapes(
            shape = RoundedCornerShape(buttons), pressedShape = RoundedCornerShape(buttons)
        )
        else -> IconButtonDefaults.shapes()
    }
}

@Composable
internal fun appFilterChipShapes() = FilterChipDefaults.shapes(
    shape = AppButtonShape,
    selectedShape = AppButtonShape,
    pressedShape = AppButtonShape
)

/** Pair each selection background with its matching text and icon colors. */
@Composable
internal fun appFilterChipColors() = FilterChipDefaults.filterChipColors(
    containerColor = Color.Transparent,
    labelColor = MaterialTheme.colorScheme.onSurface,
    iconColor = MaterialTheme.colorScheme.onSurface,
    selectedContainerColor = MaterialTheme.colorScheme.primary,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
    selectedTrailingIconColor = MaterialTheme.colorScheme.onPrimary
)
