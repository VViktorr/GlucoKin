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

internal enum class Area { APP, HERO, BARS, CHART, SENSORS, STATS, ALARMS, WIDGETS, NAV, SETTINGS, JOURNAL }

internal fun Accent.migrateStyle(oldStyle: String?): Accent = when {
    this != Accent.DEFAULT -> this
    oldStyle == "OCEAN" -> Accent.OCEAN
    oldStyle == "CORAL" -> Accent.CORAL
    else -> this
}

internal object Design {
    private val prefs get() = Applic.app.getSharedPreferences("glucokin_design", Context.MODE_PRIVATE)
    private fun read(values: Map<String, *>) = Area.entries.mapNotNull { area ->
        val name = values[area.name] as? String
        val skin = if (name == "AMOLED" || name == "YOU" || name == "OCEAN" || name == "CORAL") Skin.CLASSIC else Skin.entries.find { it.name == name }
        skin?.let { area to it }
    }.toMap()
    // Validate each saved option independently so one outdated preference cannot
    // prevent the theme from loading. Imported profiles still use strict validation.
    private fun readControls(values: Map<String, *>): Controls {
        val defaults = Controls()
        return Controls(
            corners = (values["corners"] as? Int)?.takeIf { it in 0..150 } ?: defaults.corners,
            buttons = (values["buttons"] as? Int)?.takeIf { it in 0..50 } ?: defaults.buttons,
            checkmark = (values["checkmark"] as? Boolean) ?: defaults.checkmark,
            amoled = (values["amoled"] as? Boolean) ?: (values["APP"] == "AMOLED"),
            glucoseRadius = (values["glucoseRadius"] as? Int)?.takeIf { it in -1..32 } ?: defaults.glucoseRadius,
            sensorRadius = (values["sensorRadius"] as? Int)?.takeIf { it in -1..32 } ?: defaults.sensorRadius,
            textPercent = (values["textPercent"] as? Int)?.takeIf { it in 90..120 } ?: defaults.textPercent,
            headingPercent = (values["headingPercent"] as? Int)?.takeIf { it in 90..120 } ?: defaults.headingPercent,
            paddingPercent = (values["paddingPercent"] as? Int)?.takeIf { it in 75..125 } ?: defaults.paddingPercent,
            boldHeadings = (values["boldHeadings"] as? Boolean) ?: defaults.boldHeadings,
            offMark = (values["offMark"] as? Boolean) ?: defaults.offMark,
            motion = (values["motion"] as? Int)?.takeIf { it in 0..2 } ?: defaults.motion,
            customAccent = (values["customAccent"] as? Int)?.or(0xFF000000.toInt()) ?: defaults.customAccent,
            navLabels = (values["navLabels"] as? Boolean) ?: defaults.navLabels,
            switchCorners = (values["switchCorners"] as? Int)?.takeIf { it in 0..50 } ?: defaults.switchCorners,
            tileIconDp = (values["tileIconDp"] as? Int)?.takeIf { it in 18..32 } ?: defaults.tileIconDp,
            navIconDp = (values["navIconDp"] as? Int)?.takeIf { it in 18..28 } ?: defaults.navIconDp,
            sliderPercent = (values["sliderPercent"] as? Int)?.takeIf { it in 65..115 } ?: defaults.sliderPercent,
            choicePercent = (values["choicePercent"] as? Int)?.takeIf { it in 85..115 } ?: defaults.choicePercent,
            settingsBorderDp = (values["settingsBorderDp"] as? Int)?.takeIf { it in 0..3 } ?: defaults.settingsBorderDp,
            settingsShadowDp = (values["settingsShadowDp"] as? Int)?.takeIf { it in 0..6 } ?: defaults.settingsShadowDp,
            contentBorderDp = (values["contentBorderDp"] as? Int)?.takeIf { it in 0..3 } ?: defaults.contentBorderDp,
            contentShadowDp = (values["contentShadowDp"] as? Int)?.takeIf { it in 0..6 } ?: defaults.contentShadowDp,
            animationSpeed = ((values["animationSpeed"] as? Int) ?: (values["iconSpeed"] as? Int)
                ?: (values["controlSpeed"] as? Int) ?: defaults.animationSpeed).coerceIn(animationSpeedRange),
            iconMotion = (values["iconMotion"] as? Int)?.takeIf { it in 0..2 } ?: defaults.iconMotion,
            selectedLabelOnly = (values["selectedLabelOnly"] as? Boolean) ?: defaults.selectedLabelOnly,
            readingSize = (values["readingSize"] as? Int)?.takeIf { it in 75..120 } ?: defaults.readingSize,
            readingBold = (values["readingBold"] as? Boolean) ?: defaults.readingBold,
            readingFont = (values["readingFont"] as? String)?.takeIf { name -> tk.glucodata.FontCatalog.Family.values().any { it.name == name } } ?: defaults.readingFont,
            customSurfaces = (values["customSurfaces"] as? Boolean) ?: defaults.customSurfaces,
            dialogDp = (values["dialogDp"] as? Int)?.takeIf { it in 0..40 } ?: defaults.dialogDp,
            sheetDp = (values["sheetDp"] as? Int)?.takeIf { it in 0..40 } ?: defaults.sheetDp,
            fieldDp = (values["fieldDp"] as? Int)?.takeIf { it in 0..24 } ?: defaults.fieldDp,
            menuDp = (values["menuDp"] as? Int)?.takeIf { it in 0..24 } ?: defaults.menuDp,
            barTitlePercent = (values["barTitlePercent"] as? Int)?.takeIf { it in 80..120 } ?: defaults.barTitlePercent,
            barBold = (values["barBold"] as? Boolean) ?: defaults.barBold,
            barSolid = (values["barSolid"] as? Boolean) ?: defaults.barSolid,
            barDivider = (values["barDivider"] as? Boolean) ?: defaults.barDivider,
            actionCorners = (values["actionCorners"] as? Int)?.takeIf { it in -1..50 } ?: defaults.actionCorners,
            actionPressed = (values["actionPressed"] as? Int)?.takeIf { it in 0..50 } ?: defaults.actionPressed,
            fabTone = (values["fabTone"] as? Int)?.takeIf { it in 0..3 } ?: defaults.fabTone,
            fabScale = (values["fabScale"] as? Int)?.takeIf { it in 80..120 } ?: defaults.fabScale,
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
        val raw = prefs.getString("inactiveOptions", null) ?: return active
        val saved = runCatching { active.importProfile(raw) }.getOrNull() ?: return active
        return active.copy(disabledGroups = saved.disabledGroups).replaceDisabledFrom(saved)
    }

    fun save(profile: AppearanceProfile) {
        val active = profile.effectiveProfile()
        val values = active.styles
        val color = active.accent
        val options = active.controls
        val editor = prefs.edit().clear()
        if (profile.disabledGroups.isNotEmpty()) editor.putString("inactiveOptions", profile.encode())
        values.forEach { (area,skin) -> editor.putString(area.name,skin.name) }
        editor.putString("accent", color.name).putInt("corners", options.corners)
            .putInt("buttons", options.buttons).putBoolean("checkmark", options.checkmark)
            .putBoolean("amoled", options.amoled).putInt("glucoseRadius", options.glucoseRadius)
            .putInt("sensorRadius", options.sensorRadius)
            .putInt("textPercent", options.textPercent)
            .putInt("headingPercent", options.headingPercent)
            .putInt("paddingPercent", options.paddingPercent)
            .putBoolean("boldHeadings", options.boldHeadings)
            .putBoolean("offMark", options.offMark)
            .putInt("motion", options.motion).putInt("customAccent", options.customAccent)
            .putBoolean("navLabels", options.navLabels)
            .putInt("switchCorners", options.switchCorners)
            .putInt("tileIconDp", options.tileIconDp)
            .putInt("navIconDp", options.navIconDp)
            .putInt("sliderPercent", options.sliderPercent)
            .putInt("choicePercent", options.choicePercent)
            .putInt("settingsBorderDp", options.settingsBorderDp)
            .putInt("settingsShadowDp", options.settingsShadowDp)
            .putInt("contentBorderDp", options.contentBorderDp)
            .putInt("contentShadowDp", options.contentShadowDp)
            .putInt("animationSpeed", options.animationSpeed)
            .putInt("iconMotion", options.iconMotion)
            .putBoolean("selectedLabelOnly", options.selectedLabelOnly)
            .putInt("readingSize", options.readingSize)
            .putBoolean("readingBold", options.readingBold)
            .putString("readingFont", options.readingFont)
            .putBoolean("customSurfaces", options.customSurfaces)
            .putInt("dialogDp", options.dialogDp)
            .putInt("sheetDp", options.sheetDp)
            .putInt("fieldDp", options.fieldDp)
            .putInt("menuDp", options.menuDp)
            .putInt("barTitlePercent", options.barTitlePercent)
            .putBoolean("barBold", options.barBold)
            .putBoolean("barSolid", options.barSolid)
            .putBoolean("barDivider", options.barDivider)
            .putInt("actionCorners", options.actionCorners)
            .putInt("actionPressed", options.actionPressed)
            .putInt("fabTone", options.fabTone)
            .putInt("fabScale", options.fabScale)
            .putBoolean("fabSpin", options.fabSpin).apply()
        controls = options
        accent = color
        styles = values.toMap()
        tk.glucodata.widgets.WidgetConfigStore.refreshAppearance(Applic.app)
    }

}

@Composable
internal fun Skin.typography(font: tk.glucodata.FontCatalog.Family = tk.glucodata.rememberAppFont(),
    options: Controls = Design.controls): androidx.compose.material3.Typography {
    val base = rememberAppTypography(font)
    return remember(this, base, options.textPercent, options.headingPercent, options.boldHeadings) {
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

internal val Skin.spacing get() = spacingFor(Design.controls)
internal fun Skin.spacingFor(options: Controls) = (when (this) {
    Skin.MINIMAL -> 12.dp
    Skin.EXPRESSIVE -> 20.dp
    else -> 16.dp
}) * (options.paddingPercent / 100f)

internal fun Skin.controlMotion(options: Controls = Design.controls): MotionScheme =
    if (options.motion == 1 || (options.motion == 0 && this == Skin.MINIMAL)) MotionScheme.standard()
    else MotionScheme.expressive()

internal fun Skin.shapes(options: Controls = Design.controls): Shapes {
    val base = when (this) {
        Skin.MINIMAL -> Shapes(small = RoundedCornerShape(4.dp), medium = RoundedCornerShape(6.dp), large = RoundedCornerShape(8.dp))
        Skin.EXPRESSIVE -> Shapes(small = RoundedCornerShape(16.dp), medium = RoundedCornerShape(24.dp), large = RoundedCornerShape(32.dp))
        else -> Shapes()
    }
    if (!options.customSurfaces) return base
    return Shapes(
        extraSmall = RoundedCornerShape(options.fieldDp.dp),
        small = base.small,
        medium = base.medium,
        large = base.large,
        extraLarge = RoundedCornerShape(options.dialogDp.dp)
    )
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

@Composable
internal fun alarmPalette(severity: AlarmSeverity): ColorScheme {
    val base = severityColorScheme(severity)
    return alarmColors(Design.skin(Area.ALARMS),base)
}

internal fun alarmColors(skin: Skin, base: ColorScheme): ColorScheme {
    val styled = skin.palette(base,true)
    return styled.copy(primary=base.primary,onPrimary=base.onPrimary,primaryContainer=base.primaryContainer,
        onPrimaryContainer=base.onPrimaryContainer,error=base.error,onError=base.onError)
}

internal fun widgetStyle(saved: tk.glucodata.widgets.WidgetConfig, skin: Skin = Design.skin(Area.WIDGETS),
    black: Boolean = tk.glucodata.WidgetAppearance.useBlackSurface(Applic.app)): tk.glucodata.widgets.WidgetConfig {
    val render = tk.glucodata.WidgetAppearance.renderSkin(skin.name, black)
    if (render == "CLASSIC") return saved
    fun resolve(key: String, original: Int) = tk.glucodata.WidgetAppearance.resolve(render, key, original, saved.appearanceOverrides)
    return saved.copy(
        renderSkin = render,
        cornerRadiusDp = resolve("cornerRadiusDp",saved.cornerRadiusDp),
        opacity = resolve("opacity",saved.opacity),
        primaryFontWeight = resolve("primaryFontWeight",saved.primaryFontWeight),
        secondaryFontWeight = resolve("secondaryFontWeight",saved.secondaryFontWeight)
    )
}

// Keep each component's original radius in Classic, including animated trend corners.
internal fun Skin.radius(original: androidx.compose.ui.unit.Dp, percent: Int = Design.controls.corners) = (when (this) {
    Skin.MINIMAL -> original * .5f
    Skin.EXPRESSIVE -> (original * 1.4f).coerceAtMost(44.dp)
    Skin.GLASS -> (original * 1.2f).coerceAtMost(42.dp)
    Skin.CONTRAST -> original * .75f
    else -> original
}) * (percent / 100f)

@Composable
internal fun AlarmTheme(severity: AlarmSeverity, content: @Composable () -> Unit) {
    val skin = Design.skin(Area.ALARMS)
    CompositionLocalProvider(LocalSkin provides skin, LocalAppDarkTheme provides true) {
        MaterialExpressiveTheme(
            colorScheme = alarmPalette(severity),
            shapes = skin.shapes(Controls()),
            typography = skin.typography(options = Controls()),
            motionScheme = if (skin == Skin.MINIMAL) MotionScheme.standard() else MotionScheme.expressive(),
            content = content
        )
    }
}

internal fun Skin.barRadius(controls: Controls, glucose: Boolean): androidx.compose.ui.unit.Dp {
    val custom = if (glucose) controls.glucoseRadius else controls.sensorRadius
    return if (custom < 0) radius(16.dp, controls.corners) else custom.dp
}

// Preserve the original spring and directional difference even with a square base.
internal fun Skin.trendRadius(controls: Controls, animated: androidx.compose.ui.unit.Dp): androidx.compose.ui.unit.Dp {
    val delta = radius(animated.coerceIn(16.dp, 40.dp), 100) - radius(16.dp, 100)
    return (barRadius(controls, glucose = true) + delta).coerceAtMost(56.dp)
}
