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
import kotlin.math.roundToInt
import kotlin.math.sin

/** Purely visual fixtures. No sensor registration, BLE or reading repository. */
@Composable
internal fun SensorDemoPanel() {
    var open by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(intArrayOf()) }
    var pick by remember { mutableStateOf(false) }
    var historySensor by rememberSaveable { mutableStateOf<Int?>(null) }
    var step by rememberSaveable { mutableIntStateOf(0) }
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
                    title = "DEMO · " + stringResource(sensorTypeOptions[index].titleRes),
                    onBack = { historySensor = null },
                    showTransferActions = false,
                    timelineExtents = tk.glucodata.data.TimelineExtents(
                        readings.first().timestamp, readings.last().timestamp, readings.size
                    )
                )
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
                            TextButton(onClick = { historySensor = index }) {
                                Text(stringResource(R.string.sensor_demo_history))
                            }
                            TextButton(onClick = { selected = selected.filter { it != index }.toIntArray() }) {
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
    (94 + sensor * 6 + 23 * sin(step * .17 + sensor)).roundToInt()
