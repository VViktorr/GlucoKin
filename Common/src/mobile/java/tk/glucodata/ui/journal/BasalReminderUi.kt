@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package tk.glucodata.ui.journal

import tk.glucodata.ui.designsystem.StyledDropdownMenu
import androidx.compose.foundation.selection.toggleable
import tk.glucodata.ui.components.StyledCheckbox
import tk.glucodata.ui.designsystem.LocalSkin
import tk.glucodata.ui.designsystem.radius

import android.app.TimePickerDialog
import android.app.NotificationManager
import android.provider.Settings
import android.view.WindowManager
import android.os.Build
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.SolidColor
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
internal fun BasalPlanRow(
    preset: JournalInsulinPreset,
    plan: BasalPlan?,
    newEntry: Boolean,
    todayEntry: Boolean,
    recordDose: Boolean,
    linked: String?,
    onRecordDose: (Boolean) -> Unit,
    onLink: (String?) -> Unit,
    onPlanChanged: (BasalPlan?) -> Unit,
    dismissEditor: () -> Unit
) {
    val context = LocalContext.current
    var editing by rememberSaveable(preset.id) { mutableStateOf(false) }
    val label = stringResource(R.string.basal_plan)
    Column {
        ListItem(headlineContent = { Text(label) }, supportingContent = { plan?.let { Text(preset.displayName + " · " + stringResource(intervalLabel(it.hours)) + " · " + it.slots(if (it.hours == 168) LocalDate.now().with(java.time.DayOfWeek.of(it.weekday)) else LocalDate.now()).joinToString(" / ") { slot -> clock(slot) } + if (it.hours == 168) " · " + dayLabel(it.weekday) else "") } },
            modifier = Modifier.clickable { editing = true }, trailingContent = {
                tk.glucodata.ui.components.StyledSwitch(checked = plan != null, onCheckedChange = { enable ->
                    if (enable) editing = true else plan?.let {
                        BasalReminder.setEnabled(context,it,false)
                        onPlanChanged(null)
                    }
                })
            })
        if (plan != null || BasalReminder.savedPlan(context, preset.id) != null) {
            val navigate = LocalBasalAlarmNavigation.current
            TextButton(onClick = { dismissEditor(); navigate(preset.id) }) {
                Text(stringResource(R.string.basal_alarm_settings))
            }
        }
        val today = LocalDate.now()
        val active = plan
        if (newEntry && active != null) {
            ListItem(
                headlineContent = { Text(stringResource(R.string.basal_record_dose)) },
                supportingContent = { Text(stringResource(R.string.basal_schedule_hint)) },
                trailingContent = { StyledCheckbox(recordDose, null) },
                modifier = Modifier.toggleable(value = recordDose, role = androidx.compose.ui.semantics.Role.Checkbox,
                    onValueChange = onRecordDose)
            )
        }
        if (newEntry && recordDose && todayEntry && active != null) for (slot in active.slots(today)) {
            val occurrence = active.occurrence(today,slot)
            ListItem(headlineContent = { Text(stringResource(R.string.basal_link) + " · " + clock(slot)) },
            trailingContent = { StyledCheckbox(linked == occurrence,{ onLink(if (it) occurrence else null) }) }, modifier = Modifier.clickable { onLink(if (linked == occurrence) null else occurrence) })
        }
    }
    if (editing) ReminderEditor(preset, BasalReminder.savedPlan(context, preset.id), { editing = false }) {
        onPlanChanged(it)
        editing = false
    }
}

@Composable
internal fun ReminderEditor(preset: JournalInsulinPreset?, plan: BasalPlan?, close: () -> Unit, saved: (BasalPlan) -> Unit) {
    val context = LocalContext.current
    val medication = preset == null
    require(plan == null || plan.medication == medication)
    val label = stringResource(if (medication) R.string.medication_reminder else R.string.basal_plan)
    var name by rememberSaveable { mutableStateOf(plan?.name.orEmpty()) }
    var minute by rememberSaveable { mutableIntStateOf(plan?.minute ?: 1260) }
    var dose by rememberSaveable { mutableStateOf(plan?.dose.orEmpty()) }
    val choices = when (preset?.curveProfileId) {
        null -> listOf(24,12,168)
        "icodec" -> listOf(168)
        "detemir","nph","long_basal_generic","ultra_long_basal" -> listOf(24,12)
        else -> listOf(24)
    }
    var hours by rememberSaveable { mutableIntStateOf(plan?.hours ?: if (medication) 24 else choices.singleOrNull() ?: 0) }
    var weekday by rememberSaveable { mutableIntStateOf(plan?.weekday ?: LocalDate.now().dayOfWeek.value) }
    AlertDialog(onDismissRequest = close,title = { Text(label) },text = {
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (medication) {
                OutlinedTextField(name, { name = it.take(80) }, singleLine = true,
                    label = { Text(stringResource(R.string.medication_name)) })
            } else Text(requireNotNull(preset).displayName)
            for (choice in choices) {
                FilterChip(selected = hours == choice,onClick = { hours = choice },
                    label = { Text(stringResource(intervalLabel(choice))) })
            }
            if (hours == 168) {
                var expanded by remember { mutableStateOf(false) }
                Box {
                    OutlinedButton(onClick = { expanded = true }) { Text(dayLabel(weekday)) }
                    StyledDropdownMenu(expanded,{ expanded = false }) {
                        for (day in 1..7) DropdownMenuItem(text = { Text(dayLabel(day)) },onClick = { weekday = day; expanded = false })
                    }
                }
            }
            OutlinedButton(onClick = {
                TimePickerDialog(context,{ _,h,m -> minute = h*60+m },minute/60,minute%60,true).show()
            }) { Text(if (hours == 12) clock(minute) + " / " + clock((minute+720)%1440) else clock(minute)) }
            if (!medication && hours != 12) OutlinedTextField(dose,{ dose = it },singleLine = true,label = { Text(stringResource(R.string.basal_dose)) })

        }
    },confirmButton = {
        TextButton(enabled = (!medication || name.isNotBlank()) && hours in choices && (hours == 12 || dose.isBlank() || validDose(dose)),onClick = {
            if (!BasalReminder.canEnable(context)) return@TextButton
            val id = preset?.id ?: plan?.id ?: BasalReminder.newMedicationId(context)
            val new = BasalPlan(id, preset?.displayName ?: name.trim(), minute,
                if (medication || hours == 12) "" else dose.trim(), hours, weekday, medication)
            BasalReminder.configure(context,new,true)
            saved(new)
        }) { Text(stringResource(R.string.medication_save)) }
    },dismissButton = { TextButton(onClick = close) { Text(stringResource(android.R.string.cancel)) } })
}

class BasalReminderActivity : ComponentActivity() {
    private val releaseWake = Runnable {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun wake() {
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.removeCallbacks(releaseWake)
        window.decorView.postDelayed(releaseWake, 45_000L)
    }

    override fun onNewIntent(next: android.content.Intent) {
        super.onNewIntent(next)
        // The notification and receiver can both launch the same occurrence.
        // Keep edits intact and give a different occurrence its own form.
        if (next.data == intent.data && next.action == intent.action) wake()
        else startActivity(android.content.Intent(next).setFlags(0))
    }

    override fun onStop() {
        window.decorView.removeCallbacks(releaseWake)
        releaseWake.run()
        super.onStop()
    }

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
        val p = if (testing) BasalPlan(-1,intent.getStringExtra("name").orEmpty(),intent.getIntExtra("minute",0),intent.getStringExtra("dose").orEmpty(), medication = intent.getBooleanExtra("medication", false))
            else BasalReminder.plan(this,intent.getLongExtra("id",-1))
        val date = if (testing) LocalDate.now().toString() else intent.getStringExtra("day")
        if (p == null || date == null || (!testing && date != BasalReminder.pending(this,p.id))) { finish(); return }
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        wake()
        setContent {
            tk.glucodata.ui.designsystem.AlarmTheme(AlarmSeverity.LOW) {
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
                    MaterialTheme.colorScheme.surfaceContainerHigh,MaterialTheme.colorScheme.surface))).systemBarsPadding().imePadding().padding(24.dp)) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        val scheduled = clock(date.substringAfter('@',"").toIntOrNull() ?: p.minute)
                        AlarmHeader(
                            alarmLabel = stringResource(p.titleRes),
                            supportingText = if (testing) stringResource(R.string.basal_test) + " · " + scheduled else scheduled,
                            compact = compact,
                            fitTitle = true
                        )
                        if (p.medication) TabletIllustration() else PenIllustration(dose)
                        Text(p.name, style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface)
                        if (!p.medication) Surface(shape = RoundedCornerShape(LocalSkin.current.radius(32.dp)),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .7f)) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(stringResource(R.string.basal_taken), Modifier.weight(1f),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    FilledTonalButton(onClick = {
                                        TimePickerDialog(this@BasalReminderActivity,{ _,h,m ->
                                            takenTime = LocalDate.parse(date.substringBefore('@')).atTime(h,m).atZone(time.zone).toInstant().toEpochMilli()
                                            timeEdited = true
                                        },time.hour,time.minute,true).show()
                                    }, colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                        contentColor = MaterialTheme.colorScheme.primary)) {
                                        val ink = MaterialTheme.colorScheme.primary
                                        Canvas(Modifier.size(15.dp)) {
                                            drawCircle(ink,style = androidx.compose.ui.graphics.drawscope.Stroke(1.3.dp.toPx()))
                                            drawLine(ink,center,center.copy(y = size.height*.22f),1.3.dp.toPx())
                                            drawLine(ink,center,Offset(size.width*.72f,size.height*.65f),1.3.dp.toPx())
                                        }
                                        Spacer(Modifier.width(6.dp))
                                        Text(clock(time.hour * 60 + time.minute))
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    BasicTextField(value = dose, onValueChange = { dose = it },
                                        modifier = Modifier.weight(1f),singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        textStyle = MaterialTheme.typography.displayLarge.copy(
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary))
                                    Text(stringResource(R.string.basal_unit),
                                        style = MaterialTheme.typography.headlineSmall,color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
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
                    },primaryLabel = stringResource(if (p.medication) R.string.medication_dismiss else R.string.basal_confirm),secondaryLabel = stringResource(R.string.basal_snooze_minutes,BasalAlertOptions.read(this@BasalReminderActivity,intent.getLongExtra("id",p.id)).defaultSnoozeMinutes),
                        primaryEnabled = testing || (p.medication && !busy) || validDose(dose) && !busy && tk.glucodata.RestrictedMode.current().canEditJournal && (!timeEdited || takenTime <= System.currentTimeMillis()))
                }
            }
        }
    }
}

@Composable
internal fun PenIllustration(dose: String, height: androidx.compose.ui.unit.Dp = 160.dp) {
    var replay by remember { mutableIntStateOf(0) }
    val cap = remember { Animatable(0f) }
    val drop = remember { Animatable(0f) }
    val ease = androidx.compose.animation.core.CubicBezierEasing(.22f,1f,.36f,1f)
    LaunchedEffect(replay) {
        cap.snapTo(0f)
        drop.snapTo(0f)
        cap.animateTo(1f, tween(900,180,ease))
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        while (true) {
            drop.snapTo(0f)
            drop.animateTo(1f,tween(2100,40,androidx.compose.animation.core.LinearEasing))
            kotlinx.coroutines.delay(16)
        }
    }
    val label = dose.trim().takeIf(::validDose) ?: "--"
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val hub = remember { androidx.core.graphics.PathParser.createPathFromPathData("M55,-8 L69,-4.5 L69,4.5 L55,8 Z")!! }
    val cover = remember { androidx.core.graphics.PathParser.createPathFromPathData("M2,-11.5 L92,-9.5 C102,-9.2 108,-5 108,0 C108,5 102,9.2 92,9.5 L2,11.5 Z")!! }
    val bead = remember { androidx.core.graphics.PathParser.createPathFromPathData("M0,0 C3.5,3.5 6,7 6,10.2 C6,13.5 3.3,16 0,16 C-3.3,16 -6,13.5 -6,10.2 C-6,7 -3.5,3.5 0,0 Z")!! }
    val palette = MaterialTheme.colorScheme
    val body = remember(palette) { android.graphics.LinearGradient(0f,-11f,0f,11f,
        intArrayOf(palette.onPrimaryContainer.toArgb(), palette.primary.toArgb(),
            lerp(palette.primary, palette.primaryContainer, .24f).toArgb()),null,android.graphics.Shader.TileMode.CLAMP) }
    val glint = remember {
        android.graphics.RadialGradient(0f, 0f, 1f,
            intArrayOf(0xFFFFFFFF.toInt(), 0xD9FFFFFF.toInt(), 0x00FFFFFF),
            floatArrayOf(0f, .32f, 1f), android.graphics.Shader.TileMode.CLAMP)
    }
    Canvas(Modifier.fillMaxWidth().height(height).clickable(onClickLabel = stringResource(R.string.basal_replay)) { replay++ }) {
        val canvas = drawContext.canvas.nativeCanvas
        val scale = minOf(size.width / 260f,size.height / 118f)
        fun color(value: androidx.compose.ui.graphics.Color) {
            paint.shader = null
            paint.color = value.toArgb()
        }
        fun rect(x: Float,y: Float,w: Float,h: Float,r: Float) {
            canvas.drawRoundRect(x,y,x+w,y+h,r,r,paint)
        }
        canvas.save()
        canvas.translate(center.x-4*scale,center.y+3*scale)
        canvas.scale(scale,scale)
        canvas.rotate(-16f)
        color(palette.surfaceVariant)
        rect(-118f,-8f,12f,16f,4f)
        color(palette.outline)
        rect(-112f,-10f,10f,20f,3f)
        color(palette.surfaceContainerHighest)
        rect(-111f,-9f,8f,18f,2f)
        paint.shader = body
        rect(-102f,-11f,104f,22f,6f)
        color(palette.onSurface.copy(alpha = .28f))
        rect(-98f,-8.5f,96f,4f,2f)
        color(palette.surface)
        rect(-88f,-6f,22f,12f,3f)
        color(palette.onSurface)
        paint.textAlign = android.graphics.Paint.Align.CENTER
        paint.typeface = android.graphics.Typeface.MONOSPACE
        paint.textSize = 8.5f
        paint.textSize *= minOf(1f,20f / paint.measureText(label))
        canvas.drawText(label,-77f,3f,paint)
        rect(-4f,-11.5f,7f,23f,2f)
        color(palette.outline)
        rect(3f,-9.5f,52f,19f,4f)
        color(palette.surfaceContainerHigh)
        rect(4f,-8.5f,50f,17f,3f)
        color(palette.primary.copy(alpha = .32f))
        rect(6f,-7f,44f,14f,2f)
        color(palette.onSurfaceVariant)
        repeat(4) { rect(15f+10*it,-9f,1f,if (it%2 == 0) 6f else 4.5f,0f) }
        color(palette.surfaceVariant)
        canvas.drawPath(hub,paint)
        color(palette.onSurface)
        rect(69f,-3f,5f,6f,1f)
        rect(74f,-.9f,30f,1.8f,.9f)
        val t = cap.value
        if (t < 1f) {
            canvas.save()
            canvas.translate(78*t,-4*t)
            canvas.rotate(4*t)
            paint.shader = body
            paint.alpha = (255*(1-t*t*t)).toInt()
            canvas.drawPath(cover,paint)
            paint.shader = null
            rect(14f,-14.5f,46f,3.5f,1.75f)
            canvas.restore()
        }
        val phase = drop.value
        if (phase > 0f && phase < .82f) {
            val fall = ((phase-.52f)/.3f).coerceIn(0f,1f)
            val radius = if (phase < .3f) 1.12f*ease.transform(phase/.3f)
                else 1f + .12f*((.52f-phase)/.22f).coerceAtLeast(0f) - .18f*fall
            canvas.translate(104f,1f)
            canvas.rotate(16f)
            canvas.translate(0f,14*fall)
            canvas.scale(radius,radius)
            val opacity = 255f * (1f - fall)
            color(palette.primary)
            paint.alpha = opacity.toInt()
            canvas.drawPath(bead,paint)

            // A single soft reflection travels along the curved face before release.
            val sweep = ((phase - .18f) / .36f).coerceIn(0f, 1f)
            val flash = 4f * sweep * (1f - sweep)
            canvas.save()
            canvas.clipPath(bead)
            canvas.translate(-3.2f + 1.8f * sweep, 9.6f - 3.2f * sweep)
            canvas.rotate(24f)
            canvas.scale(1.1f + .8f * flash, 2.2f + 1.4f * flash)
            paint.shader = glint
            paint.alpha = (opacity * (.42f + .58f * flash)).toInt()
            canvas.drawCircle(0f, 0f, 1f, paint)
            canvas.restore()
            paint.shader = null
            paint.alpha = 255
        }
        canvas.restore()
    }
}

@Composable
internal fun BasalAlarmCard(plan: BasalPlan, initiallyOpen: Boolean, enabled: Boolean,
    toggle: (Boolean) -> Unit, edit: (() -> Unit)?, remove: () -> Unit) {
    var expanded by rememberSaveable(plan.id) { mutableStateOf(initiallyOpen) }
    val schedule = when (plan.hours) {
        168 -> dayLabel(plan.weekday) + " · " + clock(plan.minute)
        12 -> plan.slots(LocalDate.now()).joinToString(" / ") { clock(it) }
        else -> clock(plan.minute)
    }
    tk.glucodata.ui.alerts.ExpandableAlarmCard(
        title = if (plan.medication) plan.name else stringResource(R.string.basal_title),
        subtitle = (if (plan.medication) "" else plan.name + " · ") + stringResource(intervalLabel(plan.hours)) + " · " + schedule,
        icon = if (plan.medication) tk.glucodata.ui.symbols.Symbols.MedicationFilled else tk.glucodata.ui.symbols.Symbols.VaccinesFilled,
        enabled = enabled, onToggle = toggle,
        accentColor = MaterialTheme.colorScheme.primary,
        isExpanded = expanded,
        onExpand = { expanded = !expanded }
    ) {
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(top = 16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                if (edit != null) TextButton(onClick = edit) { Text(stringResource(R.string.medication_edit)) }
                TextButton(onClick = remove) { Text(stringResource(R.string.medication_delete)) }
            }
            BasalAlarmControls(plan)
        }
    }
}

@Composable
private fun BasalAlarmControls(plan: BasalPlan) {
    val context = LocalContext.current
    var options by remember(plan.id) { mutableStateOf(BasalAlertOptions.read(context,plan.id)) }
    var clock by remember(plan.id) { mutableStateOf(BasalReminder.usesAlarmClock(context,plan.id)) }
    fun setClock(value: Boolean) {
        if (value != clock && BasalReminder.changeAlarmClock(context,plan.id,value)) clock = value
    }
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
    if (options.deliveryMode != tk.glucodata.alerts.AlertDeliveryMode.NOTIFICATION_ONLY) {
        BasalScreenAccess()
    }
    Row(Modifier.fillMaxWidth().toggleable(value = clock, role = androidx.compose.ui.semantics.Role.Switch,
        onValueChange = { setClock(it) }).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(stringResource(R.string.basal_clock_mode), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.basal_clock_detail), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        tk.glucodata.ui.components.StyledSwitch(checked = clock, onCheckedChange = null)
    }
    CommonAlertSettings(
        config = options,
        onConfigChange = { update(it) },
        onPickSound = { pickSound = true },
        onTest = { BasalReminder.test(context, plan) },
        onReset = {
            update(BasalAlertOptions.defaults)
            setClock(false)
        },
        isModified = clock || options != BasalAlertOptions.defaults
    )
}

@Composable
private fun BasalScreenAccess() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    fun fullScreenAllowed() = Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent()
    fun channelAllowed(): Boolean {
        val channel = manager.getNotificationChannel(BasalReminder.CHANNEL)
        return manager.areNotificationsEnabled() && (channel == null || channel.importance >= NotificationManager.IMPORTANCE_HIGH)
    }
    var allowed by remember(context) { mutableStateOf(fullScreenAllowed()) }
    var notifications by remember(context) { mutableStateOf(channelAllowed()) }
    DisposableEffect(lifecycle, manager) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                allowed = fullScreenAllowed()
                notifications = channelAllowed()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    if (!notifications) {
        Text(stringResource(R.string.basal_channel_warning),
            modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error)
        TextButton(onClick = {
            val channel = manager.areNotificationsEnabled() && manager.getNotificationChannel(BasalReminder.CHANNEL) != null
            val target = android.content.Intent(if (channel) Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS else Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            if (channel) target.putExtra(Settings.EXTRA_CHANNEL_ID, BasalReminder.CHANNEL)
            runCatching { context.startActivity(target) }.onFailure {
                android.widget.Toast.makeText(context, R.string.cgm_readiness_settings_unavailable, android.widget.Toast.LENGTH_LONG).show()
            }
        }) { Text(stringResource(R.string.cgm_readiness_open_notifications_action)) }
    }
    if (!allowed) {
        Text(stringResource(R.string.cgm_readiness_full_screen_detail),
            modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error)
        TextButton(onClick = { context.openFullScreenAlarmSettings() }) {
            Text(stringResource(R.string.cgm_readiness_open_full_screen_action))
        }
    }
}
