package tk.glucodata.ui

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalView

// Use the device's touch feedback mapping, including the user's system settings.
// No special vibration primitives or alarm audio attributes are required.
internal fun View.playUiTick(effect: Int = HapticFeedbackConstants.VIRTUAL_KEY): Boolean {
    if (!isAttachedToWindow || !isHapticFeedbackEnabled) return false
    if (performHapticFeedback(effect)) return true
    return effect != HapticFeedbackConstants.VIRTUAL_KEY &&
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
}

class NavigationTick internal constructor(private val view: View, private val enabled: () -> Boolean) {
    fun play() {
        if (enabled()) view.playUiTick(HapticFeedbackConstants.CONTEXT_CLICK)
    }

    fun playLight() {
        if (enabled()) view.playUiTick(HapticFeedbackConstants.CLOCK_TICK)
    }
}

@Composable
fun rememberNavigationTick(): NavigationTick {
    val view = LocalView.current
    val enabled = rememberUpdatedState(phoneUiFlag("navigation_feedback", true))
    return remember(view) { NavigationTick(view) { enabled.value } }
}
