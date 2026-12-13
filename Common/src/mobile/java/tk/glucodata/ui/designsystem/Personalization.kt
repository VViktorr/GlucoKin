@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package tk.glucodata.ui.designsystem

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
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
import kotlinx.coroutines.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import tk.glucodata.ui.components.AppScaffold
import tk.glucodata.ui.components.AppTopBar
import tk.glucodata.ui.components.SettingsItem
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
    var alarm by rememberSaveable { mutableStateOf(AlarmSample.LOW) }
    val labels = stringArrayResource(R.array.design_areas)
    val context = LocalContext.current
    val currentFont = tk.glucodata.rememberAppFont()
    val initial = AppearanceProfile(mode, currentFont, LocalCompactLists.current, Design.styles, Design.accent, Design.controls,
        phoneUiFlag("tile_feedback", true), phoneUiFlag("navigation_feedback", true), phoneUiFlag("chart_feedback", true))
    var profile by rememberSaveable(stateSaver = Saver<AppearanceProfile, String>(
        save = { it.encode() }, restore = { runCatching { initial.importProfile(it) }.getOrNull() }
    )) { mutableStateOf(initial) }
    var previousDraft by rememberSaveable { mutableStateOf<String?>(null) }
    val draft = profile.styles
    val accent = profile.accent
    val options = profile.controls
    val dark = phoneDarkTheme(profile.mode)
    var selected by rememberSaveable { mutableStateOf(Area.APP) }
    val skin = draft[selected] ?: draft[Area.APP] ?: Skin.CLASSIC
    var group by remember { mutableIntStateOf(0) }
    var message by remember { mutableIntStateOf(0) }
    fun editSection(next: AppearanceProfile) {
        if (next != profile) previousDraft = profile.encode()
        profile = next
        message = 0
    }
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    fun previewProfile(next: AppearanceProfile) {
        if (next != profile) previousDraft = profile.encode()
        profile = next
        selected = Area.APP
        group = 0
        message = 0
        scope.launch { scroll.scrollTo(0) }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val text = profile.encode()
            message = withContext(Dispatchers.IO) {
                runCatching { requireNotNull(resolver.openOutputStream(uri,"wt")).bufferedWriter().use { it.write(text) } }
                    .fold({ R.string.design_saved }, { R.string.design_error })
            }
        }
    }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val beforeImport = profile
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = requireNotNull(resolver.openInputStream(uri)).use { stream ->
                        val buffer = ByteArray(8193)
                        var size = 0
                        while (size < buffer.size) {
                            val count = stream.read(buffer,size,buffer.size-size)
                            if (count < 0) break
                            size += count
                        }
                        buffer.copyOf(size)
                    }
                    require(bytes.size <= 8192)
                    beforeImport.importProfile(bytes.decodeToString())
                }
            }
            result.onSuccess { previewProfile(it) }
                .onFailure { message = R.string.design_error }
        }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ProfileSurface(profile, close) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll.scrollsUnderTopBar()).padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProfileSearch(labels) { area, target ->
                        selected = area
                        group = target
                    }
                    SavedThemes(profile, ::previewProfile)
                    previousDraft?.let { previous ->
                        TextButton(onClick = {
                            profile = initial.importProfile(previous)
                            previousDraft = null
                            group = 0
                            message = 0
                        }) { Text(stringResource(R.string.theme_store_undo)) }
                    }
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        SettingsItem(title = labels[selected.ordinal], icon = Symbols.SpaceDashboardFilled,
                            iconTint = MaterialTheme.colorScheme.primary, onClick = { menu = true },
                            trailingContent = { tk.glucodata.ui.components.AppIcon(Symbols.ExpandMoreFilled, null) })
                        StyledDropdownMenu(expanded=menu,onDismissRequest={ menu=false }) {
                            Area.entries.forEach { area ->
                                DropdownMenuItem(text={ Text(labels[area.ordinal]) },onClick={ selected=area; group=0; menu=false })
                            }
                        }
                    }
                    if (selected == Area.ALARMS) {
                        var expanded by remember { mutableStateOf(false) }
                        Box {
                            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(alarm.title) + " ▾")
                            }
                            StyledDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                AlarmSample.entries.forEach { option ->
                                    DropdownMenuItem(text = { Text(stringResource(option.title)) },
                                        onClick = { alarm = option; expanded = false })
                                }
                            }
                        }
                    }
                    InteractivePreview(selected, profile, initial, model, alarm)
                    AreaTools(selected, labels, profile, ::editSection)
                    if (selected == Area.APP && group == 0) DisplayOptions(profile) { profile = it; message = 0 }
                    var choices by remember { mutableStateOf(false) }
                    val inherited = selected != Area.APP && selected !in draft
                    Box {
                        val prefix = if (inherited) stringResource(R.string.design_inherit) + " · " else ""
                        SettingsItem(title = stringResource(R.string.design_style), subtitle = prefix + skin.label,
                            icon = Symbols.PaletteFilled, iconTint = MaterialTheme.colorScheme.primary,
                            onClick = { choices = true }, trailingContent = { tk.glucodata.ui.components.AppIcon(Symbols.ExpandMoreFilled, null) })
                        StyledDropdownMenu(expanded=choices,onDismissRequest={ choices=false }) {
                            if (selected != Area.APP) DropdownMenuItem(
                                text={ Text(stringResource(R.string.design_inherit)) },
                                onClick={ profile=profile.copy(styles=draft-selected); choices=false; message=0 })
                            Skin.entries.filterNot { selected == Area.ALARMS && (it == Skin.OCEAN || it == Skin.CORAL) }.forEach { option ->
                                DropdownMenuItem(text={ Text(option.label) },
                                    onClick={ profile=profile.copy(styles=draft+(selected to option)); choices=false; message=0 })
                            }
                        }
                    }
                    if (selected == Area.APP) {
                        if (skin == Skin.CONTRAST) Text(stringResource(R.string.design_contrast_accent))
                        else CompositionLocalProvider(LocalPreviewControls provides options) {
                            AccentPicker(accent, dark, options.customAccent) { value, seed ->
                                profile = profile.copy(accent = value, controls = options.copy(customAccent = seed))
                                message = 0
                            }
                        }
                        SearchableGroup(group, { group = 0 }, R.string.design_text_layout) {
                            TextAndLayout(profile, skin) { profile = profile.copy(controls = it); message = 0 }
                        }
                        SearchableGroup(group, { group = 0 }, R.string.design_geometry) {
                            ShapeOptions(options) { profile = profile.copy(controls = it); message = 0 }
                        }
                        SearchableGroup(group, { group = 0 }, R.string.design_fab) {
                            MaterialTheme(colorScheme = skin.appPalette(dark, tk.glucodata.ui.phoneColorScheme(dark), accent, options)) {
                                FabOptions(options) { profile = profile.copy(controls = it); message = 0 }
                            }
                        }
                        SearchableGroup(group, { group = 0 }, R.string.design_toolbar) {
                            ToolbarOptions(options) { profile = profile.copy(controls = it); message = 0 }
                        }
                        SearchableGroup(group, { group = 0 }, R.string.design_surfaces) {
                            SurfaceOptions(options) { profile = profile.copy(controls = it); message = 0 }
                        }
                        SearchableGroup(group, { group = 0 }, R.string.design_inputs) {
                            InputOptions(options) { profile = profile.copy(controls = it); message = 0 }
                        }
                        SearchableGroup(group, { group = 0 }, R.string.design_icon_motion) {
                            IconOptions(options) { profile = profile.copy(controls = it); message = 0 }
                        }
                        SearchableGroup(group, { group = 0 }, R.string.design_motion) {
                            OutlinedButton(onClick = {
                                editSection(profile.copy(controls = options.copy(
                                    motion = 1, iconMotion = 0, fabSpin = false, controlSpeed = 200)))
                            }) { Text(stringResource(R.string.design_reduce_motion)) }
                            Text(stringResource(R.string.design_reduce_detail), style = MaterialTheme.typography.bodySmall)
                            MotionOptions(options) { profile = profile.copy(controls = it); message = 0 }
                        }
                        SearchableGroup(group, { group = 0 }, R.string.haptics) {
                            ProfileToggle(R.string.tile_feedback, profile.tileFeedback, options.checkmark) {
                                profile = profile.copy(tileFeedback = it)
                            }
                            ProfileToggle(R.string.navigation_feedback, profile.navigationFeedback, options.checkmark) {
                                profile = profile.copy(navigationFeedback = it)
                            }
                            ProfileToggle(R.string.chart_feedback, profile.chartFeedback, options.checkmark) {
                                profile = profile.copy(chartFeedback = it)
                            }
                        }
                    }
                    if (selected == Area.NAV) {
                        ProfileSlider(R.string.design_nav_size, options.navIconDp, 28, " dp", 18) {
                            profile = profile.copy(controls = options.copy(navIconDp = it))
                            message = 0
                        }
                        ProfileToggle(R.string.design_nav_labels, options.navLabels, options.checkmark) {
                            profile = profile.copy(controls = options.copy(navLabels = it))
                            message = 0
                        }
                        if (options.navLabels) ProfileToggle(R.string.design_active_label, options.selectedLabelOnly, options.checkmark) {
                            profile = profile.copy(controls = options.copy(selectedLabelOnly = it))
                            message = 0
                        }
                    }
                    if (selected == Area.HERO) {
                        ReadingOptions(options) { profile = profile.copy(controls = it); message = 0 }
                    }
                    if (selected == Area.HERO || selected == Area.BARS) {
                        val glucose = selected == Area.HERO
                        val radius = if (glucose) options.glucoseRadius else options.sensorRadius
                        fun setRadius(value: Int) {
                            profile = profile.copy(controls = if (glucose) options.copy(glucoseRadius = value)
                                else options.copy(sensorRadius = value))
                            message = 0
                        }
                        ProfileToggle(R.string.design_custom_radius, radius >= 0, options.checkmark) {
                            setRadius(if (it) skin.barRadius(options, glucose).value.toInt().coerceIn(0, 32) else -1)
                        }
                        if (radius >= 0) ProfileSlider(R.string.design_base_radius, radius, 32, " dp", change = ::setRadius)
                        if (glucose) Text(stringResource(R.string.design_trend), style = MaterialTheme.typography.bodySmall)
                    }
                    HorizontalDivider()
                    TextButton(onClick = {
                        previewProfile(AppearanceProfile(ThemeMode.SYSTEM, FontCatalog.Family.IBM_PLEX, false))
                    }) {
                        Text(stringResource(R.string.design_reset))
                    }
                    Row {
                        TextButton(onClick={ load.launch(arrayOf("application/json","text/plain")) }) { Text(stringResource(R.string.design_load)) }
                        TextButton(onClick={ export.launch("GlucoKin.json") }) { Text(stringResource(R.string.export)) }
                    }
                    if (message != 0) Text(stringResource(message))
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
                        Design.save(profile.styles, profile.accent, profile.controls)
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
private fun AccentPicker(value: Accent, dark: Boolean, seed: Int, select: (Accent, Int) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    if (editing) tk.glucodata.ui.ExpressiveColorPickerDialog(
        title = stringResource(R.string.design_custom_accent), initialColor = seed,
        onDismiss = { editing = false }, showOpacity = false,
        onConfirm = { select(Accent.CUSTOM, it or 0xFF000000.toInt()); editing = false }
    )
    val labels = stringArrayResource(R.array.design_accents)
    var open by remember { mutableStateOf(false) }
    Text(stringResource(R.string.design_accent), style = MaterialTheme.typography.labelLarge)
    Box {
        SettingsItem(title = labels[value.ordinal], icon = Symbols.PaletteFilled,
            iconTint = MaterialTheme.colorScheme.primary, onClick = { open = true },
            trailingContent = { AccentSwatch(value, dark, seed) })
        StyledDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Accent.entries.forEach { option ->
                DropdownMenuItem(
                    leadingIcon = { AccentSwatch(option, dark, seed) },
                    text = { Text(labels[option.ordinal]) },
                    onClick = {
                        open = false
                        if (option == Accent.CUSTOM) editing = true else select(option, seed)
                    }
                )
            }
        }
    }
    if (value == Accent.CUSTOM) {
        TextButton(onClick = { editing = true }) {
            Text(stringResource(R.string.design_custom_accent) + " · #%06X".format(seed and 0xffffff))
        }
        Text(stringResource(R.string.design_custom_hint), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun AccentSwatch(option: Accent, dark: Boolean, seed: Int) {
    if (option != Accent.DEFAULT) {
        Surface(modifier = Modifier.size(20.dp), color = if (option == Accent.CUSTOM) androidx.compose.ui.graphics.Color(seed) else option.color(dark, seed, MaterialTheme.colorScheme.surface),
            shape = androidx.compose.foundation.shape.CircleShape) {}
        Spacer(Modifier.width(8.dp))
    }
}
