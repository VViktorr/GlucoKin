package tk.glucodata.ui.designsystem

import tk.glucodata.R

// Persist stable names, never generated Android resource IDs.
internal enum class PersonalizationGroup(val label: Int) {
    STYLE(R.string.design_style_colors),
    TEXT(R.string.design_text_layout),
    LAYOUT(R.string.design_geometry),
    INPUTS(R.string.design_inputs),
    NAVIGATION(R.string.design_navigation),
    MOTION(R.string.design_motion),
    HAPTICS(R.string.haptics)
}

internal fun AppearanceProfile.groupEnabled(group: PersonalizationGroup): Boolean =
    group !in disabledGroups

internal fun AppearanceProfile.toggleGroup(group: PersonalizationGroup, enabled: Boolean): AppearanceProfile {
    val next = copy(disabledGroups = if (enabled) disabledGroups - group else disabledGroups + group)
    // Older versions allowed choosing a font independently of the text section.
    return if (!enabled && group == PersonalizationGroup.TEXT)
        next.copy(font = tk.glucodata.FontCatalog.Family.IBM_PLEX) else next
}

// Disabling a section discards its overrides, including values from older profiles.
internal fun AppearanceProfile.effectiveProfile(): AppearanceProfile {
    if (disabledGroups.isEmpty()) return this
    val source = AppearanceProfile(mode, font, compact = false)
    val s = source.controls
    var c = controls
    for (group in disabledGroups) {
        c = when (group) {
            PersonalizationGroup.STYLE -> c.copy(customAccent = s.customAccent)
            PersonalizationGroup.TEXT -> c.copy(
                textPercent = s.textPercent, headingPercent = s.headingPercent, barBold = s.barBold)
            PersonalizationGroup.LAYOUT -> c.copy(
                tileIconDp = s.tileIconDp,
                settingsBorderDp = s.settingsBorderDp, settingsShadowDp = s.settingsShadowDp)
            PersonalizationGroup.NAVIGATION -> c.copy(
                fabTone = s.fabTone, fabSpin = s.fabSpin,
                barSolid = s.barSolid,
                barDivider = s.barDivider,
                navLabels = s.navLabels, selectedLabelOnly = s.selectedLabelOnly)
            PersonalizationGroup.INPUTS -> c.copy(checkmark = s.checkmark, offMark = s.offMark,
                sliderPercent = s.sliderPercent, choicePercent = s.choicePercent, switchPercent = s.switchPercent)
            PersonalizationGroup.MOTION -> c.copy(animationSpeed = s.animationSpeed, iconMotion = s.iconMotion)
            PersonalizationGroup.HAPTICS -> c
        }
    }
    val textDisabled = PersonalizationGroup.TEXT in disabledGroups
    val base = if (textDisabled) copy(compact = false) else this
    val result = if (PersonalizationGroup.STYLE in disabledGroups)
        base.copy(controls = c, styles = source.styles, accent = source.accent) else base.copy(controls = c)
    return if (PersonalizationGroup.HAPTICS in disabledGroups) result.copy(
        tileFeedback = source.tileFeedback, navigationFeedback = source.navigationFeedback,
        chartFeedback = source.chartFeedback) else result
}
