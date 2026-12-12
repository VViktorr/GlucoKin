package tk.glucodata.ui.journal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tk.glucodata.R
import tk.glucodata.data.journal.JournalRepository
import tk.glucodata.ui.alerts.AddCustomAlertButton
import tk.glucodata.ui.alerts.ExpandableAlarmCard
import tk.glucodata.ui.symbols.Symbols

@Composable
internal fun ActiveBasalPlans(target: Long?) {
    val context = LocalContext.current
    val presets by remember { JournalRepository().observeInsulinPresets() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val basal = remember(presets) { presets.filter { !it.isArchived && isDailyBasal(it) } }
    var revision by remember { mutableIntStateOf(0) }
    val plans = remember(revision, target) {
        BasalReminder.savedPlans(context).sortedWith(compareBy({ it.medication }, { it.id != target }, { it.name }, { it.minute }))
    }
    var picker by rememberSaveable { mutableStateOf(false) }
    var insulinOnly by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    var newMedicine by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf<Long?>(null) }
    val restricted by tk.glucodata.RestrictedMode.state.collectAsStateWithLifecycle()
    if (restricted.locked) return
    fun choose(onlyInsulin: Boolean) {
        insulinOnly = onlyInsulin
        picker = true
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (plans.none { !it.medication }) {
            ExpandableAlarmCard(
                title = stringResource(R.string.basal_title), subtitle = stringResource(R.string.medication_choose_insulin),
                icon = Symbols.VaccinesFilled, accentColor = MaterialTheme.colorScheme.primary,
                isExpanded = false, onExpand = { choose(true) }, enabled = false,
                onToggle = {}, toggleEnabled = false
            ) {}
        }
        for (plan in plans) key(plan.id) {
            val canEdit = plan.medication || basal.any { it.id == plan.id }
            BasalAlarmCard(plan, plan.id == target, BasalReminder.plan(context, plan.id) != null,
                toggle = { BasalReminder.setEnabled(context, plan, it); revision++ },
                edit = if (canEdit) ({ editing = plan.id }) else null,
                remove = { deleting = plan.id })
        }
        AddCustomAlertButton(stringResource(R.string.medication_add)) { choose(false) }
    }
    if (picker) {
        val available = basal.filter { preset -> plans.none { it.id == preset.id } }
        AlertDialog(onDismissRequest = { picker = false }, title = { Text(stringResource(R.string.medication_add)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (!insulinOnly) ListItem(
                        headlineContent = { Text(stringResource(R.string.medication_custom)) },
                        leadingContent = { Icon(Symbols.MedicationFilled, null) },
                        modifier = Modifier.clickable { picker = false; newMedicine = true }
                    )
                    Text(stringResource(R.string.basal_title), style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(vertical = 12.dp))
                    if (available.isEmpty()) Text(stringResource(R.string.medication_none))
                    for (preset in available) ListItem(
                        headlineContent = { Text(preset.displayName) },
                        leadingContent = { Icon(Symbols.VaccinesFilled, null) },
                        modifier = Modifier.clickable { picker = false; editing = preset.id }
                    )
                }
            }, confirmButton = { TextButton({ picker = false }) { Text(stringResource(android.R.string.cancel)) } })
    }
    val existing = plans.find { it.id == editing }
    val selected = basal.find { it.id == editing && existing?.medication != true }
    if (newMedicine || existing?.medication == true || selected != null) {
        fun close() { editing = null; newMedicine = false }
        ReminderEditor(selected, existing, ::close) { close(); revision++ }
    }
    plans.find { it.id == deleting }?.let { plan ->
        AlertDialog(onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.medication_delete)) }, text = { Text(plan.name) },
            confirmButton = { TextButton({
                BasalReminder.configure(context, plan, false)
                deleting = null
                revision++
            }) { Text(stringResource(R.string.medication_delete)) } },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(android.R.string.cancel)) } })
    }
}

@Composable
internal fun TabletIllustration() {
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxWidth().height(160.dp)) {
        val width = minOf(size.width * .72f, size.height * 1.65f)
        val height = width * .36f
        val origin = Offset(center.x - width / 2, center.y - height / 2)
        rotate(-22f) {
            fun half(color: Color) {
                val gradient = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = .94f), color, color.copy(alpha = .54f)),
                    origin.y, origin.y + height)
                drawRoundRect(gradient, origin, Size(width, height), CornerRadius(height / 2))
            }
            half(colors.primary)
            clipRect(left = center.x) { half(colors.onSurface) }
            drawLine(colors.surface, Offset(center.x, origin.y), Offset(center.x, origin.y + height), 2.dp.toPx())
        }
    }
}
