package tk.glucodata.ui.designsystem

import org.json.JSONObject
import tk.glucodata.FontCatalog
import tk.glucodata.ui.ThemeMode

internal val animationSpeedRange = 20..150

internal data class Controls(
    val corners: Int = 100,
    val buttons: Int = 50,
    val checkmark: Boolean = true,
    val amoled: Boolean = false,
    val glucoseRadius: Int = -1,
    val sensorRadius: Int = -1,
    val textPercent: Int = 100,
    val headingPercent: Int = 100,
    val paddingPercent: Int = 100,
    val boldHeadings: Boolean = false,
    val offMark: Boolean = false,
    val motion: Int = 0,
    val customAccent: Int = 0xFF00897B.toInt(),
    val navLabels: Boolean = true,
    val switchCorners: Int = 50,
    val tileIconDp: Int = 24,
    val navIconDp: Int = 24,
    val sliderPercent: Int = 100,
    val choicePercent: Int = 100,
    val settingsBorderDp: Int = 0,
    val settingsShadowDp: Int = 0,
    val contentBorderDp: Int = 0,
    val contentShadowDp: Int = 0,
    val animationSpeed: Int = 100,
    val iconMotion: Int = 2,
    val selectedLabelOnly: Boolean = false,
    val readingSize: Int = 100,
    val readingBold: Boolean = false,
    val readingFont: String = "",
    val customSurfaces: Boolean = false,
    val dialogDp: Int = 28,
    val sheetDp: Int = 28,
    val fieldDp: Int = 4,
    val menuDp: Int = 4,
    val barTitlePercent: Int = 100,
    val barBold: Boolean = false,
    val barSolid: Boolean = false,
    val barDivider: Boolean = false,
    val actionCorners: Int = -1,
    val actionPressed: Int = 25,
    val fabTone: Int = 0,
    val fabScale: Int = 100,
    val fabSpin: Boolean = false
) {
    init {
        require(fabTone in 0..3 && fabScale in 80..120)
        require(barTitlePercent in 80..120 && actionCorners in -1..50 && actionPressed in 0..50)
        require(dialogDp in 0..40 && sheetDp in 0..40 && fieldDp in 0..24 && menuDp in 0..24)
        require(iconMotion in 0..2 && animationSpeed in animationSpeedRange && readingSize in 75..120)
        require(readingFont.isEmpty() || FontCatalog.Family.values().any { it.name == readingFont })
        require(contentBorderDp in 0..3 && contentShadowDp in 0..6)
        require(settingsBorderDp in 0..3 && settingsShadowDp in 0..6)
        require(sliderPercent in 65..115 && choicePercent in 85..115)
        require(switchCorners in 0..50 && tileIconDp in 18..32 && navIconDp in 18..28)
        require(textPercent in 90..120 && headingPercent in 90..120)
        require(paddingPercent in 75..125 && motion in 0..2)
        require(corners in 0..150 && buttons in 0..50)
        require(glucoseRadius in -1..32 && sensorRadius in -1..32)
    }
}

internal data class AppearanceProfile(
    val mode: ThemeMode,
    val font: FontCatalog.Family,
    val compact: Boolean,
    val styles: Map<Area, Skin> = emptyMap(),
    val accent: Accent = Accent.DEFAULT,
    val controls: Controls = Controls(),
    val tileFeedback: Boolean = true,
    val navigationFeedback: Boolean = true,
    val chartFeedback: Boolean = true,
    val disabledGroups: Set<PersonalizationGroup> = emptySet()
) {
    fun encode(): String = JSONObject().apply {
        put("glucokin", 2)
        put("disabledGroups", disabledGroups.joinToString(",") { it.name })
        put("mode", mode.name)
        put("font", font.name)
        put("compact", compact)
        put("tile_feedback", tileFeedback)
        put("navigation_feedback", navigationFeedback)
        put("chart_feedback", chartFeedback)
        put("accent", accent.name)
        put("corners", controls.corners)
        put("buttons", controls.buttons)
        put("checkmark", controls.checkmark)
        put("amoled", controls.amoled)
        put("glucoseRadius", controls.glucoseRadius)
        put("sensorRadius", controls.sensorRadius)
        put("textPercent", controls.textPercent)
        put("headingPercent", controls.headingPercent)
        put("paddingPercent", controls.paddingPercent)
        put("boldHeadings", controls.boldHeadings)
        put("offMark", controls.offMark)
        put("motion", controls.motion)
        put("customAccent", controls.customAccent)
        put("navLabels", controls.navLabels)
        put("switchCorners", controls.switchCorners)
        put("tileIconDp", controls.tileIconDp)
        put("navIconDp", controls.navIconDp)
        put("sliderPercent", controls.sliderPercent)
        put("choicePercent", controls.choicePercent)
        put("settingsBorderDp", controls.settingsBorderDp)
        put("settingsShadowDp", controls.settingsShadowDp)
        put("contentBorderDp", controls.contentBorderDp)
        put("contentShadowDp", controls.contentShadowDp)
        put("animationSpeed", controls.animationSpeed)
        put("iconMotion", controls.iconMotion)
        put("selectedLabelOnly", controls.selectedLabelOnly)
        put("readingSize", controls.readingSize)
        put("readingBold", controls.readingBold)
        put("readingFont", controls.readingFont)
        put("customSurfaces", controls.customSurfaces)
        put("dialogDp", controls.dialogDp)
        put("sheetDp", controls.sheetDp)
        put("fieldDp", controls.fieldDp)
        put("menuDp", controls.menuDp)
        put("barTitlePercent", controls.barTitlePercent)
        put("barBold", controls.barBold)
        put("barSolid", controls.barSolid)
        put("barDivider", controls.barDivider)
        put("actionCorners", controls.actionCorners)
        put("actionPressed", controls.actionPressed)
        put("fabTone", controls.fabTone)
        put("fabScale", controls.fabScale)
        put("fabSpin", controls.fabSpin)
        put("areas", JSONObject().apply {
            styles.forEach { (area, skin) -> put(area.name, skin.name) }
        })
    }.toString(2)

    // Old files only describe skins and accent. Keep the existing mode, font and list density.
    fun importProfile(raw: String): AppearanceProfile {
        val json = JSONObject(raw)
        val version = json.getInt("glucokin")
        require(version == 1 || version == 2)
        val areas = if (version == 1) json else json.getJSONObject("areas")
        val mapped = areas.keys().asSequence()
            .filterNot { version == 1 && (it == "glucokin" || it == "accent") }
            .associate { key ->
                val name = areas.getString(key)
                Area.valueOf(key) to if (name == "YOU" || name == "OCEAN" || name == "CORAL" || (version == 1 && name == "AMOLED")) Skin.CLASSIC else Skin.valueOf(name)
            }
        val color = Accent.valueOf(json.optString("accent", Accent.DEFAULT.name)).migrateStyle(areas.optString("APP"))
        if (version == 1) return copy(styles = mapped, accent = color,
            controls = controls.copy(amoled = areas.optString("APP") == "AMOLED"))
        return AppearanceProfile(
            ThemeMode.valueOf(json.getString("mode")), FontCatalog.Family.valueOf(json.getString("font")),
            json.getBoolean("compact"), mapped, color,
            Controls(json.getInt("corners"), json.getInt("buttons"), json.getBoolean("checkmark"),
                json.getBoolean("amoled"), json.getInt("glucoseRadius"), json.getInt("sensorRadius"),
                json.optInt("textPercent", 100),
                json.optInt("headingPercent", 100),
                json.optInt("paddingPercent", 100),
                json.optBoolean("boldHeadings", false),
                json.optBoolean("offMark", false),
                json.optInt("motion", 0),
                json.optInt("customAccent", 0xFF00897B.toInt()) or 0xFF000000.toInt(),
                json.optBoolean("navLabels", true),
                json.optInt("switchCorners", 50),
                json.optInt("tileIconDp", 24),
                json.optInt("navIconDp", 24),
                json.optInt("sliderPercent", 100),
                json.optInt("choicePercent", 100),
                json.optInt("settingsBorderDp", 0),
                json.optInt("settingsShadowDp", 0),
                json.optInt("contentBorderDp", 0),
                json.optInt("contentShadowDp", 0),
                json.optInt("animationSpeed", json.optInt("iconSpeed", json.optInt("controlSpeed", 100)))
                    .coerceIn(animationSpeedRange),
                json.optInt("iconMotion", 2),
                json.optBoolean("selectedLabelOnly", false),
                json.optInt("readingSize", 100),
                json.optBoolean("readingBold", false),
                json.optString("readingFont", ""),
                json.optBoolean("customSurfaces", false),
                json.optInt("dialogDp", 28),
                json.optInt("sheetDp", 28),
                json.optInt("fieldDp", 4),
                json.optInt("menuDp", 4),
                json.optInt("barTitlePercent", 100),
                json.optBoolean("barBold", false),
                json.optBoolean("barSolid", false),
                json.optBoolean("barDivider", false),
                json.optInt("actionCorners", -1),
                json.optInt("actionPressed", 25),
                json.optInt("fabTone", 0),
                json.optInt("fabScale", 100),
                json.optBoolean("fabSpin", false)),
            json.getBoolean("tile_feedback"), json.getBoolean("navigation_feedback"), json.getBoolean("chart_feedback"),
            json.optString("disabledGroups", "").split(',').mapNotNull { name ->
                PersonalizationGroup.entries.find { it.name == name && it != PersonalizationGroup.SURFACES }
            }.toSet()
        )
    }
}
