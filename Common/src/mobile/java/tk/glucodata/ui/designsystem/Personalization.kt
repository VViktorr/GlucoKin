package tk.glucodata.ui.designsystem

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import tk.glucodata.R
import tk.glucodata.ui.phoneColorScheme

@Composable
internal fun Personalization(close: () -> Unit) {
    val labels = stringArrayResource(R.array.design_areas)
    var draft by remember { mutableStateOf(Design.styles) }
    var selected by remember { mutableStateOf(Area.APP) }
    val skin = draft[selected] ?: draft[Area.APP] ?: Skin.CLASSIC
    val dark = LocalBaseDark.current || skin == Skin.AMOLED
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var message by remember { mutableIntStateOf(0) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val text = Design.encode(draft)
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
            result.onSuccess { draft = it; selected = Area.APP; message = 0 }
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
                val preview = if (selected == Area.ALARMS)
                    alarmColors(skin, tk.glucodata.ui.severityColorScheme(tk.glucodata.ui.AlarmSeverity.LOW))
                else skin.palette(phoneColorScheme(dark),dark)
                MaterialTheme(colorScheme=preview,shapes=skin.shapes(),typography=skin.typography()) {
                    Surface(color=preview.surfaceContainerHigh,contentColor=preview.onSurface,shape=MaterialTheme.shapes.large) {
                        Column(Modifier.fillMaxWidth().padding(skin.spacing)) {
                            Text(labels[selected.ordinal],style=MaterialTheme.typography.labelMedium,color=preview.onSurfaceVariant)
                            Text(skin.label,style=MaterialTheme.typography.titleLarge)
                            LinearProgressIndicator(progress={ .68f },modifier=Modifier.fillMaxWidth().padding(top=14.dp))
                        }
                    }
                }
                if (selected != Area.APP) FilterChip(selected=selected !in draft,
                    onClick={ draft=draft-selected },label={ Text(stringResource(R.string.design_inherit)) })
                Skin.entries.forEach { option ->
                    FilterChip(selected=(draft[selected] ?: if (selected==Area.APP) Skin.CLASSIC else null)==option,
                        onClick={ draft=draft+(selected to option) },label={ Text(option.label) },modifier=Modifier.fillMaxWidth())
                }
                Row {
                    TextButton(onClick={ load.launch(arrayOf("application/json","text/plain")) }) { Text(stringResource(R.string.design_load)) }
                    TextButton(onClick={ export.launch("GlucoKin.json") }) { Text(stringResource(R.string.export)) }
                }
                if (message != 0) Text(stringResource(message))
            }
        },confirmButton={ TextButton(onClick={ Design.save(draft); close() }) { Text(stringResource(R.string.save)) } },
        dismissButton={ TextButton(onClick=close) { Text(stringResource(R.string.cancel)) } })
}
