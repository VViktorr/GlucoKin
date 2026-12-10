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
internal fun DemoSensorCard(family: Int, revision: Long) {
    val option = sensorTypeOptions.first { it.type.ordinal == family }
    val title = stringResource(option.titleRes)
    var historyOpen by rememberSaveable { mutableStateOf(false) }
    val historyDays = when (option.type) {
        tk.glucodata.ui.components.SensorType.LIBRE -> 14
        tk.glucodata.ui.components.SensorType.DEXCOM -> 10
        else -> 7
    }
    val current = remember(revision, family, historyOpen) {
        DemoGlucoseSource.resolve(family, historyDays = if (historyOpen) historyDays else 1)
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("DEMO · $title", style = MaterialTheme.typography.titleLarge)
            current?.snapshot?.let { Text(it.primaryStr, style = MaterialTheme.typography.headlineMedium) }
            TextButton(onClick = { DemoGlucoseSource.select(family) }, enabled = DemoGlucoseSource.selectedSensor != family) {
                Text(stringResource(R.string.sensor_demo_primary))
            }
            TextButton(onClick = { historyOpen = true }) { Text(stringResource(R.string.sensor_demo_history)) }
            TextButton(onClick = { DemoGlucoseSource.removeFamily(family) }) { Text(stringResource(R.string.sensor_demo_remove)) }
        }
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
