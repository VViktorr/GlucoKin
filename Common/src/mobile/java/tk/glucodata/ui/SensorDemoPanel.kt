package tk.glucodata.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import tk.glucodata.R
import tk.glucodata.ui.components.sensorTypeOptions
import tk.glucodata.DemoGlucoseSource

@Composable
internal fun DemoSensorCard(
    family: Int,
    revision: Long,
    viewModel: tk.glucodata.ui.viewmodel.SensorViewModel,
    sensorCount: Int
) {
    val option = sensorTypeOptions.first { it.type.ordinal == family }
    val title = stringResource(option.titleRes)
    var historyOpen by rememberSaveable { mutableStateOf(false) }
    var paused by rememberSaveable { mutableStateOf(false) }
    var mode by rememberSaveable { mutableIntStateOf(0) }
    val (vendor, model) = demoModel(option.type)
    val historyDays = when (model) {
        tk.glucodata.SensorTypeName.LIBRE_2 -> 14
        tk.glucodata.SensorTypeName.DEXCOM_G7 -> 10
        else -> 7
    }
    val current = remember(revision, family, historyOpen) {
        DemoGlucoseSource.resolve(family, historyDays = if (historyOpen) historyDays else 1)
    }
    val start = remember(family) { System.currentTimeMillis() - 3 * 86_400_000L }
    val end = start + historyDays * 86_400_000L
    val format = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
    val serial = "DEMO-${family + 1}"
    val sensor = tk.glucodata.ui.viewmodel.SensorInfo(
        serial = serial, displayName = "DEMO · $title", deviceAddress = "",
        connectionStatus = "DEMO", starttime = format.format(java.util.Date(start)),
        streaming = !paused, paused = paused, rssi = -58, dataptr = 0L,
        officialEnd = format.format(java.util.Date(end)), expectedEnd = format.format(java.util.Date(end)),
        viewMode = mode, autoResetDays = historyDays, isSibionics = vendor == tk.glucodata.SensorVendor.SIBIONICS,
        isSibionics2 = false, isAidex = model == tk.glucodata.SensorTypeName.AIDEX_LINX,
        isMq = model == tk.glucodata.SensorTypeName.MQ,
        isIcan = model == tk.glucodata.SensorTypeName.ICAN_I3,
        isAnytime = model == tk.glucodata.SensorTypeName.ANYTIME,
        isMedtrum = model == tk.glucodata.SensorTypeName.MEDTRUM_EASYSENSE,
        startMs = start, officialEndMs = end, expectedEndMs = end,
        customCalEnabled = false, customCalIndex = 0, customCalAutoReset = false,
        supportsDisplayModes = true, supportsManualCalibration = true, supportsClearCalibration = true,
        isActive = DemoGlucoseSource.selectedSensor == family, isSelectedForDisplay = true,
        vendor = vendor, sensorType = model,
        hasLibreHistoryLane = model == tk.glucodata.SensorTypeName.LIBRE_2,
        isLibre2Gen1 = model == tk.glucodata.SensorTypeName.LIBRE_2
    )
    Column {
        SensorCard(sensor, viewModel, sensorCount = sensorCount, demo = DemoSensorCardActions(
            reading = current?.snapshot?.takeUnless { paused },
            makePrimary = { DemoGlucoseSource.select(family) },
            togglePaused = {
                paused = !paused
                if (paused && DemoGlucoseSource.selectedSensor == family) DemoGlucoseSource.select(null)
                if (!paused) DemoGlucoseSource.select(family)
            },
            setViewMode = { mode = it }
        ))
        TextButton(onClick = { historyOpen = true }) { Text(stringResource(R.string.sensor_demo_history)) }
        TextButton(onClick = { DemoGlucoseSource.removeFamily(family) }) { Text(stringResource(R.string.sensor_demo_remove)) }
    }
    if (historyOpen && current != null) {
        Dialog(onDismissRequest = { historyOpen = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) {
                DemoDashboard(current.points.map { GlucosePoint(it.value, "", it.timestamp, rawValue = it.rawValue) },
                    current.snapshot.isMmol, title) { historyOpen = false }
            }
        }
    }
}

private fun demoModel(type: tk.glucodata.ui.components.SensorType): Pair<tk.glucodata.SensorVendor, tk.glucodata.SensorTypeName> {
    return when (type) {
        tk.glucodata.ui.components.SensorType.LIBRE -> tk.glucodata.SensorVendor.ABBOTT to tk.glucodata.SensorTypeName.LIBRE_2
        tk.glucodata.ui.components.SensorType.DEXCOM -> tk.glucodata.SensorVendor.DEXCOM to tk.glucodata.SensorTypeName.DEXCOM_G7
        tk.glucodata.ui.components.SensorType.SIBIONICS -> tk.glucodata.SensorVendor.SIBIONICS to tk.glucodata.SensorTypeName.SIBIONICS_GS1
        tk.glucodata.ui.components.SensorType.ACCUCHEK -> tk.glucodata.SensorVendor.ROCHE to tk.glucodata.SensorTypeName.ACCUCHEK_SMARTGUIDE
        tk.glucodata.ui.components.SensorType.CARESENS_AIR -> tk.glucodata.SensorVendor.ISENS to tk.glucodata.SensorTypeName.CARESENS_AIR
        tk.glucodata.ui.components.SensorType.AIDEX -> tk.glucodata.SensorVendor.MICROTECH to tk.glucodata.SensorTypeName.AIDEX_LINX
        tk.glucodata.ui.components.SensorType.ICANHEALTH -> tk.glucodata.SensorVendor.SINOCARE to tk.glucodata.SensorTypeName.ICAN_I3
        tk.glucodata.ui.components.SensorType.MQ -> tk.glucodata.SensorVendor.GLUTEC to tk.glucodata.SensorTypeName.MQ
        tk.glucodata.ui.components.SensorType.ANYTIME -> tk.glucodata.SensorVendor.YUWELL to tk.glucodata.SensorTypeName.ANYTIME
        tk.glucodata.ui.components.SensorType.OTTAI -> tk.glucodata.SensorVendor.OTTAI to tk.glucodata.SensorTypeName.OTTAI_CGM
        tk.glucodata.ui.components.SensorType.MEDTRUM -> tk.glucodata.SensorVendor.MEDTRUM to tk.glucodata.SensorTypeName.MEDTRUM_EASYSENSE
    }
}

@Composable
internal fun DemoDashboard(
    readings: List<GlucosePoint>,
    isMmol: Boolean,
    sensorLabel: String,
    onBack: () -> Unit
) {
    val scale = if (isMmol) 18.0182f else 1f
    HistoryBrowseScreen(
        glucoseHistory = readings,
        unit = if (isMmol) "mmol/L" else "mg/dL",
        viewMode = 0,
        sensorId = "",
        graphLow = 40f / scale,
        graphHigh = 300f / scale,
        targetLow = 70f / scale,
        targetHigh = 180f / scale,
        graphSmoothingMinutes = 0,
        evaluationSmoothingMinutes = 0,
        graphCollapseMinutes = 0,
        previewWindowMode = 0,
        calibrations = emptyList(),
        title = "DEMO · " + sensorLabel,
        onBack = onBack,
        showTransferActions = false,
        timelineExtents = tk.glucodata.data.TimelineExtents(
            readings.first().timestamp, readings.last().timestamp, readings.size
        )
    )
}
