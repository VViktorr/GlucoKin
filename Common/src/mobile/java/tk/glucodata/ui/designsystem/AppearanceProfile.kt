package tk.glucodata.ui.designsystem

import tk.glucodata.FontCatalog
import tk.glucodata.ui.ThemeMode

internal val animationSpeedRange = 20..150
internal val inputScaleRange = 40..120
internal val selectionScaleRange = 60..120

internal data class Controls(
    val checkmark: Boolean = true,
    val amoled: Boolean = false,
    val textPercent: Int = 100,
    val headingPercent: Int = 100,
    val offMark: Boolean = false,
    val customAccent: Int = 0xFF00897B.toInt(),
    val navLabels: Boolean = true,
    val tileIconDp: Int = 24,
    val sliderPercent: Int = 100,
    val choicePercent: Int = 100,
    val switchPercent: Int = 100,
    val settingsShadowDp: Int = 0,
    val animationSpeed: Int = 100,
    val iconMotion: Int = 2,
    val selectedLabelOnly: Boolean = false,
    val barBold: Boolean = false,
    val barSolid: Boolean = false,
    val barDivider: Boolean = false,
    val fabTone: Int = 0,
    val fabSpin: Boolean = false
) {
    // Shape defaults are fixed. Skin and trend adjustments are applied when drawing.
    val corners = 100
    val buttons = 50
    val switchCorners = 50

    init {
        require(fabTone in 0..3)
        require(iconMotion in 0..2 && animationSpeed in animationSpeedRange)
        require(settingsShadowDp in 0..6)
        require(sliderPercent in inputScaleRange && choicePercent in selectionScaleRange && switchPercent in selectionScaleRange)
        require(tileIconDp in 18..32)
        require(textPercent in 90..120 && headingPercent in 90..120)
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
)
