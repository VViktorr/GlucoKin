@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package tk.glucodata.ui.journal

import android.app.TimePickerDialog
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import tk.glucodata.ui.alerts.CommonAlertSettings
import tk.glucodata.ui.alerts.SoundPicker
import tk.glucodata.R
import tk.glucodata.data.journal.JournalInsulinPreset
import tk.glucodata.ui.*
import tk.glucodata.ui.util.rememberAdaptiveWindowMetrics
import java.time.*
import java.util.Locale

internal fun isDailyBasal(p: JournalInsulinPreset) = p.curveProfileId in setOf(
    "long_basal_generic","ultra_long_basal","glargine_u100","glargine_u300","detemir","degludec","icodec","nph"
)

private fun intervalLabel(hours: Int) = when(hours) {
    12 -> R.string.basal_twice
    168 -> R.string.basal_weekly
    else -> R.string.basal_daily
}
private fun dayLabel(day: Int) = DayOfWeek.of(day).getDisplayName(java.time.format.TextStyle.FULL,Locale.getDefault())

private fun clock(minute: Int) = String.format(Locale.getDefault(), "%02d:%02d", minute / 60, minute % 60)
private fun validDose(text: String) = text.replace(',','.').toFloatOrNull()?.let { it.isFinite() && it > 0 } == true

internal val LocalBasalAlarmNavigation = staticCompositionLocalOf<(Long) -> Unit> { {} }

@Composable
internal fun BasalPlanRow(preset: JournalInsulinPreset, manual: Boolean, linked: String?, onLink: (String?)->Unit) {
    val context = LocalContext.current
    var plan by remember(preset.id) { mutableStateOf(BasalReminder.plan(context,preset.id)) }
    var editing by rememberSaveable(preset.id) { mutableStateOf(false) }
    val label = stringResource(R.string.basal_plan)
    Column {
        ListItem(headlineContent = { Text(label) }, supportingContent = { plan?.let { Text(preset.displayName + " · " + stringResource(intervalLabel(it.hours)) + " · " + it.slots(if (it.hours == 168) LocalDate.now().with(java.time.DayOfWeek.of(it.weekday)) else LocalDate.now()).joinToString(" / ") { slot -> clock(slot) } + if (it.hours == 168) " · " + dayLabel(it.weekday) else "") } },
            modifier = Modifier.clickable { editing = true }, trailingContent = {
                Switch(checked = plan != null, onCheckedChange = { enable ->
                    if (enable) editing = true else plan?.let {
                        BasalReminder.configure(context,it,false)
                        plan = null
                        onLink(null)
                    }
                })
            })
        if (plan != null) {
            val navigate = LocalBasalAlarmNavigation.current
            TextButton(onClick = { navigate(preset.id) }) {
                Text(stringResource(R.string.basal_alarm_settings))
            }
        }
        val today = LocalDate.now()
        val active = plan
        if (manual && active != null) for (slot in active.slots(today)) {
            val occurrence = active.occurrence(today,slot)
            ListItem(headlineContent = { Text(stringResource(R.string.basal_link) + " · " + clock(slot)) },
            trailingContent = { Checkbox(linked == occurrence,{ onLink(if (it) occurrence else null) }) }, modifier = Modifier.clickable { onLink(if (linked == occurrence) null else occurrence) })
        }
    }
    if (editing) {
        var minute by rememberSaveable { mutableIntStateOf(plan?.minute ?: 1260) }
        var dose by rememberSaveable { mutableStateOf(plan?.dose.orEmpty()) }
        val choices = when (preset.curveProfileId) {
            "icodec" -> listOf(168)
            "detemir","nph","long_basal_generic","ultra_long_basal" -> listOf(24,12)
            else -> listOf(24)
        }
        var hours by rememberSaveable { mutableIntStateOf(plan?.hours ?: choices.singleOrNull() ?: 0) }
        var weekday by rememberSaveable { mutableIntStateOf(plan?.weekday ?: LocalDate.now().dayOfWeek.value) }
        AlertDialog(onDismissRequest = { editing = false },title = { Text(label) },text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(preset.displayName)
                for (choice in choices) {
                    FilterChip(selected = hours == choice,onClick = { hours = choice },
                        label = { Text(stringResource(intervalLabel(choice))) })
                }
                if (hours == 168) {
                    var expanded by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { expanded = true }) { Text(dayLabel(weekday)) }
                        DropdownMenu(expanded,{ expanded = false }) {
                            for (day in 1..7) DropdownMenuItem(text = { Text(dayLabel(day)) },onClick = { weekday = day; expanded = false })
                        }
                    }
                }
                OutlinedButton(onClick = {
                    TimePickerDialog(context,{ _,h,m -> minute = h*60+m },minute/60,minute%60,true).show()
                }) { Text(if (hours == 12) clock(minute) + " / " + clock((minute+720)%1440) else clock(minute)) }
                if (hours != 12) OutlinedTextField(dose,{ dose = it },singleLine = true,label = { Text(stringResource(R.string.basal_dose)) })

            }
        },confirmButton = {
            TextButton(enabled = hours in choices && (hours == 12 || dose.isBlank() || validDose(dose)),onClick = {
                val new = BasalPlan(preset.id,preset.displayName,minute,if (hours == 12) "" else dose.trim(),hours,weekday)
                BasalReminder.configure(context,new,true)
                plan = new
                editing = false
            }) { Text(stringResource(android.R.string.ok)) }
        },dismissButton = { TextButton(onClick = { editing = false }) { Text(stringResource(android.R.string.cancel)) } })
    }
}

class BasalReminderActivity : ComponentActivity() {
    override fun onDestroy() {
        if (isFinishing && intent.action == BasalReminder.TEST) {
            tk.glucodata.BasalAlarmEffects.stop(BasalReminder.TEST)
            getSystemService(android.app.NotificationManager::class.java)?.cancel(BasalReminder.TEST,1)
        }
        super.onDestroy()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val testing = intent.action == BasalReminder.TEST
        val p = if (testing) BasalPlan(-1,intent.getStringExtra("name").orEmpty(),intent.getIntExtra("minute",0),intent.getStringExtra("dose").orEmpty())
            else BasalReminder.plan(this,intent.getLongExtra("id",-1))
        val date = if (testing) LocalDate.now().toString() else intent.getStringExtra("day")
        if (p == null || date == null || (!testing && date != BasalReminder.pending(this,p.id))) { finish(); return }
        setContent {
            MaterialExpressiveTheme(colorScheme = severityColorScheme(AlarmSeverity.NEUTRAL),
                typography = rememberAppTypography(),motionScheme = MotionScheme.expressive()) {
                val compact = rememberAdaptiveWindowMetrics().hasCompactRoom
                var dose by rememberSaveable { mutableStateOf(p.dose) }
                var busy by remember { mutableStateOf(false) }
                var error by remember { mutableStateOf(false) }
                var takenTime by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
                var timeEdited by rememberSaveable { mutableStateOf(false) }
                val time = Instant.ofEpochMilli(takenTime).atZone(ZoneId.systemDefault())
                if (!testing) LaunchedEffect(p.id,date) {
                    while (BasalReminder.pending(this@BasalReminderActivity,p.id) == date) kotlinx.coroutines.delay(750)
                    finish()
                }
                val scope = rememberCoroutineScope()
                Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.surface,
                    MaterialTheme.colorScheme.surfaceContainerHigh,MaterialTheme.colorScheme.surface))).systemBarsPadding().padding(20.dp)) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        AlarmHeader(stringResource(if (testing) R.string.basal_test else R.string.basal_title),clock(date.substringAfter('@',"").toIntOrNull() ?: p.minute),compact)
                        PenIllustration()
                        Text(p.name,style = MaterialTheme.typography.headlineLarge)
                        OutlinedTextField(dose,{ dose = it },singleLine = true,label = { Text(stringResource(R.string.basal_taken)) })
                        TextButton(onClick = {
                            TimePickerDialog(this@BasalReminderActivity,{ _,h,m ->
                                takenTime = LocalDate.parse(date.substringBefore('@')).atTime(h,m).atZone(time.zone).toInstant().toEpochMilli()
                                timeEdited = true
                            },time.hour,time.minute,true).show()
                        }) { Text(clock(time.hour * 60 + time.minute)) }
                        if (error) Text(stringResource(R.string.basal_error))
                    }
                    ActionDock(compact,onSnooze = {
                        if (!busy) {
                            if (!testing) sendBroadcast(android.content.Intent(this@BasalReminderActivity,BasalReminderReceiver::class.java)
                                .setAction(BasalReminder.LATER).putExtra("id",p.id).putExtra("day",date))
                            finish()
                        }
                    },onDismiss = {
                        if (!busy) scope.launch {
                            busy = true
                            try {
                                if (!testing) BasalReminder.confirm(this@BasalReminderActivity,p,date,dose,if (timeEdited) takenTime else System.currentTimeMillis())
                                finish()
                            } catch (e: Exception) { error = true } finally { busy = false }
                        }
                    },primaryLabel = stringResource(R.string.basal_confirm),secondaryLabel = stringResource(R.string.basal_snooze_minutes,BasalAlertOptions.read(this@BasalReminderActivity,intent.getLongExtra("id",p.id)).defaultSnoozeMinutes),
                        primaryEnabled = testing || validDose(dose) && !busy && tk.glucodata.RestrictedMode.current().canEditJournal && (!timeEdited || takenTime <= System.currentTimeMillis()))
                }
            }
        }
    }
}

@Composable
private fun PenIllustration() {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f,tween(950)) }
    val accent = MaterialTheme.colorScheme.primary
    val metal = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.fillMaxWidth().height(125.dp)) {
        val scale = minOf(size.width / 240f,size.height / 115f)
        fun point(x: Float,y: Float) = center + Offset(x*scale,y*scale)
        drawLine(accent,point(-85f,35f),point(24f,-10f),18f*scale,StrokeCap.Round)
        drawLine(metal,point(24f,-10f),point(52f,-22f),2f*scale)
        val shift = 38f * progress.value
        drawLine(accent,point(27f+shift,-11f-shift*.4f),point(53f+shift,-22f-shift*.4f),19f*scale,StrokeCap.Round)
        val flash = kotlin.math.sin(Math.PI * progress.value).toFloat()
        drawLine(metal.copy(alpha=flash),point(52f,-29f),point(52f,-15f),2f*scale)
        drawLine(metal.copy(alpha=flash),point(45f,-22f),point(59f,-22f),2f*scale)
    }
}

@Composable
internal fun ActiveBasalPlans(target: Long?) {
    val context = LocalContext.current
    val plans = BasalReminder.plans(context).sortedWith(compareBy({ it.id != target }, { it.name }))
    if (plans.isEmpty()) return
    Column(Modifier.padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (plan in plans) {
            key(plan.id) { BasalAlarmCard(plan, plan.id == target) }
        }
    }
}

@Composable
private fun BasalAlarmCard(plan: BasalPlan, initiallyOpen: Boolean) {
    var expanded by rememberSaveable(plan.id) { mutableStateOf(initiallyOpen) }
    val schedule = when (plan.hours) {
        168 -> dayLabel(plan.weekday) + " · " + clock(plan.minute)
        12 -> plan.slots(LocalDate.now()).joinToString(" / ") { clock(it) }
        else -> clock(plan.minute)
    }
    Card(Modifier.fillMaxWidth()) {
        ListItem(
            headlineContent = { Text(stringResource(R.string.basal_title) + " · " + plan.name) },
            supportingContent = { Text(stringResource(intervalLabel(plan.hours)) + " · " + schedule) },
            trailingContent = { Text(if (expanded) "−" else "+", style = MaterialTheme.typography.headlineSmall) },
            modifier = Modifier.clickable { expanded = !expanded }
        )
        if (expanded) BasalAlarmControls(plan)
    }
}

@Composable
private fun BasalAlarmControls(plan: BasalPlan) {
    val context = LocalContext.current
    var options by remember(plan.id) { mutableStateOf(BasalAlertOptions.read(context,plan.id)) }
    var pickSound by rememberSaveable { mutableStateOf(false) }
    if (pickSound) SoundPicker(currentUri = options.customSoundUri,alertTypeId = options.type.id,
        soundVolumePercent = options.soundVolumePercent,intensityProfile = options.hapticProfile.name,
        onSoundSelected = { uri ->
            options = options.copy(customSoundUri = uri)
            BasalAlertOptions.save(context,plan.id,options)
            pickSound = false
        },onDismiss = { pickSound = false })
    fun update(value: tk.glucodata.alerts.AlertConfig) {
        options = value
        BasalAlertOptions.save(context, plan.id, value)
    }
    CommonAlertSettings(
        config = options,
        onConfigChange = { update(it) },
        onPickSound = { pickSound = true },
        onTest = { BasalReminder.test(context, plan) },
        onReset = { update(BasalAlertOptions.defaults) },
        isModified = options != BasalAlertOptions.defaults
    )
}
