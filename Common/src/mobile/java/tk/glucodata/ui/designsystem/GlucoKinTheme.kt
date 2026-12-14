@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package tk.glucodata.ui.designsystem

import android.content.Context
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import tk.glucodata.Applic
import tk.glucodata.ui.*

internal enum class Skin(val label: String) {
    CLASSIC("GlucoKin Classic"),
    EXPRESSIVE("Expressive"), MINIMAL("Minimal"), GLASS("Glass"), CONTRAST("High Contrast"),
}

internal enum class Area { APP, SENSORS, STATS, NAV, SETTINGS, JOURNAL }

internal fun Accent.migrateStyle(oldStyle: String?): Accent = when {
    this != Accent.DEFAULT -> this
    oldStyle == "OCEAN" -> Accent.OCEAN
    oldStyle == "CORAL" -> Accent.CORAL
    else -> this
}

internal object Design {
    private val prefs get() = Applic.app.getSharedPreferences("glucokin_design", Context.MODE_PRIVATE)
    private fun read(values: Map<String, *>) = listOf(Area.APP).mapNotNull { area ->
        val name = values[area.name] as? String
        val skin = if (name == "AMOLED" || name == "YOU" || name == "OCEAN" || name == "CORAL") Skin.CLASSIC else Skin.entries.find { it.name == name }
        skin?.let { area to it }
    }.toMap()
    // Validate each saved option independently so one outdated preference cannot
    // prevent the theme from loading.
    private fun readControls(values: Map<String, *>): Controls {
        val defaults = Controls()
        return Controls(
            checkmark = (values["checkmark"] as? Boolean) ?: defaults.checkmark,
            amoled = (values["amoled"] as? Boolean) ?: (values["APP"] == "AMOLED"),
            textPercent = (values["textPercent"] as? Int)?.takeIf { it in 90..120 } ?: defaults.textPercent,
            headingPercent = (values["headingPercent"] as? Int)?.takeIf { it in 90..120 } ?: defaults.headingPercent,
            offMark = (values["offMark"] as? Boolean) ?: defaults.offMark,
            customAccent = (values["customAccent"] as? Int)?.or(0xFF000000.toInt()) ?: defaults.customAccent,
            navLabels = (values["navLabels"] as? Boolean) ?: defaults.navLabels,
            tileIconDp = (values["tileIconDp"] as? Int)?.takeIf { it in 18..32 } ?: defaults.tileIconDp,
            sliderPercent = (values["sliderPercent"] as? Int)?.takeIf { it in inputScaleRange } ?: defaults.sliderPercent,
            choicePercent = (values["choicePercent"] as? Int)?.coerceIn(selectionScaleRange) ?: defaults.choicePercent,
            switchPercent = (values["switchPercent"] as? Int)?.coerceIn(selectionScaleRange) ?: defaults.switchPercent,
            settingsShadowDp = (values["settingsShadowDp"] as? Int)?.takeIf { it in 0..6 } ?: defaults.settingsShadowDp,
            animationSpeed = ((values["animationSpeed"] as? Int) ?: (values["iconSpeed"] as? Int)
                ?: (values["controlSpeed"] as? Int) ?: defaults.animationSpeed).coerceIn(animationSpeedRange),
            iconMotion = (values["iconMotion"] as? Int)?.takeIf { it in 0..2 } ?: defaults.iconMotion,
            selectedLabelOnly = (values["selectedLabelOnly"] as? Boolean) ?: defaults.selectedLabelOnly,
            barBold = (values["barBold"] as? Boolean) ?: defaults.barBold,
            barSolid = (values["barSolid"] as? Boolean) ?: defaults.barSolid,
            barDivider = (values["barDivider"] as? Boolean) ?: defaults.barDivider,
            fabTone = (values["fabTone"] as? Int)?.takeIf { it in 0..3 } ?: defaults.fabTone,
            fabSpin = (values["fabSpin"] as? Boolean) ?: defaults.fabSpin,
        )
    }

    var accent by mutableStateOf(prefs.all.let { values ->
        (Accent.entries.firstOrNull { it.name == values["accent"] } ?: Accent.DEFAULT)
            .migrateStyle(values[Area.APP.name] as? String)
    })
        private set
    var controls by mutableStateOf(readControls(prefs.all))
        private set
    var styles by mutableStateOf(read(prefs.all))
        private set
    fun skin(area: Area) = styles[area] ?: styles[Area.APP] ?: Skin.CLASSIC
    fun restoreGroups(active: AppearanceProfile): AppearanceProfile {
        val disabled = prefs.getStringSet("disabledGroups", null)?.let { names ->
            PersonalizationGroup.entries.filterTo(mutableSetOf()) { it.name in names }
        }.orEmpty()
        return active.copy(disabledGroups = disabled).effectiveProfile()
    }


    fun save(active: AppearanceProfile) {
        val values = active.styles
        val color = active.accent
        val options = active.controls
        val editor = prefs.edit().remove("inactiveOptions")
            .putStringSet("disabledGroups", active.disabledGroups.map { it.name }.toSet())
        Area.entries.forEach { if (it !in values) editor.remove(it.name) }
        values.forEach { (area,skin) -> editor.putString(area.name,skin.name) }
        editor.putString("accent", color.name)
            .remove("corners").remove("buttons").remove("glucoseRadius").remove("sensorRadius")
            .putBoolean("checkmark", options.checkmark).putBoolean("amoled", options.amoled)
            .putInt("textPercent", options.textPercent)
            .putInt("headingPercent", options.headingPercent)
            .putBoolean("offMark", options.offMark)
            .remove("motion").putInt("customAccent", options.customAccent)
            .putBoolean("navLabels", options.navLabels)
            .remove("switchCorners")
            .putInt("tileIconDp", options.tileIconDp)
            .remove("navIconDp").remove("fabScale")
            .putInt("sliderPercent", options.sliderPercent)
            .putInt("choicePercent", options.choicePercent)
            .putInt("switchPercent", options.switchPercent)
            .putInt("settingsShadowDp", options.settingsShadowDp)
            .remove("contentBorderDp").remove("contentShadowDp")
            .putInt("animationSpeed", options.animationSpeed)
            .putInt("iconMotion", options.iconMotion)
            .putBoolean("selectedLabelOnly", options.selectedLabelOnly)
            .remove("customSurfaces").remove("dialogDp").remove("sheetDp").remove("fieldDp").remove("menuDp")
            .remove("barTitlePercent")
            .putBoolean("barBold", options.barBold)
            .putBoolean("barSolid", options.barSolid)
            .putBoolean("barDivider", options.barDivider)
            .remove("actionCorners").remove("actionPressed")
            .putInt("fabTone", options.fabTone)
            .putBoolean("fabSpin", options.fabSpin).apply()
        controls = options
        accent = color
        styles = values.toMap()
    }

}

@Composable
internal fun Skin.typography(font: tk.glucodata.FontCatalog.Family = tk.glucodata.rememberAppFont(),
    options: Controls = Design.controls): androidx.compose.material3.Typography {
    val base = rememberAppTypography(font)
    return remember(this, base, options.textPercent, options.headingPercent) {
        val styled = when (this) {
            Skin.CONTRAST -> base.copy(
                titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
                bodyLarge = base.bodyLarge.copy(fontWeight = FontWeight.Medium),
                bodyMedium = base.bodyMedium.copy(fontWeight = FontWeight.Medium),
                labelLarge = base.labelLarge.copy(fontWeight = FontWeight.Bold)
            )
            Skin.EXPRESSIVE -> base.copy(
                titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
                headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold)
            )
            else -> base
        }
        styled.withTextOptions(options)
    }
}

internal val LocalPreviewControls = staticCompositionLocalOf<Controls?> { null }
internal val LocalArea = staticCompositionLocalOf { Area.APP }
internal val LocalSkin = staticCompositionLocalOf { Skin.CLASSIC }
internal val LocalBaseDark = staticCompositionLocalOf { false }

internal fun Skin.palette(base: ColorScheme, dark: Boolean): ColorScheme {
    val ink = if (dark) Color.White else Color.Black
    val paper = if (dark) Color.Black else Color.White
    return when (this) {
        Skin.CLASSIC -> base
        Skin.EXPRESSIVE -> base.copy(primary = base.tertiary,onPrimary = base.onTertiary,
            primaryContainer = base.tertiaryContainer,onPrimaryContainer = base.onTertiaryContainer,
            surfaceContainerHigh = lerp(base.surfaceContainerHigh,base.tertiary,.12f))
        Skin.MINIMAL -> base.copy(surfaceContainer = base.surface,surfaceContainerHigh = base.surfaceContainerLow,
            primaryContainer = base.surfaceVariant,onPrimaryContainer = base.onSurface)
        Skin.GLASS -> base.copy(surfaceContainer = base.surfaceContainer.copy(alpha=.78f),
            surfaceContainerHigh = base.surfaceContainerHigh.copy(alpha=.8f),
            primaryContainer = base.primaryContainer.copy(alpha=.8f))
        Skin.CONTRAST -> base.copy(background=paper,surface=paper,onSurface=ink,onBackground=ink,
            onSurfaceVariant=ink,outline=ink,primary=ink,onPrimary=paper,primaryContainer=paper,onPrimaryContainer=ink)
    }
}

internal val Skin.spacing get() = when (this) {
    Skin.MINIMAL -> 12.dp
    Skin.EXPRESSIVE -> 20.dp
    else -> 16.dp
}

internal fun Skin.controlMotion(): MotionScheme =
    if (this == Skin.MINIMAL) MotionScheme.standard()
    else MotionScheme.expressive()

internal fun Skin.shapes(): Shapes {
    return when (this) {
        Skin.MINIMAL -> Shapes(small = RoundedCornerShape(4.dp), medium = RoundedCornerShape(6.dp), large = RoundedCornerShape(8.dp))
        Skin.EXPRESSIVE -> Shapes(small = RoundedCornerShape(16.dp), medium = RoundedCornerShape(24.dp), large = RoundedCornerShape(32.dp))
        else -> Shapes()
    }
}

@Composable
internal fun areaPalette(area: Area, skin: Skin = Design.skin(area), accent: Accent = Design.accent, options: Controls = Design.controls): ColorScheme {
    val dark = LocalBaseDark.current
    val colors = skin.appPalette(dark, phoneColorScheme(dark), accent, options)
    if (area != Area.NAV) return colors
    return colors.copy(surfaceContainer = if (skin == Skin.CLASSIC) colors.surfaceContainer else colors.surfaceContainerHigh,
        secondaryContainer = colors.primaryContainer, onSecondaryContainer = colors.onPrimaryContainer)
}

@Composable
internal fun StyledArea(area: Area, content: @Composable () -> Unit) {
    val skin = Design.skin(area)
    val dark = LocalBaseDark.current
    val colors = areaPalette(area)
    CompositionLocalProvider(LocalArea provides area, LocalSkin provides skin, LocalAppDarkTheme provides dark, LocalContentColor provides colors.onSurface) {
        MaterialTheme(colorScheme=colors,shapes=skin.shapes(),typography=skin.typography(),
            motionScheme=skin.controlMotion(),
            content=content)
    }
}

// Classic preserves the original radius.
internal fun Skin.radius(original: androidx.compose.ui.unit.Dp, percent: Int = Design.controls.corners) = (when (this) {
    Skin.MINIMAL -> original * .5f
    Skin.EXPRESSIVE -> (original * 1.4f).coerceAtMost(44.dp)
    Skin.GLASS -> (original * 1.2f).coerceAtMost(42.dp)
    Skin.CONTRAST -> original * .75f
    else -> original
}) * (percent / 100f)
