package tk.glucodata.ui.journal

import android.app.*
import android.content.*
import android.net.Uri
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tk.glucodata.BasalAlarmEffects
import tk.glucodata.logReminderTiming
import tk.glucodata.alerts.AlertDeliveryMode
import tk.glucodata.RestrictedMode
import tk.glucodata.R
import tk.glucodata.settings.observeChanges
import tk.glucodata.data.journal.*
import java.time.*

internal data class BasalPlan(val id: Long, val name: String, val minute: Int, val dose: String,
    val hours: Int = 24, val weekday: Int = 1, val medication: Boolean = false) {
    val titleRes get() = if (medication) R.string.medication_reminder else R.string.basal_title
    fun slots(day: LocalDate): List<Int> = when {
        hours == 168 && day.dayOfWeek.value != weekday -> emptyList()
        hours == 12 -> listOf(minute, (minute + 720) % 1440).sorted()
        else -> listOf(minute)
    }
    fun occurrence(day: LocalDate, slot: Int) = if (hours == 12) "$day@$slot" else day.toString()
}

internal object BasalReminder {
    const val FIRE = "basal.fire"
    const val LATER = "basal.later"
    const val CONFIRM = "basal.confirm"
    const val OPEN = "basal.open"
    internal const val CHANNEL = "basal_reminder_visual_v2"
    private fun prefs(c: Context) = c.getSharedPreferences("daily_basal_reminders", Context.MODE_PRIVATE)
    fun observePlan(c: Context, id: Long, changed: () -> Unit) =
        prefs(c).observeChanges("paused$id", "name$id", "minute$id", "hours$id", "weekday$id", "dose$id", onChange = changed)

    fun canEnable(c: Context): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 31 ||
            requireNotNull(c.getSystemService(AlarmManager::class.java)).canScheduleExactAlarms()) return true
        android.widget.Toast.makeText(c, R.string.cgm_readiness_exact_alarm_detail, android.widget.Toast.LENGTH_LONG).show()
        return false
    }

    fun plan(c: Context, id: Long): BasalPlan? =
        if (prefs(c).getBoolean("paused$id", false)) null else savedPlan(c, id)

    fun savedPlan(c: Context, id: Long): BasalPlan? {
        val p = prefs(c)
        val name = p.getString("name$id", null) ?: return null
        return BasalPlan(id, name, p.getInt("minute$id", 1260), p.getString("dose$id", "").orEmpty(), p.getInt("hours$id",24), p.getInt("weekday$id",1), p.getBoolean("medication$id",false))
    }
    fun plans(c: Context) = savedPlans(c).filterNot { prefs(c).getBoolean("paused${it.id}", false) }
    fun savedPlans(c: Context) = prefs(c).all.keys.filter { it.startsWith("name") }
        .mapNotNull { it.removePrefix("name").toLongOrNull()?.let { id -> savedPlan(c,id) } }
    fun pending(c: Context,id: Long) = prefs(c).getString("pending$id", null)
    fun key(id: Long, day: String) = "basal-reminder/$id/$day"
    fun day(time: Long) = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate().toString()
    private fun intent(c: Context, action: String, id: Long, day: String, dueAt: Long = 0L): PendingIntent {
        val i = Intent(c, BasalReminderReceiver::class.java)
            .setAction(action).setData(Uri.parse("glucokin://basal/$id/$action"))
            .putExtra("id", id).putExtra("day",day).putExtra("dueAt", dueAt)
        // User actions retain their original occurrence even when the next reminder opens.
        if (action != FIRE) i.data = Uri.parse("glucokin://basal/$id/$action/$day")
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return PendingIntent.getBroadcast(c,0,i,flags)
    }
    // Journal presets use database IDs. Never reuse a retired reminder ID for another tablet.
    @Synchronized
    fun newMedicationId(c: Context): Long {
        val store = prefs(c)
        var id = store.getLong("nextMedication", -2L)
        while (store.contains("name$id")) id--
        store.edit().putLong("nextMedication", id - 1).apply()
        return id
    }

    fun setEnabled(c: Context, p: BasalPlan, enabled: Boolean) {
        if (enabled) {
            if (!canEnable(c)) return
            configure(c, p, true)
        } else {
            prefs(c).edit().putBoolean("paused${p.id}", true).apply()
            requireNotNull(c.getSystemService(AlarmManager::class.java)).cancel(intent(c,FIRE,p.id,""))
            logReminderTiming("scheduled cancelled reason=paused")
            clear(c, p.id)
        }
    }

    fun configure(c: Context, p: BasalPlan, enabled: Boolean) {
        clear(c,p.id)
        val edit = prefs(c).edit().remove("paused${p.id}")
        if (enabled) edit.putString("name${p.id}",p.name).putInt("minute${p.id}",p.minute).putString("dose${p.id}",p.dose)
            .putInt("hours${p.id}",p.hours).putInt("weekday${p.id}",p.weekday)
            .putBoolean("medication${p.id}", p.medication)
        else {
            for (field in listOf("name", "minute", "hours", "weekday", "dose", "medication", "attempt", "delivered", "alarmClock"))
                edit.remove("$field${p.id}")
        }
        edit.apply()
        val alarm = requireNotNull(c.getSystemService(AlarmManager::class.java))
        if (enabled) schedule(c,p) else {
            alarm.cancel(intent(c,FIRE,p.id,""))
            logReminderTiming("scheduled cancelled reason=removed")
        }
    }
    // A local slot survives timezone changes and distinguishes the two 12 h doses.
    private fun slotKey(p: BasalPlan, date: String) =
        date.substringBefore('@') + "@" + (date.substringAfter('@', "").toIntOrNull() ?: p.minute)

    private fun delivered(c: Context, p: BasalPlan, date: String) =
        prefs(c).getString("delivered${p.id}", null) == slotKey(p, date)

    fun schedule(c: Context,p: BasalPlan, afterMs: Long = Long.MIN_VALUE) {
        val now = ZonedDateTime.now()
        for (offset in 0L..7L) {
            val day = now.toLocalDate().plusDays(offset)
            for (slot in p.slots(day)) {
                val at = day.atStartOfDay().plusMinutes(slot.toLong()).atZone(now.zone)
                if (at.isAfter(now) && at.toInstant().toEpochMilli() > afterMs) {
                    val occurrence = p.occurrence(day,slot)
                    if (delivered(c,p,occurrence)) continue
                    logReminderTiming("next configured=${LocalTime.MIN.plusMinutes(p.minute.toLong())} " +
                        "slot=${LocalTime.MIN.plusMinutes(slot.toLong())} zone=${now.zone} now=$now")
                    set(c,p.id,occurrence,at.toInstant().toEpochMilli(),FIRE)
                    return
                }
            }
        }
    }
    fun usesAlarmClock(c: Context, id: Long) = prefs(c).getBoolean("alarmClock$id", false)

    fun changeAlarmClock(c: Context, id: Long, enabled: Boolean): Boolean {
        val active = plan(c,id)
        if (active != null && !canEnable(c)) return false
        prefs(c).edit().putBoolean("alarmClock$id",enabled).apply()
        // The same FIRE PendingIntent replaces the next alarm without touching snoozes.
        if (active != null) schedule(c,active)
        return true
    }

    private fun set(c: Context,id: Long,day: String,at: Long,action: String) {
        val manager = requireNotNull(c.getSystemService(AlarmManager::class.java))
        val operation = intent(c,action,id,day,at)
        val clock = action == FIRE && usesAlarmClock(c,id)
        if (clock) {
            val show = c.packageManager.getLaunchIntentForPackage(c.packageName)?.let { launch ->
                PendingIntent.getActivity(c,0,launch,PendingIntent.FLAG_IMMUTABLE)
            }
            manager.setAlarmClock(AlarmManager.AlarmClockInfo(at,show),operation)
        } else {
            manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,operation)
        }
        val kind = when {
            action == FIRE -> "scheduled"
            prefs(c).getBoolean("snoozed$id",false) -> "snooze"
            else -> "retry"
        }
        logReminderTiming("$kind armed due=${localStamp(at)} alarmClock=$clock method=${if (clock) "setAlarmClock" else "setExactAndAllowWhileIdle"}")
    }
    // Resolve the original local slot, not the next one after delivery. A late
    // broadcast must still belong to its own day, including around midnight.
    private fun scheduledAt(p: BasalPlan, occurrence: String): Long? {
        val day = try { LocalDate.parse(occurrence.substringBefore('@')) }
            catch (_: DateTimeException) { return null }
        val slot = p.slots(day).firstOrNull { p.occurrence(day, it) == occurrence } ?: return null
        return day.atStartOfDay().plusMinutes(slot.toLong()).atZone(ZoneId.systemDefault())
            .toInstant().toEpochMilli()
    }

    private fun localStamp(ms: Long) =
        Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toOffsetDateTime()

    private fun logTiming(kind: String, due: Long, received: Long, event: String) {
        logReminderTiming("$kind $event due=${localStamp(due)} " +
            "actual=${localStamp(received)} deltaMs=${received - due}ms")
    }

    fun clear(c: Context,id: Long) {
        BasalAlarmEffects.stop("basal$id")
        val previous = pending(c,id)
        previous?.let { date ->
            requireNotNull(c.getSystemService(AlarmManager::class.java)).cancel(intent(c,"basal.repeat",id,date))
        }
        val repeatAt = prefs(c).getLong("repeat$id",0L)
        prefs(c).edit().remove("pending$id").remove("repeat$id").remove("snoozed$id").apply()
        requireNotNull(c.getSystemService(NotificationManager::class.java)).cancel("basal$id",1)
        if (previous != null) {
            logReminderTiming("cleared notificationCancelled=true repeatCancelRequested=true " +
                "previousRepeat=${if (repeatAt > 0) localStamp(repeatAt).toString() else "none"} at=${OffsetDateTime.now()}")
        }
    }
    private fun notificationManager(c: Context): NotificationManager {
        val nm = requireNotNull(c.getSystemService(NotificationManager::class.java))
        val channel = NotificationChannel(CHANNEL,c.getString(R.string.other_medicines),NotificationManager.IMPORTANCE_HIGH)
        channel.setSound(null,null)
        channel.enableVibration(false)
        nm.createNotificationChannel(channel)
        return nm
    }
    const val TEST = "basal.test"

    private fun screenIntent(c: Context, action: String, id: Long, date: String) =
        Intent(c, BasalReminderActivity::class.java)
            .setAction(action)
            .setData(Uri.parse("glucokin://basal/$id/$action/$date"))
            .putExtra("id", id).putExtra("day", date)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_USER_ACTION)

    private fun showScreen(c: Context, screen: Intent) {
        try {
            c.startActivity(screen)
        } catch (e: RuntimeException) {
            android.util.Log.w("BasalReminder", "Alarm window unavailable; notification remains", e)
        }
    }

    fun test(c: Context, plan: BasalPlan) {
        logReminderTiming("test requested at=${OffsetDateTime.now()}")
        val config = BasalAlertOptions.read(c,plan.id)
        val screen = screenIntent(c,TEST,plan.id,"preview")
            .putExtra("medication",plan.medication).putExtra("name",plan.name).putExtra("minute",plan.minute).putExtra("dose",plan.dose)
        val open = PendingIntent.getActivity(c,0,screen,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(c,CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentTitle(c.getString(plan.titleRes)).setContentText(c.getString(R.string.basal_test) + " · " + plan.name)
            .setContentIntent(open).setTimeoutAfter(60_000).setAutoCancel(true).build()
        notificationManager(c).notify(TEST,1,notification)
        BasalAlarmEffects.play(c,TEST,config)
        if (config.deliveryMode != AlertDeliveryMode.NOTIFICATION_ONLY && !BasalAlarmEffects.glucoseAlertActive()) showScreen(c,screen)
    }
    private fun notify(c: Context,p: BasalPlan,date: String, fromAlarm: Boolean = false, kind: String = "restore", due: Long? = null, silent: Boolean = false): Boolean {
        val config = BasalAlertOptions.read(c,p.id)
        if (plan(c,p.id) != p || due == null) return false
        // Check the intended local time, independent of early or late delivery.
        val local = Instant.ofEpochMilli(due).atZone(ZoneId.systemDefault())
        if (!silent && !config.isActiveAtMinutes(local.hour * 60 + local.minute)) {
            logTiming(kind, due, System.currentTimeMillis(), "outside-window")
            return false
        }
        prefs(c).edit().putString("pending${p.id}",date)
            .putString("delivered${p.id}",slotKey(p,date)).apply()
        val nm = notificationManager(c)
        val screen = screenIntent(c,OPEN,p.id,date)
        val open = PendingIntent.getActivity(c,0,screen,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val fullScreen = config.deliveryMode != AlertDeliveryMode.NOTIFICATION_ONLY && !BasalAlarmEffects.glucoseAlertActive()
        val doseText = if (p.dose.isBlank()) "" else " · " + p.dose + " " + c.getString(R.string.basal_unit)
        val n = NotificationCompat.Builder(c,CHANNEL).setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM).setContentTitle(p.name)
            .setContentText(c.getString(p.titleRes) + " · " + date.substringBefore('@') + " " + LocalTime.MIN.plusMinutes((date.substringAfter('@',"").toIntOrNull() ?: p.minute).toLong()) + doseText)
            .setContentIntent(open)
            .addAction(0,c.getString(R.string.basal_snooze_minutes,config.defaultSnoozeMinutes),intent(c,LATER,p.id,date))
        if (fullScreen && !silent) n.setFullScreenIntent(open,true)
        if (p.medication) n.addAction(0,c.getString(R.string.medication_dismiss),intent(c,CONFIRM,p.id,date))
        else if (p.dose.isNotBlank() && RestrictedMode.current().canEditJournal) n.addAction(0,c.getString(R.string.basal_confirm),intent(c,CONFIRM,p.id,date))
        logTiming(kind, due, System.currentTimeMillis(), "dispatch")
        if (silent) n.setSilent(true) else BasalAlarmEffects.play(c,"basal${p.id}",config)
        nm.notify("basal${p.id}",1,n.build())
        // FIRE and repeat already run from AlarmManager. Do not start a window on boot or time changes.
        if (fromAlarm && fullScreen && nm.areNotificationsEnabled() &&
            (nm.getNotificationChannel(CHANNEL)?.importance ?: 0) >= NotificationManager.IMPORTANCE_HIGH &&
            (android.os.Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent())) {
            showScreen(c,screen)
        }
        return true
    }

    private val deliveryLock = Mutex()
    suspend fun handle(c: Context,i: Intent, received: Long) {
        deliveryLock.withLock { handleLocked(c,i,received) }
    }

    private suspend fun handleLocked(c: Context,i: Intent, received: Long) {
        val id = i.getLongExtra("id",-1)
        val date = i.getStringExtra("day").orEmpty()
        if (i.action in setOf(Intent.ACTION_BOOT_COMPLETED,Intent.ACTION_TIME_CHANGED,Intent.ACTION_TIMEZONE_CHANGED,Intent.ACTION_MY_PACKAGE_REPLACED)) {
            for (p in plans(c)) {
                val old = pending(c,p.id)
                val original = old?.let { scheduledAt(p,it) }
                // Migrate an outstanding notification created before slot tracking.
                if (old != null && original != null && !delivered(c,p,old)) {
                    prefs(c).edit().putString("delivered${p.id}",slotKey(p,old)).apply()
                }
                schedule(c,p)
                if (old == null) continue
                val at = prefs(c).getLong("repeat${p.id}",0)
                val now = System.currentTimeMillis()
                if (original == null || (!p.medication && JournalRepository().hasEntryWithSourceRecordId(key(p.id,old)))) {
                    clear(c,p.id)
                } else if (at > now) {
                    set(c,p.id,old,at,"basal.repeat")
                } else if (old.substringBefore('@') < LocalDate.now().toString() && at < LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()) {
                    clear(c,p.id)
                } else if (at > 0L) {
                    logReminderTiming("restore overdue repeat at=${localStamp(now)}")
                    handleLocked(c, Intent("basal.repeat").putExtra("id",p.id).putExtra("day",old).putExtra("dueAt",at), now)
                } else {
                    notify(c,p,old,due = original,silent = true)
                }
            }
            return
        }
        val p = plan(c,id) ?: return
        val action = i.action ?: return
        if (action != FIRE && pending(c,id) != date) {
            logReminderTiming("ignored reason=no-matching-pending at=${localStamp(received)}")
            return
        }
        val store = prefs(c)
        val due = when (action) {
            FIRE -> scheduledAt(p, date) ?: return
            "basal.repeat" -> store.getLong("repeat$id", 0L).takeIf { it > 0L } ?: return
            else -> null
        }
        val kind = when {
            action == FIRE -> "scheduled"
            store.getBoolean("snoozed$id", false) -> "snooze"
            else -> "retry"
        }
        if (due != null) {
            // Old APKs did not include dueAt. A mismatching timestamp means
            // this broadcast was already superseded by a plan change or snooze.
            val armedAt = i.getLongExtra("dueAt", due)
            logReminderTiming("$kind delivery armedFor=${localStamp(armedAt)} receivedAt=${localStamp(received)} " +
                "configured=${LocalTime.MIN.plusMinutes(p.minute.toLong())} hasDueAt=${i.hasExtra("dueAt")}")
            if (armedAt != due) {
                logTiming(kind, due, received, "superseded")
                return
            }
            if (action == FIRE && delivered(c,p,date)) {
                logTiming(kind, due, received, "duplicate")
                schedule(c,p)
                return
            }
            logTiming(kind, due, received, "received")
            if (action == FIRE) {
                // Early delivery consumes this slot too. Schedule only a later occurrence.
                schedule(c,p, afterMs = due)
                store.edit().remove("attempt$id").remove("repeat$id").remove("snoozed$id").apply()
            } else {
                store.edit().remove("repeat$id").remove("snoozed$id").apply()
            }
        }
        if (!p.medication && JournalRepository().hasEntryWithSourceRecordId(key(id,date))) { clear(c,id); return }
        when (i.action) {
            FIRE, "basal.repeat" -> {
                val config = BasalAlertOptions.read(c,id)
                if (!notify(c,p,date,fromAlarm = true, kind = kind, due = due)) return
                val count = prefs(c).getInt("attempt$id",0)
                logReminderTiming("$kind retryEnabled=${config.retryEnabled} intervalMin=${config.retryIntervalMinutes} " +
                    "attempt=$count limit=${config.retryCount}")
                if (config.retryEnabled && (config.retryCount == 0 || count < config.retryCount)) {
                    val at = System.currentTimeMillis() + config.retryIntervalMinutes.coerceAtLeast(1)*60_000L
                    prefs(c).edit().putInt("attempt$id",count+1).putLong("repeat$id",at).apply()
                    set(c,id,date,at,"basal.repeat")
                }
            }
            LATER -> {
                BasalAlarmEffects.stop("basal$id")
                val at = System.currentTimeMillis() + BasalAlertOptions.read(c,id).defaultSnoozeMinutes.coerceAtLeast(1) * 60_000L
                logReminderTiming("snooze requested at=${localStamp(received)}")
                store.edit().putLong("repeat$id",at).putBoolean("snoozed$id",true).apply()
                set(c,id,date,at,"basal.repeat")
                requireNotNull(c.getSystemService(NotificationManager::class.java)).cancel("basal$id",1)
            }
            CONFIRM -> confirm(c,p,date,p.dose,System.currentTimeMillis())
        }
    }
    suspend fun confirm(c: Context,p: BasalPlan,date: String,dose: String,time: Long) {
        if (pending(c,p.id) != date || plan(c,p.id) != p) return
        if (p.medication) {
            logReminderTiming("dismiss accepted at=${OffsetDateTime.now()}")
            clear(c,p.id)
            return
        }
        if (!RestrictedMode.current().canEditJournal) return
        val units = dose.replace(',','.').toFloatOrNull()?.takeIf { it.isFinite() && it > 0 } ?: return
        val repo = JournalRepository()
        val key = key(p.id,date)
        if (!repo.hasEntryWithSourceRecordId(key)) repo.upsertEntry(JournalEntryInput(timestamp=time,type=JournalEntryType.INSULIN,
            title=p.name,amount=units,insulinPresetId=p.id,sourceRecordId=key))
        logReminderTiming("confirm accepted at=${OffsetDateTime.now()}")
        clear(c,p.id)
    }
}
class BasalReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context,intent: Intent) {
        val received = System.currentTimeMillis()
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { BasalReminder.handle(context,intent,received) }
            finally { pending.finish() }
        }
    }
}
