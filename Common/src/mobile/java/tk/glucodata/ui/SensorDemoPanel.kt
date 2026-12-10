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
import kotlinx.coroutines.delay
import tk.glucodata.Applic
import tk.glucodata.R
import tk.glucodata.ui.components.sensorTypeOptions
import tk.glucodata.DemoGlucoseSource

/** Purely visual fixtures. No sensor registration, BLE or reading repository. */
@Composable
internal fun SensorDemoPanel() {
    var open by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(intArrayOf()) }
    var pick by remember { mutableStateOf(false) }
    var historySensor by rememberSaveable { mutableStateOf<Int?>(null) }
    var step by rememberSaveable { mutableIntStateOf(0) }
    var activeSensor by remember { mutableStateOf(DemoGlucoseSource.selectedSensor) }
    TextButton(onClick = { open = true }) { Text(stringResource(R.string.sensor_demo_title)) }
    if (!open) return
    LaunchedEffect(selected.isNotEmpty()) {
        while (selected.isNotEmpty()) {
            delay(5_000)
            step++
        }
    }
    val isMmol = Applic.unit == 1
    val scale = if (isMmol) 18.0182f else 1f
    var statisticsSensor by rememberSaveable { mutableStateOf<Int?>(null) }
    statisticsSensor?.let { index ->
        val targets = tk.glucodata.ui.stats.StatsTargets()
        val summary = remember(index, step) {
            val values = List(288) { demoGlucose(index, step - it).toFloat() }
            tk.glucodata.ui.stats.StatsSummary(
                readingCount = values.size,
                avgMgDl = values.average().toFloat(),
                tir = tk.glucodata.ui.stats.StatsAnalytics.timeInRange(values, targets)
            )
        }
        var band by remember(index) { mutableStateOf<tk.glucodata.ui.stats.TirBand?>(null) }
        val reportEnd = remember(index) { System.currentTimeMillis() }
        val reportStart = reportEnd - 287 * 300_000L
        val reportRange = remember(reportEnd) { tk.glucodata.ui.stats.StatsDateRange(reportStart, reportEnd) }
        val reportRequest = remember(reportRange) {
            tk.glucodata.ui.stats.StatsExportRequest(
                reportDays = 1,
                customDateRange = reportRange,
                patientInfo = tk.glucodata.ui.stats.StatsReportExporter.PatientInfo(name = "DEMO"),
                options = tk.glucodata.ui.stats.StatsReportExporter.ReportOptions.forPreset(
                    tk.glucodata.ui.stats.StatsReportExporter.ReportPreset.AGP_SUMMARY
                )
            )
        }
        AlertDialog(
            onDismissRequest = { statisticsSensor = null },
            title = { Text("DEMO · " + stringResource(sensorTypeOptions[index].titleRes)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    tk.glucodata.ui.stats.GlycemicOverviewCard(
                        summary = summary,
                        targets = targets,
                        unit = if (isMmol) tk.glucodata.ui.stats.GlucoseUnit.MMOL else tk.glucodata.ui.stats.GlucoseUnit.MGDL,
                        selectedRange = null,
                        selectedBand = band,
                        onBandSelected = { band = it }
                    )
                    tk.glucodata.ui.stats.ReportPagePreview(reportRequest) {
                        val readings = List(288) { position ->
                            GlucosePoint(
                                value = demoGlucose(index, position - 287).toFloat(),
                                time = "",
                                timestamp = reportStart + position * 300_000L
                            )
                        }
                        val values = readings.map { it.value }
                        tk.glucodata.ui.stats.StatsUiState(
                            activeRange = reportRange,
                            targets = targets,
                            unit = if (isMmol) tk.glucodata.ui.stats.GlucoseUnit.MMOL else tk.glucodata.ui.stats.GlucoseUnit.MGDL,
                            summary = tk.glucodata.ui.stats.StatsSummary(
                                readingCount = values.size,
                                avgMgDl = values.average().toFloat(),
                                firstTimestamp = reportStart,
                                lastTimestamp = reportEnd,
                                tir = tk.glucodata.ui.stats.StatsAnalytics.timeInRange(values, targets)
                            ),
                            readings = readings,
                            isLoading = false
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { statisticsSensor = null }) { Text(stringResource(R.string.close)) }
            }
        )
        return
    }
    historySensor?.let { index ->
        val readings = remember(index, step, scale) {
            val now = System.currentTimeMillis()
            List(24 * 12) { position ->
                val age = 24 * 12 - 1 - position
                val value = demoGlucose(index, step - age) / scale
                GlucosePoint(value, "", now - age * 300_000L, rawValue = value)
            }
        }
        Dialog(onDismissRequest = { historySensor = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) {
                DemoDashboard(readings, isMmol, stringResource(sensorTypeOptions[index].titleRes)) {
                    historySensor = null
                }
            }
        }
        return
    }
    fun close() { pick = false; open = false }
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text(stringResource(R.string.sensor_demo_title)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.sensor_demo_description))
                selected.forEach { index ->
                    val option = sensorTypeOptions[index]
                    val value = demoGlucose(index, step)
                    val arrow = when {
                        value > demoGlucose(index, step - 1) -> "↗"
                        value < demoGlucose(index, step - 1) -> "↘"
                        else -> "→"
                    }
                    val reading = if (Applic.unit == 1) String.format(java.util.Locale.getDefault(), "%.1f mmol/L", value / 18.0182)
                        else "$value mg/dL"
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(stringResource(option.titleRes))
                            Text("$reading  $arrow", style = MaterialTheme.typography.titleLarge)
                            TextButton(onClick = {
                                activeSensor = if (activeSensor == index) null else index
                                DemoGlucoseSource.select(activeSensor)
                            }) {
                                Text(if (activeSensor == index) "DEMO ⏹" else "DEMO ▶")
                            }
                            TextButton(onClick = { statisticsSensor = index }) {
                                Text(stringResource(R.string.sensor_demo_statistics))
                            }
                            TextButton(onClick = { historySensor = index }) {
                                Text(stringResource(R.string.sensor_demo_history))
                            }
                            TextButton(onClick = { selected = selected.filter { it != index }.toIntArray()
                                if (activeSensor == index) {
                                    activeSensor = null
                                    DemoGlucoseSource.select(null)
                                } }) {
                                Text(stringResource(R.string.sensor_demo_remove))
                            }
                        }
                    }
                }
                Box {
                    TextButton(onClick = { pick = true }, enabled = selected.size < sensorTypeOptions.size) {
                        Text(stringResource(R.string.add_sensor))
                    }
                    DropdownMenu(expanded = pick, onDismissRequest = { pick = false }) {
                        sensorTypeOptions.forEachIndexed { index, option ->
                            if (index !in selected) DropdownMenuItem(text = { Text(stringResource(option.titleRes)) },
                                onClick = { selected += index; pick = false })
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = ::close) { Text(stringResource(R.string.close)) } }
    )
}

private fun demoGlucose(sensor: Int, step: Int): Int =
    DemoGlucoseSource.sample(sensor, step.toLong())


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
