package tk.glucodata.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import tk.glucodata.ui.designsystem.LocalSkin
import tk.glucodata.ui.designsystem.Skin
import tk.glucodata.ui.designsystem.effectControls
import tk.glucodata.ui.designsystem.radius

/** A status outline can become thicker, but its colour and minimum width convey state. */
@Composable
internal fun StyledSettingsCard(
    modifier: Modifier = Modifier,
    colors: CardColors,
    radius: Dp? = null,
    border: BorderStroke? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val controls = effectControls()
    val skin = LocalSkin.current
    val corners = if (radius != null) skin.radius(radius, controls.corners) else {
        val medium = when (skin) {
            Skin.MINIMAL -> 6.dp
            Skin.EXPRESSIVE -> 24.dp
            else -> 12.dp
        }
        medium * (controls.corners / 100f)
    }
    val outline = if (border == null) settingsCardBorder() else
        BorderStroke(maxOf(border.width, controls.settingsBorderDp.dp), border.brush)
    Card(
        modifier = modifier,
        colors = colors,
        shape = RoundedCornerShape(corners),
        border = outline,
        elevation = CardDefaults.cardElevation(defaultElevation = settingsCardShadow()),
        content = content
    )
}
