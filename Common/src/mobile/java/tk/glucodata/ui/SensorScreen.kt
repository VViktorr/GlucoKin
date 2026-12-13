@file:OptIn(ExperimentalMaterial3Api::class)

package tk.glucodata.ui

import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.appcompat.app.AppCompatActivity
import androidx.annotation.Keep
import androidx.core.content.res.ResourcesCompat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.material3.Slider
import tk.glucodata.ui.components.TabScreenDefaults
import tk.glucodata.ui.restricted.addableSensorTypes
import tk.glucodata.ui.components.TabScreenHeader
import tk.glucodata.ui.components.IconButtonTooltip
import tk.glucodata.ui.util.appIconButtonShapes
import tk.glucodata.ui.components.StyledSwitch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.Alignment
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.ui.platform.LocalConfiguration
import android.content.res.Configuration
import android.text.Layout
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.graphics.RectangleShape
import tk.glucodata.ui.util.ConnectedButtonGroup
import tk.glucodata.ui.util.AdaptiveLayoutDensity
import tk.glucodata.ui.util.findActivity
import tk.glucodata.ui.util.hardRestart
import tk.glucodata.ui.util.rememberAdaptiveWindowMetrics
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.lerp
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.ui.draw.alpha
import androidx.compose.animation.togetherWith


import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally

import kotlinx.coroutines.launch
import tk.glucodata.CurrentDisplaySource
import tk.glucodata.DataSmoothing
import tk.glucodata.DisplayDataState
import tk.glucodata.Libre3NfcSettings
import tk.glucodata.Natives
import tk.glucodata.Notify
import tk.glucodata.SensorBluetooth
import tk.glucodata.QRmake
import tk.glucodata.R
import tk.glucodata.MainActivity
import tk.glucodata.UiRefreshBus
import android.widget.Toast
import tk.glucodata.data.journal.JournalEntry
import tk.glucodata.data.journal.JournalEntryType
import tk.glucodata.data.journal.JournalInsulinPreset
import tk.glucodata.data.prediction.GlucosePredictionSeries
import tk.glucodata.data.prediction.GlucosePredictionSeriesKind
import tk.glucodata.data.prediction.PredictiveSimulationSettings
import tk.glucodata.data.prediction.buildGlucosePrediction
import tk.glucodata.ui.journal.JournalDoseProfile
import tk.glucodata.ui.journal.JournalEntrySheet
import tk.glucodata.ui.journal.JournalInlineChip
import tk.glucodata.ui.journal.JournalSettingsScreen
import tk.glucodata.ui.journal.buildJournalChartMarkers
import tk.glucodata.ui.journal.journalTypeColor
import tk.glucodata.ui.journal.journalTypeSelectedContainerColor
import tk.glucodata.ui.journal.journalTypeSubtleContainerColor
import tk.glucodata.ui.viewmodel.DashboardViewModel
import tk.glucodata.ui.theme.displayLargeExpressive
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.compose.ui.res.stringResource
import java.util.Locale
import tk.glucodata.ui.components.AppIcon as Icon
import androidx.compose.ui.platform.LocalUriHandler
import kotlinx.coroutines.delay
import java.io.File
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import tk.glucodata.ui.components.CardPosition
import tk.glucodata.ui.components.MasterSwitchCard
import tk.glucodata.ui.components.SectionLabel
import tk.glucodata.ui.components.SettingsItem
import tk.glucodata.ui.components.SettingsSwitchItem
import kotlin.math.abs
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown

import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.animation.Crossfade
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import tk.glucodata.ui.symbols.Symbols

private fun String.capitalize(): String {
    return this.replaceFirstChar { if (it.isLowerCase()) it.titlecase(java.util.Locale.getDefault()) else it.toString() }
}

@Composable
fun SensorScreen(
    onNavigateToMqAccount: () -> Unit = {},
    onNavigateToReadiness: () -> Unit = {},
    viewModel: tk.glucodata.ui.viewmodel.SensorViewModel = viewModel(),
) {
    val context = LocalContext.current
    val sensors by viewModel.sensors.collectAsStateWithLifecycle()
    val adaptiveMetrics = rememberAdaptiveWindowMetrics()
    val compactLayout = adaptiveMetrics.isCompact
    val panelPadding = 16.dp
    
    // Start/stop real-time polling based on screen visibility.
    // Tied to the lifecycle, not just to composition: this screen is a tab, so leaving the
    // app while it is open keeps it composed. Without ON_START/ON_STOP the refresh loop would
    // keep polling native sensor state in the background forever.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.startPolling()
                Lifecycle.Event.ON_STOP -> viewModel.stopPolling()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.stopPolling() // Stop when leaving screen
        }
    }
    
    // State for sensor type picker and wizards
    var showSensorPicker by remember { mutableStateOf(false) }
    var showSibionicsWizard by remember { mutableStateOf(false) }
    var showLibreWizard by remember { mutableStateOf(false) }
    var showDexcomWizard by remember { mutableStateOf(false) }
    var showAccuChekWizard by remember { mutableStateOf(false) }
    var showCareSensAirWizard by remember { mutableStateOf(false) }
    var showAiDexWizard by remember { mutableStateOf(false) }
    var showICanHealthWizard by remember { mutableStateOf(false) }
    var showMQWizard by remember { mutableStateOf(false) }
    var showAnytimeWizard by remember { mutableStateOf(false) }
    var showOttaiWizard by remember { mutableStateOf(false) }
    var showMedtrumWizard by remember { mutableStateOf(false) }

    val openWizard: (tk.glucodata.ui.components.SensorType) -> Unit = { type ->
        when (type) {
            tk.glucodata.ui.components.SensorType.SIBIONICS -> showSibionicsWizard = true
            tk.glucodata.ui.components.SensorType.LIBRE -> showLibreWizard = true
            tk.glucodata.ui.components.SensorType.DEXCOM -> showDexcomWizard = true
            tk.glucodata.ui.components.SensorType.ACCUCHEK -> showAccuChekWizard = true
            tk.glucodata.ui.components.SensorType.CARESENS_AIR -> showCareSensAirWizard = true
            tk.glucodata.ui.components.SensorType.AIDEX -> showAiDexWizard = true
            tk.glucodata.ui.components.SensorType.ICANHEALTH -> showICanHealthWizard = true
            tk.glucodata.ui.components.SensorType.MQ -> showMQWizard = true
            tk.glucodata.ui.components.SensorType.ANYTIME -> showAnytimeWizard = true
            tk.glucodata.ui.components.SensorType.OTTAI -> showOttaiWizard = true
            tk.glucodata.ui.components.SensorType.MEDTRUM -> showMedtrumWizard = true
        }
    }

    // Restricted mode: simplified cards, and adding only the families the adult allowed.
    val restricted by tk.glucodata.RestrictedMode.state.collectAsStateWithLifecycle()
    val restrictedLocked = restricted.locked
    val allowedSensorTypes = restricted.addableSensorTypes()
    // Restricted again (or a family no longer allowed) with its setup open: close it.
    LaunchedEffect(allowedSensorTypes) {
        val allowed = allowedSensorTypes ?: return@LaunchedEffect
        if (tk.glucodata.ui.components.SensorType.SIBIONICS !in allowed) showSibionicsWizard = false
        if (tk.glucodata.ui.components.SensorType.LIBRE !in allowed) showLibreWizard = false
        if (tk.glucodata.ui.components.SensorType.DEXCOM !in allowed) showDexcomWizard = false
        if (tk.glucodata.ui.components.SensorType.ACCUCHEK !in allowed) showAccuChekWizard = false
        if (tk.glucodata.ui.components.SensorType.CARESENS_AIR !in allowed) showCareSensAirWizard = false
        if (tk.glucodata.ui.components.SensorType.AIDEX !in allowed) showAiDexWizard = false
        if (tk.glucodata.ui.components.SensorType.ICANHEALTH !in allowed) showICanHealthWizard = false
        if (tk.glucodata.ui.components.SensorType.MQ !in allowed) showMQWizard = false
        if (tk.glucodata.ui.components.SensorType.ANYTIME !in allowed) showAnytimeWizard = false
        if (tk.glucodata.ui.components.SensorType.OTTAI !in allowed) showOttaiWizard = false
        if (tk.glucodata.ui.components.SensorType.MEDTRUM !in allowed) showMedtrumWizard = false
        if (allowed.isEmpty()) showSensorPicker = false
    }
    val pageKeys = sensors.map { it.serial }
    val pageCount = pageKeys.size
    val canAddSensor = allowedSensorTypes == null || allowedSensorTypes.isNotEmpty()
    val requestFullMode = tk.glucodata.ui.restricted.LocalRequestFullMode.current
    val onAddSensor: () -> Unit = {
        // One allowed family: straight to its setup, no picker with a single row.
        val only = allowedSensorTypes?.singleOrNull()
        if (only != null) openWizard(only) else showSensorPicker = true
    }

    // Sensor Type Picker Bottom Sheet
    if (showSensorPicker && canAddSensor) {
        tk.glucodata.ui.components.SensorTypePicker(
            onDismiss = { showSensorPicker = false },
            onSensorSelected = { type ->
                showSensorPicker = false
                openWizard(type)
            },
            allowedTypes = allowedSensorTypes,
        )
    }

    // Sibionics Setup Wizard (Full Screen)
    if (showSibionicsWizard) {
        SensorSetupWithDemo(
            family = tk.glucodata.ui.components.SensorType.SIBIONICS,
            demoAvailable = tk.glucodata.BuildConfig.SENSOR_DEMO && !restrictedLocked,
            onAdded = {
                showSibionicsWizard = false
                viewModel.refreshSensors()
            }
        ) {
            tk.glucodata.ui.setup.SibionicsSetupWizard(
                onDismiss = { showSibionicsWizard = false },
                onNavigateToReadiness = onNavigateToReadiness,
                onComplete = {
                    showSibionicsWizard = false
                    viewModel.refreshSensors()
                }
            )
        }
        return // Exit early to show wizard full screen
    }
    
    // Libre Setup Wizard
    if (showLibreWizard) {
        SensorSetupWithDemo(
            family = tk.glucodata.ui.components.SensorType.LIBRE,
            demoAvailable = tk.glucodata.BuildConfig.SENSOR_DEMO && !restrictedLocked,
            onAdded = {
                showLibreWizard = false
                viewModel.refreshSensors()
            }
        ) {
            tk.glucodata.ui.setup.LibreSetupWizard(
                onDismiss = { showLibreWizard = false },
                onNavigateToReadiness = onNavigateToReadiness,
                onScanNfc = {
                    showLibreWizard = false
                    tk.glucodata.MainActivity.launchLibreNfcScan()
                }
            )
        }
        return
    }
    
    // Dexcom Setup Wizard
    if (showDexcomWizard) {
        SensorSetupWithDemo(
            family = tk.glucodata.ui.components.SensorType.DEXCOM,
            demoAvailable = tk.glucodata.BuildConfig.SENSOR_DEMO && !restrictedLocked,
            onAdded = {
                showDexcomWizard = false
                viewModel.refreshSensors()
            }
        ) {
            tk.glucodata.ui.setup.DexcomSetupWizard(
                onDismiss = {
                    showDexcomWizard = false
                },
                onNavigateToReadiness = onNavigateToReadiness,
                onScanResult = { raw ->
                    tk.glucodata.MainActivity.handleInlineQrScan(raw, tk.glucodata.MainActivity.REQUEST_BARCODE)
                    showDexcomWizard = false
                }
            )
        }
        return
    }

    // Accu-Chek Setup Wizard
    if (showAccuChekWizard) {
        SensorSetupWithDemo(
            family = tk.glucodata.ui.components.SensorType.ACCUCHEK,
            demoAvailable = tk.glucodata.BuildConfig.SENSOR_DEMO && !restrictedLocked,
            onAdded = {
                showAccuChekWizard = false
                viewModel.refreshSensors()
            }
        ) {
            tk.glucodata.ui.setup.AccuChekSetupWizard(
                onDismiss = {
                    showAccuChekWizard = false
                },
                onNavigateToReadiness = onNavigateToReadiness,
                onScanResult = { raw ->
                    tk.glucodata.MainActivity.handleInlineQrScan(raw, tk.glucodata.MainActivity.REQUEST_BARCODE)
                    showAccuChekWizard = false
                }
            )
        }
        return
    }

    // CareSens Air Setup Wizard
    if (showCareSensAirWizard) {
        SensorSetupWithDemo(
            family = tk.glucodata.ui.components.SensorType.CARESENS_AIR,
            demoAvailable = tk.glucodata.BuildConfig.SENSOR_DEMO && !restrictedLocked,
            onAdded = {
                showCareSensAirWizard = false
                viewModel.refreshSensors()
            }
        ) {
            tk.glucodata.ui.setup.CareSensAirSetupWizard(
                onDismiss = {
                    showCareSensAirWizard = false
                },
                onNavigateToReadiness = onNavigateToReadiness,
                onScanResult = { raw ->
                    tk.glucodata.MainActivity.handleInlineQrScan(raw, tk.glucodata.MainActivity.REQUEST_BARCODE)
                    showCareSensAirWizard = false
                }
            )
        }
        return
    }
    
    // AiDex Setup Wizard (Edit 48e: was missing — selecting AiDex from SensorTypePicker did nothing)
    if (showAiDexWizard) {
        SensorSetupWithDemo(
            family = tk.glucodata.ui.components.SensorType.AIDEX,
            demoAvailable = tk.glucodata.BuildConfig.SENSOR_DEMO && !restrictedLocked,
            onAdded = {
                showAiDexWizard = false
                viewModel.refreshSensors()
            }
        ) {
            tk.glucodata.ui.setup.AiDexSetupWizard(
                onDismiss = { showAiDexWizard = false },
                onNavigateToReadiness = onNavigateToReadiness,
                onComplete = {
                    showAiDexWizard = false
                    viewModel.refreshSensors()
                }
            )
        }
        return
    }

    if (showMedtrumWizard) {
        SensorSetupWithDemo(
            family = tk.glucodata.ui.components.SensorType.MEDTRUM,
            demoAvailable = tk.glucodata.BuildConfig.SENSOR_DEMO && !restrictedLocked,
            onAdded = {
                showMedtrumWizard = false
                viewModel.refreshSensors()
            }
        ) {
            tk.glucodata.ui.setup.MedtrumSetupWizard(
                onDismiss = { showMedtrumWizard = false },
                onNavigateToReadiness = onNavigateToReadiness,
                onComplete = {
                    showMedtrumWizard = false
                    viewModel.refreshSensors()
                }
            )
        }
        return
    }

    if (showICanHealthWizard) {
        SensorSetupWithDemo(
            family = tk.glucodata.ui.components.SensorType.ICANHEALTH,
            demoAvailable = tk.glucodata.BuildConfig.SENSOR_DEMO && !restrictedLocked,
            onAdded = {
                showICanHealthWizard = false
                viewModel.refreshSensors()
            }
        ) {
            tk.glucodata.ui.setup.ICanHealthSetupWizard(
                onDismiss = { showICanHealthWizard = false },
                onNavigateToReadiness = onNavigateToReadiness,
                onComplete = {
                    showICanHealthWizard = false
                    viewModel.refreshSensors()
                }
            )
        }
        return
    }

    // MQ / Glutec Setup Wizard
    if (showMQWizard) {
        SensorSetupWithDemo(
            family = tk.glucodata.ui.components.SensorType.MQ,
            demoAvailable = tk.glucodata.BuildConfig.SENSOR_DEMO && !restrictedLocked,
            onAdded = {
                showMQWizard = false
                viewModel.refreshSensors()
            }
        ) {
            tk.glucodata.ui.setup.MQSetupWizard(
                onDismiss = { showMQWizard = false },
                onNavigateToReadiness = onNavigateToReadiness,
                onComplete = {
                    showMQWizard = false
                    viewModel.refreshSensors()
                },
            )
        }
        return
    }

    // Anytime / Yuwell CT3 Setup Wizard
    if (showAnytimeWizard) {
        SensorSetupWithDemo(
            family = tk.glucodata.ui.components.SensorType.ANYTIME,
            demoAvailable = tk.glucodata.BuildConfig.SENSOR_DEMO && !restrictedLocked,
            onAdded = {
                showAnytimeWizard = false
                viewModel.refreshSensors()
            }
        ) {
            tk.glucodata.ui.setup.AnytimeSetupWizard(
                onDismiss = { showAnytimeWizard = false },
                onNavigateToReadiness = onNavigateToReadiness,
                onComplete = {
                    showAnytimeWizard = false
                    viewModel.refreshSensors()
                },
            )
        }
        return
    }


    // Ottai Setup Wizard
    if (showOttaiWizard) {
        SensorSetupWithDemo(
            family = tk.glucodata.ui.components.SensorType.OTTAI,
            demoAvailable = tk.glucodata.BuildConfig.SENSOR_DEMO && !restrictedLocked,
            onAdded = {
                showOttaiWizard = false
                viewModel.refreshSensors()
            }
        ) {
            tk.glucodata.ui.setup.OttaiSetupWizard(
                onDismiss = { showOttaiWizard = false },
                onComplete = {
                    showOttaiWizard = false
                    viewModel.refreshSensors()
                },
            )
        }
        return
    }

    // Use Box instead of Scaffold to avoid double padding from parent nav
    Box(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        if (pageCount == 0) {
            // Show sensor selection cards for empty state
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = TabScreenDefaults.Gutter)
                    .padding(bottom = TabScreenDefaults.BottomPadding)
            ) {
                Spacer(modifier = Modifier.height(TabScreenDefaults.Gutter))
                TabScreenHeader(title = stringResource(R.string.sensors_title))
                if (!restrictedLocked) {
                    SensorsCgmReadinessBanner(onOpenReadiness = onNavigateToReadiness)
                }
                Spacer(modifier = Modifier.height(panelPadding))
                if (canAddSensor) {
                    tk.glucodata.ui.components.SensorsEmptyState(
                        onSensorSelected = openWizard,
                        allowedTypes = allowedSensorTypes,
                    )
                } else {
                    tk.glucodata.ui.restricted.RestrictedSensorsLockedState(
                        onUnlock = { requestFullMode {} },
                    )
                }
                Spacer(modifier = Modifier.height(panelPadding))
            }
        } else {
            val pager = androidx.compose.foundation.pager.rememberPagerState(
                initialPage = sensors.indexOfFirst { it.isActive }.coerceAtLeast(0),
                pageCount = { pageCount }
            )
            val carouselScope = rememberCoroutineScope()
            val carouselSwipe = if (pageCount > 1) {
                Modifier.pointerInput(pager) {
                    var distance = 0f
                    val threshold = 36.dp.toPx()
                    detectHorizontalDragGestures(
                        onDragStart = { distance = 0f },
                        onHorizontalDrag = { _, amount -> distance += amount },
                        onDragEnd = {
                            if (kotlin.math.abs(distance) >= threshold && pager.pageCount > 1) {
                                val direction = if (distance < 0f) 1 else -1
                                val target = (pager.settledPage + direction).coerceIn(0, pager.pageCount - 1)
                                carouselScope.launch { pager.animateScrollToPage(target) }
                            }
                        },
                    )
                }
            } else Modifier
            var logExpanded by rememberSaveable { mutableStateOf(false) }
            val sensorListState = rememberLazyListState()
            // LazyColumn with header that scrolls
            LazyColumn(
                state = sensorListState,
                modifier = Modifier.fillMaxSize().then(carouselSwipe),
                verticalArrangement = Arrangement.spacedBy(0.dp),
                contentPadding = TabScreenDefaults.contentPadding()
            ) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(start = TabScreenDefaults.Gutter, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FontScaleCap {
                            Text(
                                text = stringResource(if (pageCount == 1) R.string.sensor else R.string.sensors_title),
                                style = if (compactLayout) MaterialTheme.typography.headlineMedium
                                    else MaterialTheme.typography.displaySmall,
                                modifier = Modifier.semantics { heading() },
                                maxLines = 1,
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            sensors.getOrNull(pager.settledPage)?.let { sensor ->
                                SensorHeaderModel(sensor, singleSensor = pageCount == 1)
                            }
                            if (pageCount > 1) {
                                val current = pager.settledPage.coerceIn(0, pageCount - 1)
                                Row(
                                    modifier = Modifier.widthIn(max = 144.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                        repeat(pageCount) { index ->
                                            val selected = index == current
                                            IconButton(
                                                onClick = {
                                                    carouselScope.launch {
                                                        if (index in 0 until pager.pageCount) pager.animateScrollToPage(index)
                                                    }
                                                },
                                                modifier = Modifier.weight(1f).height(24.dp).semantics {
                                                    contentDescription = "${index + 1} / $pageCount"
                                                    this.selected = selected
                                                }
                                            ) {
                                                Box(
                                                    Modifier.size(width = if (selected) 12.dp else 4.dp, height = 4.dp)
                                                        .background(
                                                            if (selected) MaterialTheme.colorScheme.primary
                                                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                                            CircleShape
                                                        )
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        "${current + 1} / $pageCount",
                                        modifier = Modifier.padding(start = 4.dp),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            }
                        }
                        if (canAddSensor) {
                            val label = stringResource(R.string.add_sensor)
                            IconButtonTooltip(label) {
                                IconButton(onClick = onAddSensor, shapes = appIconButtonShapes()) {
                                    Icon(
                                        imageVector = Symbols.AddFilled,
                                        contentDescription = label,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
                if (!restrictedLocked) {
                    item {
                        SensorsCgmReadinessBanner(
                            modifier = Modifier.padding(bottom = panelPadding),
                            onOpenReadiness = onNavigateToReadiness
                        )
                    }
                }
                if (!restrictedLocked && tk.glucodata.BuildConfig.SENSOR_DEMO &&
                    sensors.getOrNull(pager.settledPage)?.displayName?.startsWith("DEMO-") == true) {
                    item { DemoWaveSpeed() }
                }
                if (pageCount > 0) item {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val nextCardPeek = if (pageCount > 1) (maxWidth * 0.06f).coerceIn(12.dp, 24.dp) else 0.dp
                        androidx.compose.foundation.pager.HorizontalPager(
                            state = pager, key = { pageKeys.getOrNull(it) ?: "pending-page:$it" },
                            verticalAlignment = Alignment.Top,
                            pageSpacing = 6.dp,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(end = nextCardPeek)
                        ) { page ->
                            val sensor = sensors.getOrNull(page) ?: return@HorizontalPager
                            FontScaleCap {
                                // The same card either way; restricted, it keeps only what describes
                                // the sensor (see SensorCard's restricted parameter).
                                SensorCard(
                                    sensor,
                                    viewModel,
                                    sensorCount = sensors.size,
                                    onNavigateToMqAccount = onNavigateToMqAccount,
                                    restricted = restrictedLocked,
                                    allowDisconnect = restricted.config.allowSensorChange,
                                )
                            }
                        }
                    }
                }
                if (!restrictedLocked && sensors.isNotEmpty()) item(key = "sensor-connection-log") {
                    val density = LocalDensity.current
                    val remainingHeight by remember(sensorListState, density) {
                        derivedStateOf {
                            val layout = sensorListState.layoutInfo
                            val panel = layout.visibleItemsInfo.firstOrNull { it.key == "sensor-connection-log" }
                            val bottom = layout.viewportEndOffset - layout.afterContentPadding
                            val top = maxOf(panel?.offset ?: bottom, layout.viewportStartOffset)
                            with(density) { (bottom - top).coerceAtLeast(0).toDp() }
                        }
                    }
                    sensors.getOrNull(pager.settledPage)?.let { sensor ->
                        SensorConnectionLogPanel(
                            sensor = sensor,
                            expanded = logExpanded,
                            onExpandedChange = { logExpanded = it },
                            modifier = if (logExpanded) Modifier.height(remainingHeight.coerceAtLeast(140.dp)) else Modifier,
                        )
                    }
                }

            }
        }
        

    }
}


@Composable
private fun SensorSetupWithDemo(
    family: tk.glucodata.ui.components.SensorType,
    demoAvailable: Boolean,
    onAdded: () -> Unit,
    content: @Composable () -> Unit
) {
    if (!demoAvailable) {
        content()
        return
    }

    var chooseModel by remember(family) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) { content() }
        TextButton(onClick = { chooseModel = true }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text(stringResource(R.string.sensor_demo_add))
        }
    }

    if (chooseModel) {
        AlertDialog(
            onDismissRequest = { chooseModel = false },
            title = { Text(stringResource(R.string.sensor_demo_add)) },
            text = {
                Column {
                    DemoWaveSpeed()
                    DemoSensorModels.models.filter { it.family == family }.forEach { model ->
                        TextButton(onClick = {
                            chooseModel = false
                            tk.glucodata.DemoGlucoseSource.addFamily(model.id, model.days)
                            onAdded()
                        }) { Text(stringResource(model.type.labelRes)) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { chooseModel = false }) { Text(stringResource(R.string.close)) }
            }
        )
    }
}


@Composable
private fun DemoWaveSpeed() {
    val source = tk.glucodata.DemoGlucoseSource
    val options = source.cycleOptions
    var index by remember { mutableStateOf(options.indexOf(source.cycleMinutes)) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(stringResource(R.string.demo_wave_period, options[index]),style = MaterialTheme.typography.bodyMedium)
        Slider(value = index.toFloat(), onValueChange = { index = Math.round(it) },
            valueRange = 0f..options.lastIndex.toFloat(), steps = options.size - 2,
            onValueChangeFinished = { source.setCycleMinutes(options[index]) })
    }
}

@Composable
private fun SensorHeaderModel(sensor: tk.glucodata.ui.viewmodel.SensorInfo, singleSensor: Boolean) {
    val type = when (sensor.vendor) {
        tk.glucodata.SensorVendor.ABBOTT -> tk.glucodata.ui.components.SensorType.LIBRE
        tk.glucodata.SensorVendor.SIBIONICS -> tk.glucodata.ui.components.SensorType.SIBIONICS
        tk.glucodata.SensorVendor.DEXCOM -> tk.glucodata.ui.components.SensorType.DEXCOM
        tk.glucodata.SensorVendor.ROCHE -> tk.glucodata.ui.components.SensorType.ACCUCHEK
        tk.glucodata.SensorVendor.MICROTECH -> tk.glucodata.ui.components.SensorType.AIDEX
        tk.glucodata.SensorVendor.SINOCARE -> tk.glucodata.ui.components.SensorType.ICANHEALTH
        tk.glucodata.SensorVendor.GLUTEC -> tk.glucodata.ui.components.SensorType.MQ
        tk.glucodata.SensorVendor.YUWELL -> tk.glucodata.ui.components.SensorType.ANYTIME
        tk.glucodata.SensorVendor.OTTAI -> tk.glucodata.ui.components.SensorType.OTTAI
        tk.glucodata.SensorVendor.ISENS -> tk.glucodata.ui.components.SensorType.CARESENS_AIR
        tk.glucodata.SensorVendor.MEDTRUM -> tk.glucodata.ui.components.SensorType.MEDTRUM
        else -> null
    }
    val model = sensor.sensorType
    val name = when (model) {
        tk.glucodata.SensorTypeName.LIBRE_2, tk.glucodata.SensorTypeName.LIBRE_3 ->
            "FreeStyle " + stringResource(model.labelRes)
        tk.glucodata.SensorTypeName.UNKNOWN -> {
            val option = tk.glucodata.ui.components.sensorTypeOptions.firstOrNull { it.type == type } ?: return
            stringResource(option.titleRes)
        }
        else -> stringResource(model.labelRes)
    }
    Row(
        modifier = Modifier.widthIn(max = if (singleSensor) 192.dp else 144.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (type != null) {
            tk.glucodata.ui.components.SensorArtTile(
                type = type,
                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                tileSize = if (singleSensor) 44.dp else 34.dp,
                frame = false,
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            )
        }
        Text(
            text = name,
            style = if (singleSensor) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelMedium,
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
    }
}
