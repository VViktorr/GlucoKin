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
import org.json.JSONObject
import tk.glucodata.Applic
import tk.glucodata.ui.*

internal enum class Skin(val label: String) {
    CLASSIC("GlucoKin Classic"), YOU("Material You"), AMOLED("AMOLED"),
    EXPRESSIVE("Expressive"), MINIMAL("Minimal"), GLASS("Glass"), CONTRAST("High Contrast")
}

internal enum class Area { APP, HERO, BARS, CHART, SENSORS, STATS, ALARMS, WIDGETS, NAV, SETTINGS, JOURNAL }

internal object Design {
    private val prefs get() = Applic.app.getSharedPreferences("glucokin_design", Context.MODE_PRIVATE)
    private fun read() = Area.entries.mapNotNull { area ->
        Skin.entries.find { it.name == prefs.getString(area.name,null) }?.let { area to it }
    }.toMap()
    var accent by mutableStateOf(Accent.entries.firstOrNull {
        it.name == prefs.getString("accent", null)
    } ?: Accent.DEFAULT)
        private set
    var styles by mutableStateOf(read())
        private set
    fun skin(area: Area) = styles[area] ?: styles[Area.APP] ?: Skin.CLASSIC
    fun save(values: Map<Area,Skin>, color: Accent) {
        val editor = prefs.edit().clear()
        values.forEach { (area,skin) -> editor.putString(area.name,skin.name) }
        editor.putString("accent", color.name).apply()
        accent = color
        styles = values.toMap()
        tk.glucodata.widgets.WidgetConfigStore.refreshAppearance(Applic.app)
    }
    fun encode(values: Map<Area,Skin>, color: Accent = Accent.DEFAULT) = JSONObject().apply {
        put("glucokin",1)
        if (color != Accent.DEFAULT) put("accent", color.name)
        values.forEach { (area,skin) -> put(area.name,skin.name) }
    }.toString(2)
    fun decode(raw: String): Pair<Map<Area,Skin>, Accent> {
        val json = JSONObject(raw)
        require(json.getInt("glucokin") == 1)
        val color = Accent.valueOf(json.optString("accent", Accent.DEFAULT.name))
        return json.keys().asSequence().filter { it != "glucokin" && it != "accent" }.associate {
            Area.valueOf(it) to Skin.valueOf(json.getString(it))
        } to color
    }
}

@Composable
internal fun Skin.typography(): androidx.compose.material3.Typography {
    val base = rememberAppTypography()
    return remember(this, base) {
        when (this) {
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
    }
}

internal val LocalSkin = staticCompositionLocalOf { Skin.CLASSIC }
internal val LocalBaseDark = staticCompositionLocalOf { false }

internal fun Skin.palette(base: ColorScheme, dark: Boolean): ColorScheme {
    val ink = if (dark) Color.White else Color.Black
    val paper = if (dark) Color.Black else Color.White
    return when (this) {
        Skin.CLASSIC -> base
        Skin.YOU -> base.copy(surface = lerp(base.surface,base.primary,.055f),
            surfaceContainer = base.secondaryContainer,primaryContainer = base.tertiaryContainer,
            onPrimaryContainer = base.onTertiaryContainer)
        Skin.AMOLED -> base.copy(background = Color.Black,surface = Color.Black,
            surfaceContainerLowest = Color.Black,surfaceContainerLow = Color(0xff080808),
            surfaceContainer = Color(0xff101010),surfaceContainerHigh = Color(0xff161616),
            surfaceContainerHighest = Color(0xff202020),primaryContainer = Color(0xff171717),
            onPrimaryContainer = Color.White)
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

internal fun Skin.shapes() = when(this) {
    Skin.MINIMAL -> Shapes(small=RoundedCornerShape(4.dp),medium=RoundedCornerShape(6.dp),large=RoundedCornerShape(8.dp))
    Skin.EXPRESSIVE -> Shapes(small=RoundedCornerShape(16.dp),medium=RoundedCornerShape(24.dp),large=RoundedCornerShape(32.dp))
    else -> Shapes()
}

@Composable
internal fun areaPalette(area: Area, skin: Skin = Design.skin(area), accent: Accent = Design.accent): ColorScheme {
    val dark = LocalBaseDark.current || skin == Skin.AMOLED
    val colors = skin.appPalette(dark, phoneColorScheme(dark), accent)
    if (area != Area.NAV || skin == Skin.CLASSIC) return colors
    return colors.copy(surfaceContainer = colors.surfaceContainerHigh,
        secondaryContainer = colors.primaryContainer, onSecondaryContainer = colors.onPrimaryContainer)
}

@Composable
internal fun StyledArea(area: Area, content: @Composable () -> Unit) {
    val skin = Design.skin(area)
    val dark = LocalBaseDark.current || skin == Skin.AMOLED
    val colors = areaPalette(area)
    CompositionLocalProvider(LocalSkin provides skin,LocalAppDarkTheme provides dark, LocalContentColor provides colors.onSurface) {
        MaterialTheme(colorScheme=colors,shapes=skin.shapes(),typography=skin.typography(),
            motionScheme=if (skin == Skin.MINIMAL) MotionScheme.standard() else MotionScheme.expressive(),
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

internal fun widgetStyle(saved: tk.glucodata.widgets.WidgetConfig, skin: Skin = Design.skin(Area.WIDGETS)): tk.glucodata.widgets.WidgetConfig {
    if (skin == Skin.CLASSIC) return saved
    fun resolve(key: String, original: Int) = tk.glucodata.WidgetAppearance.resolve(skin.name, key, original, saved.appearanceOverrides)
    return saved.copy(
        renderSkin = skin.name,
        cornerRadiusDp = resolve("cornerRadiusDp",saved.cornerRadiusDp),
        opacity = resolve("opacity",saved.opacity),
        primaryFontWeight = resolve("primaryFontWeight",saved.primaryFontWeight),
        secondaryFontWeight = resolve("secondaryFontWeight",saved.secondaryFontWeight)
    )
}

// Keep each component's original radius in Classic, including animated trend corners.
internal fun Skin.radius(original: androidx.compose.ui.unit.Dp) = when (this) {
    Skin.MINIMAL -> original * .5f
    Skin.EXPRESSIVE -> (original * 1.4f).coerceAtMost(44.dp)
    Skin.GLASS -> (original * 1.2f).coerceAtMost(42.dp)
    Skin.CONTRAST -> original * .75f
    else -> original
}

@Composable
internal fun AlarmTheme(severity: AlarmSeverity, content: @Composable () -> Unit) {
    val skin = Design.skin(Area.ALARMS)
    CompositionLocalProvider(LocalSkin provides skin, LocalAppDarkTheme provides true) {
        MaterialExpressiveTheme(
            colorScheme = alarmPalette(severity),
            shapes = skin.shapes(),
            typography = skin.typography(),
            motionScheme = if (skin == Skin.MINIMAL) MotionScheme.standard() else MotionScheme.expressive(),
            content = content
        )
    }
}
