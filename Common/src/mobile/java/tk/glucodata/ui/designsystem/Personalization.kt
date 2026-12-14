@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package tk.glucodata.ui.designsystem

import tk.glucodata.ui.listSpacing
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalView
import android.view.HapticFeedbackConstants
import tk.glucodata.ui.playUiTick
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tk.glucodata.ui.util.GlucoseFormatter
import tk.glucodata.ui.components.sliderDrawing
import kotlin.math.roundToInt
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import tk.glucodata.ui.components.AppScaffold
import tk.glucodata.ui.components.AppTopBar
import tk.glucodata.ui.components.SectionLabel
import androidx.compose.foundation.clickable
import tk.glucodata.ui.components.scrollsUnderTopBar
import tk.glucodata.ui.symbols.Symbols
import tk.glucodata.FontCatalog
import tk.glucodata.ui.ThemeMode
import tk.glucodata.ui.phoneDarkTheme
import tk.glucodata.ui.phoneUiFlag
import tk.glucodata.ui.LocalAppDarkTheme
import tk.glucodata.ui.LocalCompactLists
import tk.glucodata.R
import tk.glucodata.alerts.AlertType
import tk.glucodata.ui.AlarmSeverity

internal enum class AlarmSample(val title: Int, val severity: AlarmSeverity) {
    LOW(AlertType.LOW.nameResId, AlarmSeverity.LOW),
    HIGH(AlertType.HIGH.nameResId, AlarmSeverity.HIGH),
    BASAL(R.string.basal_title, AlarmSeverity.LOW),
    MEDICATION(R.string.medication_reminder, AlarmSeverity.LOW)
}

@Composable
internal fun Personalization(model: tk.glucodata.ui.viewmodel.DashboardViewModel, mode: ThemeMode, changeMode: (ThemeMode) -> Unit, close: () -> Unit) {
    val labels = stringArrayResource(R.array.design_areas)
    val context = LocalContext.current
    val currentFont = tk.glucodata.rememberAppFont()
    val initial = AppearanceProfile(mode, currentFont, LocalCompactLists.current, Design.styles, Design.accent, Design.controls,
        phoneUiFlag("tile_feedback", true), phoneUiFlag("navigation_feedback", true), phoneUiFlag("chart_feedback", true))
    var savedDraft by rememberSaveable(stateSaver = Saver<AppearanceProfile, String>(
        save = { it.encode() }, restore = { runCatching { initial.importProfile(it) }.getOrNull() }
    )) { mutableStateOf(Design.restoreGroups(initial)) }
    var previousDraft by rememberSaveable { mutableStateOf<String?>(null) }
    val profile = remember(savedDraft) { savedDraft.effectiveProfile() }
    val draft = profile.styles
    val accent = profile.accent
    val options = profile.controls
    val dark = phoneDarkTheme(profile.mode)
    val skin = draft[Area.APP] ?: Skin.CLASSIC
    fun update(next: AppearanceProfile) {
        savedDraft = next.replaceDisabledFrom(savedDraft)
    }
    fun toggle(group: PersonalizationGroup, enabled: Boolean) {
        savedDraft = savedDraft.toggleGroup(group, enabled)
    }
    fun editSection(next: AppearanceProfile) {
        if (next != profile) previousDraft = savedDraft.encode()
        update(next)
    }
    val scroll = rememberScrollState()
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ProfileSurface(profile, close) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll.scrollsUnderTopBar()).padding(vertical = listSpacing(8.dp, 4.dp)),
                    verticalArrangement = Arrangement.spacedBy(listSpacing(4.dp, 2.dp))) {
                    previousDraft?.let { previous ->
                        TextButton(onClick = {
                            savedDraft = initial.importProfile(previous)
                            previousDraft = null
                        }) { Text(stringResource(R.string.theme_store_undo)) }
                    }
                    SectionLabel(stringResource(R.string.design_section_look))
                    DisplayOptions(profile, ::update)
                    OptionsGroup(PersonalizationGroup.STYLE, profile, ::toggle) {
                        var choices by remember { mutableStateOf(false) }
                        Box {
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .clickable { choices = true }, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(R.string.design_style), style = MaterialTheme.typography.titleSmall)
                                    Text(skin.label, style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                tk.glucodata.ui.components.AppIcon(Symbols.ExpandMoreFilled, null)
                            }
                            StyledDropdownMenu(expanded=choices,onDismissRequest={ choices=false }) {
                                Skin.entries.forEach { option ->
                                    DropdownMenuItem(text={ Text(option.label) },
                                        onClick={ editSection(profile.copy(styles = draft + (Area.APP to option))); choices=false })
                                }
                            }
                        }
                        if (skin == Skin.CONTRAST) Text(stringResource(R.string.design_contrast_accent))
                        else CompositionLocalProvider(LocalPreviewControls provides options) {
                            AccentPicker(skin, accent, dark, options.customAccent) { value, seed ->
                                update(profile.copy(accent = value, controls = options.copy(customAccent = seed)))
                            }
                        }
                        InteractivePreview(Area.APP, profile, initial, model, AlarmSample.LOW)
                    }
                    OptionsGroup(PersonalizationGroup.TEXT, profile, ::toggle) {
                        TextSizeOptions(profile, skin) { update(profile.copy(controls = it)) }
                        ProfileToggle(R.string.compact_lists, profile.compact, options.checkmark) {
                            update(profile.copy(compact = it))
                        }
                    }
                    SectionLabel(stringResource(R.string.design_section_controls))
                    OptionsGroup(PersonalizationGroup.GEOMETRY, profile, ::toggle) {
                        ShapeOptions(options) { update(profile.copy(controls = it)) }
                        for (area in listOf(Area.HERO, Area.BARS)) {
                            val glucose = area == Area.HERO
                            Text(labels[area.ordinal], style = MaterialTheme.typography.titleSmall)
                            val radius = if (glucose) options.glucoseRadius else options.sensorRadius
                            fun setRadius(value: Int) {
                                update(profile.copy(controls = if (glucose) options.copy(glucoseRadius = value)
                                    else options.copy(sensorRadius = value)))
                            }
                            ProfileToggle(R.string.design_custom_radius, radius >= 0, options.checkmark) {
                                setRadius(if (it) (draft[area] ?: skin).barRadius(options, glucose).value.toInt().coerceIn(0, 32) else -1)
                            }
                            if (radius >= 0) ProfileSlider(R.string.design_base_radius, radius, 32, " dp", change = ::setRadius)
                            if (glucose) Text(stringResource(R.string.design_trend), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    OptionsGroup(PersonalizationGroup.FAB, profile, ::toggle) {
                        MaterialTheme(colorScheme = skin.appPalette(dark, tk.glucodata.ui.phoneColorScheme(dark), accent, options)) {
                            FabOptions(options) { update(profile.copy(controls = it)) }
                        }
                    }
                    OptionsGroup(PersonalizationGroup.TOOLBAR, profile, ::toggle) {
                        ToolbarOptions(options) { update(profile.copy(controls = it)) }
                        Text(labels[Area.NAV.ordinal], style = MaterialTheme.typography.titleSmall)
                        ProfileSlider(R.string.design_nav_size, options.navIconDp, 28, " dp", 18) {
                            update(profile.copy(controls = options.copy(navIconDp = it)))
                        }
                        ProfileToggle(R.string.design_nav_labels, options.navLabels, options.checkmark) {
                            update(profile.copy(controls = options.copy(navLabels = it)))
                        }
                        if (options.navLabels) ProfileToggle(R.string.design_active_label, options.selectedLabelOnly, options.checkmark) {
                            update(profile.copy(controls = options.copy(selectedLabelOnly = it)))
                        }
                    }
                    OptionsGroup(PersonalizationGroup.SURFACES, profile, ::toggle) {
                        SurfaceOptions(options) { update(profile.copy(controls = it)) }
                    }
                    OptionsGroup(PersonalizationGroup.INPUTS, profile, ::toggle) {
                        InputOptions(options) { update(profile.copy(controls = it)) }
                    }
                    OptionsGroup(PersonalizationGroup.MOTION, profile, ::toggle) {
                        OutlinedButton(onClick = {
                            editSection(profile.copy(controls = options.copy(
                                motion = 1, iconMotion = 0, fabSpin = false, animationSpeed = animationSpeedRange.last)))
                        }) { Text(stringResource(R.string.design_reduce_motion)) }
                        Text(stringResource(R.string.design_reduce_detail), style = MaterialTheme.typography.bodySmall)
                        MotionOptions(options) { update(profile.copy(controls = it)) }
                        Text(stringResource(R.string.design_icon_motion), style = MaterialTheme.typography.titleSmall)
                        IconOptions(options) { update(profile.copy(controls = it)) }
                    }
                    OptionsGroup(PersonalizationGroup.HAPTICS, profile, ::toggle) {
                        val view = LocalView.current
                        ProfileToggle(R.string.tile_feedback, profile.tileFeedback, options.checkmark) {
                            update(profile.copy(tileFeedback = it))
                            if (it) view.playUiTick(HapticFeedbackConstants.LONG_PRESS)
                        }
                        ProfileToggle(R.string.navigation_feedback, profile.navigationFeedback, options.checkmark) {
                            update(profile.copy(navigationFeedback = it))
                            if (it) view.playUiTick(HapticFeedbackConstants.CONTEXT_CLICK)
                        }
                        ProfileToggle(R.string.chart_feedback, profile.chartFeedback, options.checkmark) {
                            update(profile.copy(chartFeedback = it))
                            if (it) view.playUiTick(HapticFeedbackConstants.CLOCK_TICK)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = close) { Text(stringResource(R.string.cancel)) }
                    Button(onClick = {
                        if (profile.font != currentFont) FontCatalog.select(context, profile.font)
                        context.getSharedPreferences(context.packageName + "_preferences", 0)
                            .edit().putBoolean("compact_lists", profile.compact)
                            .putBoolean("tile_feedback", profile.tileFeedback)
                            .putBoolean("navigation_feedback", profile.navigationFeedback)
                            .putBoolean("chart_feedback", profile.chartFeedback).apply()
                        if (profile.mode != mode) changeMode(profile.mode)
                        Design.save(savedDraft)
                        close()
                    }) { Text(stringResource(R.string.save)) }
                }
            }
        }
    }
}

// Keep slider ticks and press-to-compare local to the preview.
@Composable
private fun InteractivePreview(
    selected: Area,
    profile: AppearanceProfile,
    initial: AppearanceProfile,
    model: tk.glucodata.ui.viewmodel.DashboardViewModel,
    alarm: AlarmSample
) {
    var sample by rememberSaveable { mutableIntStateOf(120) }
    var slope by rememberSaveable { mutableIntStateOf(0) }
    var simulate by rememberSaveable { mutableStateOf(false) }
    val comparison = remember { MutableInteractionSource() }
    val held by comparison.collectIsPressedAsState()
    val shown = if (held) initial else profile
    val shownSkin = shown.styles[selected] ?: shown.styles[Area.APP] ?: Skin.CLASSIC
    val previewDark = selected == Area.ALARMS || phoneDarkTheme(shown.mode)
    val previewOptions = if (selected == Area.ALARMS) Controls(corners = shown.controls.corners) else shown.controls
    CompositionLocalProvider(LocalBaseDark provides previewDark, LocalAppDarkTheme provides previewDark,
        LocalCompactLists provides shown.compact, LocalSkin provides shownSkin, LocalPreviewControls provides previewOptions) {
        val preview = if (selected == Area.ALARMS)
            alarmColors(shownSkin, tk.glucodata.ui.severityColorScheme(alarm.severity))
        else areaPalette(selected, shownSkin, shown.accent, previewOptions)
        MaterialTheme(colorScheme = preview, shapes = shownSkin.shapes(previewOptions),
            motionScheme = shownSkin.controlMotion(previewOptions),
            typography = shownSkin.typography(shown.font, previewOptions)) {
            StylePreview(selected, shownSkin, model, alarm, previewOptions,
                if (simulate) sample else null, slope / 10f)
            ContrastNotice()
        }
    }
    if (profile != initial) OutlinedButton(onClick = {}, interactionSource = comparison,
        modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(if (held) R.string.design_original else R.string.design_compare))
    }
    if (selected == Area.HERO || selected == Area.CHART) {
        ProfileToggle(R.string.design_simulate, simulate, profile.controls.checkmark) { simulate = it }
        if (simulate) {
            val unit by model.unit.collectAsStateWithLifecycle()
            val mmol = GlucoseFormatter.isMmol(unit)
            val value = GlucoseFormatter.formatFromMgDl(sample.toFloat(), mmol)
            Text(stringResource(R.string.design_sim_value) + " · " + value + " " + unit)
            Slider(value = sample.toFloat(), onValueChange = { sample = it.roundToInt() },
                modifier = Modifier.sliderDrawing(), valueRange = 50f..300f)
            val rate = slope / 10f
            Text(if (mmol) stringResource(R.string.design_sim_trend_mmol, GlucoseFormatter.mgToMmol(rate))
                else stringResource(R.string.design_sim_trend, rate))
            Slider(value = slope.toFloat(), onValueChange = { slope = it.roundToInt() },
                modifier = Modifier.sliderDrawing(),
                valueRange = -36f..36f, steps = 71)
        }
    }
}

@Composable
private fun ProfileSurface(profile: AppearanceProfile, close: () -> Unit, content: @Composable () -> Unit) {
    val options = profile.controls
    val skin = profile.styles[Area.SETTINGS] ?: profile.styles[Area.APP] ?: Skin.CLASSIC
    val dark = phoneDarkTheme(profile.mode)
    CompositionLocalProvider(LocalPreviewControls provides options, LocalSkin provides skin,
        LocalAppDarkTheme provides dark, LocalBaseDark provides dark, LocalCompactLists provides profile.compact) {
        val colors = areaPalette(Area.SETTINGS, skin, profile.accent, options)
        MaterialTheme(colorScheme = colors, shapes = skin.shapes(options),
            typography = skin.typography(profile.font, options), motionScheme = skin.controlMotion(options)) {
            AppScaffold(modifier = Modifier.fillMaxSize().imePadding(),
                topBar = { AppTopBar(title = stringResource(R.string.design_title), onNavigateBack = close) }
            ) { padding -> Box(Modifier.fillMaxSize().padding(padding)) { content() } }
        }
    }
}

@Composable
private fun AccentPicker(skin: Skin, value: Accent, dark: Boolean, seed: Int, select: (Accent, Int) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    if (editing) tk.glucodata.ui.ExpressiveColorPickerDialog(
        title = stringResource(R.string.design_custom_accent), initialColor = seed,
        onDismiss = { editing = false }, showOpacity = false,
        onConfirm = { select(Accent.CUSTOM, it or 0xFF000000.toInt()); editing = false }
    )
    val labels = stringArrayResource(R.array.design_accents)
    val defaultColor = skin.palette(tk.glucodata.ui.phoneColorScheme(dark), dark).primary
    Text(stringResource(R.string.design_accent) + " · " + labels[value.ordinal],
        style = MaterialTheme.typography.titleSmall)
    FlowRow(modifier = Modifier.fillMaxWidth().selectableGroup(),
        maxItemsInEachRow = 6, horizontalArrangement = Arrangement.SpaceEvenly,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (option in Accent.entries) {
            val label = labels[option.ordinal]
            val active = option == value
            val color = when (option) {
                Accent.DEFAULT -> defaultColor
                Accent.CUSTOM -> androidx.compose.ui.graphics.Color(seed)
                else -> option.color(dark, seed, MaterialTheme.colorScheme.surface)
            }
            Box(
                modifier = Modifier.size(48.dp).clip(CircleShape)
                    .selectable(selected = active, role = Role.RadioButton, onClick = {
                        if (option == Accent.CUSTOM) editing = true else select(option, seed)
                    })
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center
            ) {
                val ring = if (active) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                    else Modifier
                Box(Modifier.size(40.dp).then(ring), contentAlignment = Alignment.Center) {
                    Surface(color = color, shape = CircleShape, modifier = Modifier.size(30.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                        if (option == Accent.CUSTOM) {
                            val black = androidx.compose.ui.graphics.Color.Black
                            val white = androidx.compose.ui.graphics.Color.White
                            tk.glucodata.ui.components.AppIcon(Symbols.EditFilled, null, Modifier.padding(6.dp),
                                tint = if (contrastRatio(color, black) > contrastRatio(color, white)) black else white)
                        }
                    }
                }
            }
        }
    }
    if (value == Accent.CUSTOM) {
        Text(stringResource(R.string.design_custom_hint), style = MaterialTheme.typography.bodySmall)
    }
}
