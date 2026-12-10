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
    var step by rememberSaveable { mutableIntStateOf(0) }
    TextButton(onClick = { open = true }) { Text(stringResource(R.string.sensor_demo_title)) }
    if (!open) return
    LaunchedEffect(selected.isNotEmpty()) {
        while (selected.isNotEmpty()) {
            delay(5_000)
            step++
        }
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
                    fun sample(t: Int) = (94 + index * 6 + 23 * sin(t * .17 + index)).roundToInt()
                    val value = sample(step)
                    val arrow = when {
                        value > sample(step - 1) -> "↗"
                        value < sample(step - 1) -> "↘"
                        else -> "→"
                    }
                    val reading = if (Applic.unit == 1) String.format(java.util.Locale.getDefault(), "%.1f mmol/L", value / 18.0182)
                        else "$value mg/dL"
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(stringResource(option.titleRes))
                            Text("$reading  $arrow", style = MaterialTheme.typography.titleLarge)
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
