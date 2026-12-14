package tk.glucodata.ui.designsystem

import androidx.compose.animation.core.Spring
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.shape.RoundedCornerShape

@Composable
internal fun effectControls() = LocalPreviewControls.current ?: Design.controls

@Composable
internal fun contentShadow() = effectControls().settingsShadowDp.dp

// A spring's natural frequency is proportional to the square root of its stiffness.
@Composable
internal fun controlStiffness(base: Float = Spring.StiffnessMedium): Float {
    val speed = effectControls().animationSpeed / 100f
    return base * speed * speed
}

// Preserve diagonal pairs on stats cards and use the draft during preview.
@Composable
internal fun profileCardShape(primary: Dp, secondary: Dp = primary): RoundedCornerShape {
    val skin = LocalSkin.current
    val scale = effectControls().corners
    val a = skin.radius(primary, scale)
    val b = skin.radius(secondary, scale)
    return RoundedCornerShape(topStart = a, topEnd = b, bottomStart = b, bottomEnd = a)
}

@Composable
internal fun profileFieldShape(original: Dp): RoundedCornerShape {
    return profileCardShape(original)
}
