package tk.glucodata.ui

import androidx.compose.runtime.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import tk.glucodata.settings.observeChanges
import tk.glucodata.ui.components.SettingsSwitchItem

internal val LocalCompactLists = staticCompositionLocalOf { false }
internal val LocalTileFeedback = staticCompositionLocalOf { true }

@Composable
internal fun listSpacing(normal: Dp, compact: Dp): Dp =
    if (LocalCompactLists.current) compact else normal

@Composable
internal fun phoneUiFlag(key: String, default: Boolean): Boolean {
    val context = LocalContext.current
    val prefs = context.getSharedPreferences(context.packageName + "_preferences", 0)
    var state by remember(prefs, key) { mutableStateOf(prefs.getBoolean(key, default)) }
    DisposableEffect(prefs, key) {
        val stop = prefs.observeChanges(key) { state = prefs.getBoolean(key, default) }
        onDispose(stop)
    }
    return state
}

@Composable
internal fun PhoneUiSwitch(key: String, default: Boolean, label: Int, icon: ImageVector? = null, iconTint: Color? = null) {
    val context = LocalContext.current
    SettingsSwitchItem(title = stringResource(label), checked = phoneUiFlag(key, default),
        icon = icon,
        iconTint = iconTint,
        searchAnchor = SettingsSearchAnchors.forRow(label),
        onCheckedChange = { context.getSharedPreferences(context.packageName + "_preferences", 0)
            .edit().putBoolean(key, it).apply() })
}
