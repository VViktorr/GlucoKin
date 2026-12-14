package tk.glucodata.ui.designsystem

import tk.glucodata.R

// Persist stable names, never generated Android resource IDs.
internal enum class PersonalizationGroup(val label: Int) {
    STYLE(R.string.design_style_colors),
    TEXT(R.string.design_text_layout),
    GEOMETRY(R.string.design_geometry),
    FAB(R.string.design_fab),
    TOOLBAR(R.string.design_toolbar),
    SURFACES(R.string.design_surfaces),
    INPUTS(R.string.design_inputs),
    MOTION(R.string.design_motion),
    HAPTICS(R.string.haptics)
}

internal fun AppearanceProfile.groupEnabled(group: PersonalizationGroup): Boolean =
    if (group == PersonalizationGroup.SURFACES) controls.customSurfaces else group !in disabledGroups

internal fun AppearanceProfile.toggleGroup(group: PersonalizationGroup, enabled: Boolean): AppearanceProfile =
    if (group == PersonalizationGroup.SURFACES) copy(controls = controls.copy(customSurfaces = enabled))
    else copy(disabledGroups = if (enabled) disabledGroups - group else disabledGroups + group)

// Use the same field mapping to apply defaults and to restore only the dormant
// fields after an edit. Other groups can be edited without touching these values.
internal fun AppearanceProfile.replaceDisabledFrom(source: AppearanceProfile): AppearanceProfile {
    if (disabledGroups.isEmpty()) return this
    val s = source.controls
    var c = controls
    for (group in disabledGroups) {
        c = when (group) {
            PersonalizationGroup.STYLE -> c.copy(customAccent = s.customAccent)
            PersonalizationGroup.TEXT -> c.copy(
                textPercent = s.textPercent, headingPercent = s.headingPercent, boldHeadings = s.boldHeadings,
                paddingPercent = s.paddingPercent, readingSize = s.readingSize,
                readingBold = s.readingBold, readingFont = s.readingFont)
            PersonalizationGroup.GEOMETRY -> c.copy(
                corners = s.corners, buttons = s.buttons, checkmark = s.checkmark, offMark = s.offMark,
                switchCorners = s.switchCorners, tileIconDp = s.tileIconDp,
                settingsBorderDp = s.settingsBorderDp, settingsShadowDp = s.settingsShadowDp,
                contentBorderDp = s.contentBorderDp, contentShadowDp = s.contentShadowDp,
                glucoseRadius = s.glucoseRadius, sensorRadius = s.sensorRadius)
            PersonalizationGroup.FAB -> c.copy(fabScale = s.fabScale, fabTone = s.fabTone, fabSpin = s.fabSpin)
            PersonalizationGroup.TOOLBAR -> c.copy(
                barTitlePercent = s.barTitlePercent, barBold = s.barBold, barSolid = s.barSolid,
                barDivider = s.barDivider, actionCorners = s.actionCorners, actionPressed = s.actionPressed,
                navIconDp = s.navIconDp, navLabels = s.navLabels, selectedLabelOnly = s.selectedLabelOnly)
            PersonalizationGroup.INPUTS -> c.copy(sliderPercent = s.sliderPercent, choicePercent = s.choicePercent)
            PersonalizationGroup.MOTION -> c.copy(motion = s.motion, animationSpeed = s.animationSpeed, iconMotion = s.iconMotion)
            PersonalizationGroup.SURFACES, PersonalizationGroup.HAPTICS -> c
        }
    }
    val result = if (PersonalizationGroup.STYLE in disabledGroups)
        copy(controls = c, styles = source.styles, accent = source.accent) else copy(controls = c)
    return if (PersonalizationGroup.HAPTICS in disabledGroups) result.copy(
        tileFeedback = source.tileFeedback, navigationFeedback = source.navigationFeedback,
        chartFeedback = source.chartFeedback) else result
}

internal fun AppearanceProfile.effectiveProfile(): AppearanceProfile =
    replaceDisabledFrom(AppearanceProfile(mode, font, compact))
