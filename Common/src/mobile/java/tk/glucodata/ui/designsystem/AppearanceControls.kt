package tk.glucodata.ui.designsystem

import tk.glucodata.ui.components.settingsCardBorder
import tk.glucodata.ui.components.settingsCardShadow
import tk.glucodata.ui.components.StyledRadioButton
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import tk.glucodata.ui.components.AppIcon as Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import tk.glucodata.FontCatalog
import tk.glucodata.R
import tk.glucodata.ui.symbols.Symbols
import tk.glucodata.composeFamily
import tk.glucodata.ui.ThemeMode
import tk.glucodata.ui.components.SettingsItem
import tk.glucodata.ui.components.SettingsSwitchItem
import tk.glucodata.ui.components.CardPosition
import tk.glucodata.ui.components.StyledSwitch
import tk.glucodata.ui.components.StyledCheckbox
import tk.glucodata.ui.components.sliderDrawing

@Composable
internal fun ProfileToggle(label: Int, checked: Boolean, mark: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    val interactions = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = checked,
        interactionSource = interactions, indication = null, enabled = enabled, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f).padding(end = 8.dp))
        StyledSwitch(checked, null, enabled = enabled, interactionSource = interactions, showCheckmark = mark)
    }
}

@Composable
internal fun ProfileSlider(label: Int, value: Int, max: Int, suffix: String, min: Int = 0, change: (Int) -> Unit) {
    Text(stringResource(label) + " · " + value + suffix)
    Slider(value.toFloat(), { change(it.roundToInt()) }, modifier = Modifier.sliderDrawing(), valueRange = min.toFloat()..max.toFloat())
}

@Composable
internal fun DisplayOptions(profile: AppearanceProfile, update: (AppearanceProfile) -> Unit) {
    val context = LocalContext.current
    val options = profile.controls
    val modes = mapOf(ThemeMode.SYSTEM to R.string.theme_system, ThemeMode.LIGHT to R.string.theme_light,
        ThemeMode.DARK to R.string.theme_dark)
    var modeMenu by remember { mutableStateOf(false) }
    var fonts by remember { mutableStateOf(false) }
    Box {
        SettingsItem(title = stringResource(R.string.design_mode), subtitle = stringResource(modes.getValue(profile.mode)),
            icon = Symbols.WbTwilightFilled, position = CardPosition.TOP, onClick = { modeMenu = true },
            trailingContent = { ModeIcon(tk.glucodata.ui.phoneDarkTheme(profile.mode), options) })
        StyledDropdownMenu(modeMenu, { modeMenu = false }) {
            modes.forEach { (mode, label) ->
                DropdownMenuItem(text = { Text(stringResource(label)) },
                    onClick = { update(profile.copy(mode = mode)); modeMenu = false })
            }
        }
    }
    SettingsSwitchItem(title = stringResource(R.string.design_black), position = CardPosition.BOTTOM,
        icon = Symbols.DarkModeFilled, enabled = profile.mode != ThemeMode.LIGHT,
        checked = profile.mode != ThemeMode.LIGHT && options.amoled,
        onCheckedChange = { update(profile.copy(controls = options.copy(amoled = it))) })
    Box {
        SettingsItem(title = stringResource(R.string.app_font_title), subtitle = profile.font.displayName(context),
            icon = Symbols.WidthFullFilled, position = CardPosition.TOP, onClick = { fonts = true },
            trailingContent = { Icon(Symbols.ExpandMoreFilled, null) })
        StyledDropdownMenu(fonts, { fonts = false }) {
            FontCatalog.Family.values().forEach { family ->
                DropdownMenuItem(text = { Text(family.displayName(context), fontFamily = family.composeFamily(context)) },
                    onClick = { update(profile.copy(font = family)); fonts = false })
            }
        }
    }
    SettingsSwitchItem(title = stringResource(R.string.compact_lists), position = CardPosition.BOTTOM,
        icon = Symbols.ListFilled, checked = profile.compact, onCheckedChange = { update(profile.copy(compact = it)) })
}

@Composable
internal fun ShapeOptions(options: Controls, change: (Controls) -> Unit) {
    ProfileSlider(R.string.design_corners, options.corners, 150, "%") { change(options.copy(corners = it)) }
    ProfileSlider(R.string.design_settings_border, options.settingsBorderDp, 3, " dp") {
        change(options.copy(settingsBorderDp = it))
    }
    ProfileSlider(R.string.design_settings_shadow, options.settingsShadowDp, 6, " dp") {
        change(options.copy(settingsShadowDp = it))
    }
    CompositionLocalProvider(LocalPreviewControls provides options) {
        SettingsItem(title = stringResource(R.string.design_settings_card_example),
            icon = Symbols.SettingsFilled, modifier = Modifier.padding(10.dp))
    }
    ProfileSlider(R.string.design_content_border, options.contentBorderDp, 3, " dp") {
        change(options.copy(contentBorderDp = it))
    }
    ProfileSlider(R.string.design_content_shadow, options.contentShadowDp, 6, " dp") {
        change(options.copy(contentShadowDp = it))
    }
    CompositionLocalProvider(LocalPreviewControls provides options) {
        Surface(modifier = Modifier.fillMaxWidth().padding(10.dp), shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh, border = contentBorder(),
            shadowElevation = contentShadow()) {
            Text(stringResource(R.string.design_card_example), modifier = Modifier.padding(16.dp))
        }
    }
    ProfileSlider(R.string.design_buttons, options.buttons, 50, "%") { change(options.copy(buttons = it)) }
    ProfileSlider(R.string.design_switch_corners, options.switchCorners, 50, "%") {
        change(options.copy(switchCorners = it))
    }
    ProfileToggle(R.string.design_switch, options.checkmark, options.checkmark) { change(options.copy(checkmark = it)) }
    ProfileToggle(R.string.design_off_mark, options.offMark, options.checkmark) { change(options.copy(offMark = it)) }
    var sample by remember { mutableStateOf(true) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.design_switch_sample), Modifier.weight(1f))
        StyledSwitch(sample, { sample = it }, showCheckmark = options.checkmark,
            showOffMark = options.offMark, cornerPercent = options.switchCorners)
        StyledSwitch(false, null, enabled = false, showOffMark = options.offMark,
            cornerPercent = options.switchCorners)
    }
    ProfileSlider(R.string.design_tile_size, options.tileIconDp, 32, " dp", 18) {
        change(options.copy(tileIconDp = it))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        val symbols = tk.glucodata.ui.symbols.Symbols
        for (glyph in listOf(symbols.PaletteFilled, symbols.SettingsFilled, symbols.MedicationFilled)) {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    Icon(glyph, null, Modifier.size(options.tileIconDp.dp))
                }
            }
        }
    }
    Surface(shape = RoundedCornerShape(options.buttons), color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary) {
        Text(stringResource(R.string.design_sample), Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
    }
}

@Composable
internal fun OptionsGroup(
    group: PersonalizationGroup,
    profile: AppearanceProfile,
    toggle: (PersonalizationGroup, Boolean) -> Unit,
    content: @Composable () -> Unit
) {
    val label = group.label
    val enabled = profile.groupEnabled(group)
    var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val icon = when (label) {
        R.string.design_style_colors -> Symbols.PaletteFilled
        R.string.design_text_layout -> Symbols.WidthFullFilled
        R.string.design_geometry -> Symbols.CropSquareFilled
        R.string.design_fab -> Symbols.AddCircle
        R.string.design_toolbar -> Symbols.SpaceDashboardFilled
        R.string.design_surfaces -> Symbols.LayersFilled
        R.string.design_inputs -> Symbols.TuneFilled
        R.string.design_motion -> Symbols.SpeedFilled
        else -> Symbols.VibrationFilled
    }
    val c = profile.controls
    tk.glucodata.ui.components.ExpandableSettingsCard(
        title = stringResource(label),
        summary = when {
            !enabled -> stringResource(R.string.design_use_defaults)
            else -> when (group) {
                PersonalizationGroup.STYLE -> {
                    val skin = profile.styles[Area.APP] ?: Skin.CLASSIC
                    if (skin == Skin.CONTRAST) skin.label
                    else skin.label + " · " + androidx.compose.ui.res.stringArrayResource(R.array.design_accents)[profile.accent.ordinal]
                }
                PersonalizationGroup.TEXT -> stringResource(R.string.design_text_summary, c.textPercent, c.headingPercent)
                PersonalizationGroup.GEOMETRY -> stringResource(R.string.design_corners) + " · ${c.corners}%"
                PersonalizationGroup.FAB -> stringResource(R.string.design_fab_scale) + " · ${c.fabScale}%"
                PersonalizationGroup.TOOLBAR -> stringResource(R.string.design_bar_summary, c.barTitlePercent, c.navIconDp)
                PersonalizationGroup.SURFACES -> stringResource(R.string.design_dialog_radius) + " · ${c.dialogDp} dp"
                PersonalizationGroup.INPUTS -> stringResource(R.string.design_slider_height) + " · ${c.sliderPercent}%"
                PersonalizationGroup.MOTION -> stringResource(R.string.design_speed) + " · ${c.animationSpeed}%"
                PersonalizationGroup.HAPTICS -> stringResource(R.string.design_feedback_summary,
                    listOf(profile.tileFeedback, profile.navigationFeedback, profile.chartFeedback).count { it })
            }
        }, icon = icon,
        customizationEnabled = enabled,
        onCustomizationChange = {
            if (!it) open = false
            toggle(group, it)
        },
        expanded = enabled && open, onExpandedChange = { open = it },
        position = tk.glucodata.ui.components.CardPosition.SINGLE, content = content
    )
}

@Composable
internal fun previewBorder() = settingsCardBorder() ?:
    androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)

@Composable
internal fun TextSizeOptions(profile: AppearanceProfile, skin: Skin, change: (Controls) -> Unit) {
    val options = profile.controls
    val type = skin.typography(profile.font, options)
    Surface(
        border = previewBorder(),
        shadowElevation = settingsCardShadow(),
        shape = RoundedCornerShape(skin.radius(16.dp, options.corners)),
        color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(skin.spacing)) {
            Text(stringResource(R.string.design_sample), style = type.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.design_example), style = type.bodyMedium)
        }
    }
    ProfileSlider(R.string.design_text_size, options.textPercent, 120, "%", 90) {
        change(options.copy(textPercent = it))
    }
    ProfileSlider(R.string.design_heading_size, options.headingPercent, 120, "%", 90) {
        change(options.copy(headingPercent = it))
    }
}

@Composable
internal fun MotionOptions(options: Controls, change: (Controls) -> Unit) {
    ProfileSlider(R.string.design_speed, options.animationSpeed, animationSpeedRange.last, "%", animationSpeedRange.first) {
        change(options.copy(animationSpeed = it))
    }
    var sample by remember { mutableStateOf(false) }
    CompositionLocalProvider(LocalPreviewControls provides options) {
        StyledSwitch(sample, { sample = it }, cornerPercent = options.switchCorners,
            showCheckmark = options.checkmark, showOffMark = options.offMark)
    }
    val labels = listOf(R.string.design_motion_skin, R.string.design_motion_standard, R.string.design_motion_expressive)
    labels.forEachIndexed { index, label ->
        Row(Modifier.fillMaxWidth().selectable(selected = options.motion == index, role = Role.RadioButton,
            onClick = { change(options.copy(motion = index)) }).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically) {
            StyledRadioButton(selected = options.motion == index, onClick = null)
            Text(stringResource(label), Modifier.padding(start = 12.dp))
        }
    }
}

@Composable
internal fun InputOptions(options: Controls, change: (Controls) -> Unit) {
    CompositionLocalProvider(LocalPreviewControls provides options) {
        ProfileSlider(R.string.design_slider_height, options.sliderPercent, 115, "%", 65) {
            change(options.copy(sliderPercent = it))
        }
        ProfileSlider(R.string.design_choice_size, options.choicePercent, 115, "%", 85) {
            change(options.copy(choicePercent = it))
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            StyledRadioButton(selected = true, onClick = null)
            StyledRadioButton(selected = false, onClick = null)
            StyledCheckbox(checked = true, onCheckedChange = null)
            StyledCheckbox(checked = false, onCheckedChange = null)
        }
    }
}
