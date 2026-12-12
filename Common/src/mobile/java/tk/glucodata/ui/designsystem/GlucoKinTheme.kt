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
import org.json.JSONObject
import tk.glucodata.Applic
import tk.glucodata.ui.*

internal enum class Skin(val label: String) {
    CLASSIC("GlucoKin Classic"), YOU("Material You"), AMOLED("AMOLED"),
    EXPRESSIVE("Expressive"), MINIMAL("Minimal"), GLASS("Glass"), CONTRAST("High Contrast")
}

internal enum class Area { APP, HERO, BARS, CHART, SENSORS, STATS, ALARMS, WIDGETS, NAV }

internal object Design {
    private val prefs get() = Applic.app.getSharedPreferences("glucokin_design", Context.MODE_PRIVATE)
    private fun read() = Area.entries.mapNotNull { area ->
        Skin.entries.find { it.name == prefs.getString(area.name,null) }?.let { area to it }
    }.toMap()
    var styles by mutableStateOf(read())
        private set
    fun skin(area: Area) = styles[area] ?: styles[Area.APP] ?: Skin.CLASSIC
    fun save(values: Map<Area,Skin>) {
        val editor = prefs.edit().clear()
        values.forEach { (area,skin) -> editor.putString(area.name,skin.name) }
        editor.apply()
        styles = values.toMap()
        tk.glucodata.widgets.WidgetConfigStore.refreshAppearance(Applic.app)
    }
    fun encode(values: Map<Area,Skin>) = JSONObject().apply {
        put("glucokin",1)
        values.forEach { (area,skin) -> put(area.name,skin.name) }
    }.toString(2)
    fun decode(raw: String): Map<Area,Skin> {
        val json = JSONObject(raw)
        require(json.getInt("glucokin") == 1)
        return json.keys().asSequence().filter { it != "glucokin" }.associate {
            Area.valueOf(it) to Skin.valueOf(json.getString(it))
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
internal fun areaPalette(area: Area): ColorScheme {
    val skin = Design.skin(area)
    val dark = LocalBaseDark.current || skin == Skin.AMOLED
    return skin.palette(phoneColorScheme(dark), dark)
}

@Composable
internal fun StyledArea(area: Area, content: @Composable () -> Unit) {
    val skin = Design.skin(area)
    val dark = LocalBaseDark.current || skin == Skin.AMOLED
    val colors = areaPalette(area)
    CompositionLocalProvider(LocalSkin provides skin,LocalAppDarkTheme provides dark) {
        MaterialTheme(colorScheme=colors,shapes=skin.shapes(),typography=MaterialTheme.typography,
            motionScheme=if (skin == Skin.MINIMAL) MotionScheme.standard() else MotionScheme.expressive(),
            content=content)
    }
}

@Composable
internal fun alarmPalette(severity: AlarmSeverity): ColorScheme {
    val base = severityColorScheme(severity)
    val styled = Design.skin(Area.ALARMS).palette(base,true)
    return styled.copy(primary=base.primary,onPrimary=base.onPrimary,primaryContainer=base.primaryContainer,
        onPrimaryContainer=base.onPrimaryContainer,error=base.error,onError=base.onError)
}

internal fun widgetStyle(saved: tk.glucodata.widgets.WidgetConfig): tk.glucodata.widgets.WidgetConfig {
    val skin = Design.skin(Area.WIDGETS)
    return when (skin) {
        Skin.CLASSIC -> saved
        Skin.YOU -> saved.copy(cornerRadiusDp=24)
        Skin.AMOLED -> saved.copy(opacity=100,cornerRadiusDp=16)
        Skin.EXPRESSIVE -> saved.copy(cornerRadiusDp=36,primaryFontWeight=700)
        Skin.MINIMAL -> saved.copy(cornerRadiusDp=6)
        Skin.GLASS -> saved.copy(opacity=minOf(60,saved.opacity),cornerRadiusDp=28)
        Skin.CONTRAST -> saved.copy(opacity=100,primaryFontWeight=700,secondaryFontWeight=600)
    }
}
