package tk.glucodata.ui.designsystem

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import tk.glucodata.R
import tk.glucodata.alerts.AlertType
import tk.glucodata.ui.AlarmSeverity

internal enum class AlarmSample(val title: Int, val severity: AlarmSeverity) {
    LOW(AlertType.LOW.nameResId, AlarmSeverity.LOW),
    HIGH(AlertType.HIGH.nameResId, AlarmSeverity.HIGH),
    BASAL(R.string.basal_title, AlarmSeverity.LOW)
}

@Composable
internal fun Personalization(model: tk.glucodata.ui.viewmodel.DashboardViewModel, close: () -> Unit) {
    var alarm by rememberSaveable { mutableStateOf(AlarmSample.LOW) }
    val labels = stringArrayResource(R.array.design_areas)
    var draft by rememberSaveable(stateSaver = Saver<Map<Area,Skin>,String>(
        save = { Design.encode(it) }, restore = { runCatching { Design.decode(it).first }.getOrNull() }
    )) { mutableStateOf(Design.styles) }
    var accent by rememberSaveable { mutableStateOf(Design.accent) }
    var selected by rememberSaveable { mutableStateOf(Area.APP) }
    val skin = draft[selected] ?: draft[Area.APP] ?: Skin.CLASSIC
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var message by remember { mutableIntStateOf(0) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val text = Design.encode(draft, accent)
            message = withContext(Dispatchers.IO) {
                runCatching { requireNotNull(resolver.openOutputStream(uri,"wt")).bufferedWriter().use { it.write(text) } }
                    .fold({ R.string.design_saved }, { R.string.design_error })
            }
        }
    }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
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
                    Design.decode(bytes.decodeToString())
                }
            }
            result.onSuccess { draft = it.first; accent = it.second; selected = Area.APP; message = 0 }
                .onFailure { message = R.string.design_error }
        }
    }
    AlertDialog(onDismissRequest=close,title={ Text(stringResource(R.string.design_title)) },
        text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                var menu by remember { mutableStateOf(false) }
                Box {
                    OutlinedButton(onClick={ menu=true },modifier=Modifier.fillMaxWidth()) { Text(labels[selected.ordinal] + " ▾") }
                    DropdownMenu(expanded=menu,onDismissRequest={ menu=false }) {
                        Area.entries.forEach { area ->
                            DropdownMenuItem(text={ Text(labels[area.ordinal]) },onClick={ selected=area; menu=false })
                        }
                    }
                }
                if (selected == Area.ALARMS) {
                    var expanded by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(alarm.title) + " ▾")
                        }
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            AlarmSample.entries.forEach { option ->
                                DropdownMenuItem(text = { Text(stringResource(option.title)) },
                                    onClick = { alarm = option; expanded = false })
                            }
                        }
                    }
                }
                val preview = if (selected == Area.ALARMS)
                    alarmColors(skin, tk.glucodata.ui.severityColorScheme(alarm.severity))
                else areaPalette(selected,skin,accent)
                MaterialTheme(colorScheme=preview,shapes=skin.shapes(),typography=skin.typography()) {
                    CompositionLocalProvider(LocalSkin provides skin) {
                        StylePreview(selected, skin, model, alarm)
                    }
                }
                var choices by remember { mutableStateOf(false) }
                val inherited = selected != Area.APP && selected !in draft
                Box {
                    OutlinedButton(onClick={ choices=true },modifier=Modifier.fillMaxWidth()) {
                        val prefix = if (inherited) stringResource(R.string.design_inherit) + " · " else ""
                        Text(prefix + skin.label + " ▾")
                    }
                    DropdownMenu(expanded=choices,onDismissRequest={ choices=false }) {
                        if (selected != Area.APP) DropdownMenuItem(
                            text={ Text(stringResource(R.string.design_inherit)) },
                            onClick={ draft=draft-selected; choices=false; message=0 })
                        Skin.entries.forEach { option ->
                            DropdownMenuItem(text={ Text(option.label) },
                                onClick={ draft=draft+(selected to option); choices=false; message=0 })
                        }
                    }
                }
                if (skin == Skin.AMOLED && !LocalBaseDark.current) {
                    Text(stringResource(R.string.design_amoled_dark), style = MaterialTheme.typography.bodySmall)
                }
                if (selected == Area.APP) {
                    if (skin == Skin.CONTRAST) Text(stringResource(R.string.design_contrast_accent))
                    else AccentPicker(accent, LocalBaseDark.current || skin == Skin.AMOLED) {
                        accent = it
                        message = 0
                    }
                }
                TextButton(onClick={ draft=emptyMap(); accent=Accent.DEFAULT; selected=Area.APP; message=0 }) {
                    Text(stringResource(R.string.design_reset))
                }
                Row {
                    TextButton(onClick={ load.launch(arrayOf("application/json","text/plain")) }) { Text(stringResource(R.string.design_load)) }
                    TextButton(onClick={ export.launch("GlucoKin.json") }) { Text(stringResource(R.string.export)) }
                }
                if (message != 0) Text(stringResource(message))
            }
        },confirmButton={ TextButton(onClick={ Design.save(draft, accent); close() }) { Text(stringResource(R.string.save)) } },
        dismissButton={ TextButton(onClick=close) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun AccentPicker(value: Accent, dark: Boolean, select: (Accent) -> Unit) {
    val labels = stringArrayResource(R.array.design_accents)
    var open by remember { mutableStateOf(false) }
    Text(stringResource(R.string.design_accent), style = MaterialTheme.typography.labelLarge)
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            AccentSwatch(value, dark)
            Text(labels[value.ordinal] + " ▾")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Accent.entries.forEach { option ->
                DropdownMenuItem(
                    leadingIcon = { AccentSwatch(option, dark) },
                    text = { Text(labels[option.ordinal]) },
                    onClick = { select(option); open = false }
                )
            }
        }
    }
}

@Composable
private fun AccentSwatch(option: Accent, dark: Boolean) {
    if (option != Accent.DEFAULT) {
        Surface(modifier = Modifier.size(20.dp), color = option.color(dark),
            shape = androidx.compose.foundation.shape.CircleShape) {}
        Spacer(Modifier.width(8.dp))
    }
}
