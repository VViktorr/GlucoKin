@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package tk.glucodata.ui.theme

import androidx.compose.runtime.*
import tk.glucodata.settings.observeChanges
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Typography
import tk.glucodata.R
import tk.glucodata.FontCatalog
import tk.glucodata.rememberAppFont
import tk.glucodata.composeFamily
import androidx.compose.ui.platform.LocalContext

// Same IBM Plex Sans Variable the phone UI uses (shared res/font).
// Condensed width for data-dense watch layouts, mirroring the phone's
// DisplayLarge configuration in src/mobile Type.kt.
private fun plexFont(weight: Int, width: Float) = Font(
    R.font.ibm_plex_sans_var,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(
        FontVariation.weight(weight),
        FontVariation.width(width),
    ),
)

val PlexRegular = FontFamily(plexFont(400, 90f))
val PlexMedium = FontFamily(plexFont(500, 90f))
val PlexDataCondensed = FontFamily(plexFont(500, 85f))

// Phone-derived dark indigo system. Glucose state colors remain data colors and
// are never substituted with theme accents.
private val WearColors = ColorScheme().copy(
    primary = Color(0xFF90CAF9),
    onPrimary = Color(0xFF002F4F),
    primaryContainer = Color(0xFF174F70),
    onPrimaryContainer = Color(0xFFCBE6FF),
    secondary = Color(0xFF81D4FA),
    onSecondary = Color(0xFF003547),
    secondaryContainer = Color(0xFF164D60),
    onSecondaryContainer = Color(0xFFC4EAFF),
    tertiary = Color(0xFFCE93D8),
    onTertiary = Color(0xFF45204D),
    background = Color(0xFF121212),
    onBackground = Color.White,
    onSurface = Color.White,
    onSurfaceVariant = Color(0xFFC7C7C7),
    surfaceContainer = Color(0xFF1E1E1E),
    surfaceContainerLow = Color(0xFF181818),
    surfaceContainerHigh = Color(0xFF292929),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

private fun wearTypography(family: FontFamily? = null): Typography {
    val base = Typography()
    return base.copy(
        displayLarge = base.displayLarge.copy(fontFamily = family ?: PlexDataCondensed),
        displayMedium = base.displayMedium.copy(fontFamily = family ?: PlexDataCondensed),
        displaySmall = base.displaySmall.copy(fontFamily = family ?: PlexDataCondensed),
        titleLarge = base.titleLarge.copy(fontFamily = family ?: PlexMedium),
        titleMedium = base.titleMedium.copy(fontFamily = family ?: PlexMedium),
        titleSmall = base.titleSmall.copy(fontFamily = family ?: PlexMedium),
        bodyLarge = base.bodyLarge.copy(fontFamily = family ?: PlexRegular),
        bodyMedium = base.bodyMedium.copy(fontFamily = family ?: PlexRegular),
        bodySmall = base.bodySmall.copy(fontFamily = family ?: PlexRegular),
        labelLarge = base.labelLarge.copy(fontFamily = family ?: PlexMedium),
        labelMedium = base.labelMedium.copy(fontFamily = family ?: PlexMedium),
        labelSmall = base.labelSmall.copy(fontFamily = family ?: PlexMedium),
    )
}

internal enum class WatchAccent(val title: Int) {
    BLUE(R.string.watch_accent_blue), MINT(R.string.watch_accent_mint), VIOLET(R.string.watch_accent_violet)
}

internal fun watchAppearance(context: android.content.Context) =
    context.getSharedPreferences("watch_appearance", android.content.Context.MODE_PRIVATE)

@Composable
internal fun watchDisplayFlag(key: String, default: Boolean): Boolean {
    val prefs = watchAppearance(LocalContext.current)
    var value by remember(prefs, key) { mutableStateOf(prefs.getBoolean(key, default)) }
    DisposableEffect(prefs, key) {
        val stop = prefs.observeChanges(key) { value = prefs.getBoolean(key, default) }
        onDispose(stop)
    }
    return value
}

@Composable
internal fun watchAccent(): WatchAccent {
    val prefs = watchAppearance(LocalContext.current)
    fun read() = WatchAccent.entries.firstOrNull { it.name == prefs.getString("accent", null) } ?: WatchAccent.BLUE
    var accent by remember(prefs) { mutableStateOf(read()) }
    DisposableEffect(prefs) {
        val stop = prefs.observeChanges("accent") { accent = read() }
        onDispose(stop)
    }
    return accent
}

@Composable
fun WearJugglucoTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = when (watchAccent()) {
            WatchAccent.BLUE -> WearColors
            WatchAccent.MINT -> WearColors.copy(primary = Color(0xFFA0EBD1), onPrimary = Color(0xFF00382A),
                primaryContainer = Color(0xFF145540), onPrimaryContainer = Color(0xFFB7F9E0))
            WatchAccent.VIOLET -> WearColors.copy(primary = Color(0xFFD8B9FF), onPrimary = Color(0xFF37135C),
                primaryContainer = Color(0xFF533471), onPrimaryContainer = Color(0xFFEFDAFF))
        },
        typography = rememberAppFont().let { wearTypography(if (it == FontCatalog.Family.IBM_PLEX) null else it.composeFamily(LocalContext.current)) },
        content = content,
    )
}
