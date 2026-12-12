package tk.glucodata.ui.journal

import android.app.*
import android.content.*
import android.net.Uri
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import tk.glucodata.BasalAlarmEffects
import tk.glucodata.alerts.AlertDeliveryMode
import tk.glucodata.RestrictedMode
import tk.glucodata.R
import tk.glucodata.data.journal.*
import java.time.*

internal data class BasalPlan(val id: Long, val name: String, val minute: Int, val dose: String,
    val hours: Int = 24, val weekday: Int = 1) {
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
    fun plan(c: Context, id: Long): BasalPlan? {
        val p = prefs(c)
        val name = p.getString("name$id", null) ?: return null
        return BasalPlan(id, name, p.getInt("minute$id", 1260), p.getString("dose$id", "").orEmpty(), p.getInt("hours$id",24), p.getInt("weekday$id",1))
    }
    fun plans(c: Context) = prefs(c).all.keys.filter { it.startsWith("name") }
        .mapNotNull { it.removePrefix("name").toLongOrNull()?.let { id -> plan(c,id) } }
    fun pending(c: Context,id: Long) = prefs(c).getString("pending$id", null)
    fun key(id: Long, day: String) = "basal-reminder/$id/$day"
    fun day(time: Long) = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate().toString()
    private fun intent(c: Context, action: String, id: Long, day: String): PendingIntent {
        val i = Intent(c, BasalReminderReceiver::class.java)
            .setAction(action).setData(Uri.parse("glucokin://basal/$id/$action"))
            .putExtra("id", id).putExtra("day",day)
        // User actions retain their original occurrence even when the next reminder opens.
        if (action != FIRE) i.data = Uri.parse("glucokin://basal/$id/$action/$day")
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return PendingIntent.getBroadcast(c,0,i,flags)
    }
    fun configure(c: Context, p: BasalPlan, enabled: Boolean) {
        clear(c,p.id)
        val edit = prefs(c).edit()
        if (enabled) edit.putString("name${p.id}",p.name).putInt("minute${p.id}",p.minute).putString("dose${p.id}",p.dose)
            .putInt("hours${p.id}",p.hours).putInt("weekday${p.id}",p.weekday)
        else edit.remove("name${p.id}")
        edit.apply()
        val alarm = requireNotNull(c.getSystemService(AlarmManager::class.java))
        if (enabled) schedule(c,p) else alarm.cancel(intent(c,FIRE,p.id,""))
    }
    fun schedule(c: Context,p: BasalPlan) {
        val now = ZonedDateTime.now()
        for (offset in 0L..7L) {
            val day = now.toLocalDate().plusDays(offset)
            for (slot in p.slots(day)) {
                val at = day.atStartOfDay().plusMinutes(slot.toLong()).atZone(now.zone)
                if (at.isAfter(now)) {
                    set(c,p.id,p.occurrence(day,slot),at.toInstant().toEpochMilli(),FIRE)
                    return
                }
            }
        }
    }
    private fun set(c: Context,id: Long,day: String,at: Long,action: String) {
        requireNotNull(c.getSystemService(AlarmManager::class.java)).setExactAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,at,intent(c,action,id,day))
    }
    fun clear(c: Context,id: Long) {
        BasalAlarmEffects.stop("basal$id")
        pending(c,id)?.let { date ->
            requireNotNull(c.getSystemService(AlarmManager::class.java)).cancel(intent(c,"basal.repeat",id,date))
        }
        prefs(c).edit().remove("pending$id").remove("repeat$id").apply()
        requireNotNull(c.getSystemService(NotificationManager::class.java)).cancel("basal$id",1)
    }
    private fun notificationManager(c: Context): NotificationManager {
        val nm = requireNotNull(c.getSystemService(NotificationManager::class.java))
        val channel = NotificationChannel(CHANNEL,c.getString(R.string.basal_title),NotificationManager.IMPORTANCE_HIGH)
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
        val config = BasalAlertOptions.read(c,plan.id)
        val screen = screenIntent(c,TEST,plan.id,"preview")
            .putExtra("name",plan.name).putExtra("minute",plan.minute).putExtra("dose",plan.dose)
        val open = PendingIntent.getActivity(c,0,screen,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(c,CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentTitle(c.getString(R.string.basal_title)).setContentText(c.getString(R.string.basal_test) + " · " + plan.name)
            .setContentIntent(open).setTimeoutAfter(60_000).setAutoCancel(true).build()
        notificationManager(c).notify(TEST,1,notification)
        BasalAlarmEffects.play(c,TEST,config)
        if (config.deliveryMode != AlertDeliveryMode.NOTIFICATION_ONLY && !BasalAlarmEffects.glucoseAlertActive()) showScreen(c,screen)
    }
    private fun notify(c: Context,p: BasalPlan,date: String, fromAlarm: Boolean = false) {
        val config = BasalAlertOptions.read(c,p.id)
        if (!config.isActiveNow()) return
        prefs(c).edit().putString("pending${p.id}",date).apply()
        val nm = notificationManager(c)
        val screen = screenIntent(c,OPEN,p.id,date)
        val open = PendingIntent.getActivity(c,0,screen,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val fullScreen = config.deliveryMode != AlertDeliveryMode.NOTIFICATION_ONLY && !BasalAlarmEffects.glucoseAlertActive()
        val doseText = if (p.dose.isBlank()) "" else " · " + p.dose + " " + c.getString(R.string.basal_unit)
        val n = NotificationCompat.Builder(c,CHANNEL).setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM).setContentTitle(p.name)
            .setContentText(c.getString(R.string.basal_title) + " · " + date.substringBefore('@') + " " + LocalTime.MIN.plusMinutes((date.substringAfter('@',"").toIntOrNull() ?: p.minute).toLong()) + doseText)
            .setContentIntent(open)
            .addAction(0,c.getString(R.string.basal_snooze_minutes,config.defaultSnoozeMinutes),intent(c,LATER,p.id,date))
        if (fullScreen) n.setFullScreenIntent(open,true)
        if (p.dose.isNotBlank() && RestrictedMode.current().canEditJournal) n.addAction(0,c.getString(R.string.basal_confirm),intent(c,CONFIRM,p.id,date))
        BasalAlarmEffects.play(c,"basal${p.id}",config)
        nm.notify("basal${p.id}",1,n.build())
        // FIRE and repeat already run from AlarmManager. Do not start a window on boot or time changes.
        if (fromAlarm && fullScreen && nm.areNotificationsEnabled() &&
            (nm.getNotificationChannel(CHANNEL)?.importance ?: 0) >= NotificationManager.IMPORTANCE_HIGH &&
            (android.os.Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent())) {
            showScreen(c,screen)
        }
    }
    suspend fun handle(c: Context,i: Intent) {
        val id = i.getLongExtra("id",-1)
        val date = i.getStringExtra("day").orEmpty()
        if (i.action in setOf(Intent.ACTION_BOOT_COMPLETED,Intent.ACTION_TIME_CHANGED,Intent.ACTION_TIMEZONE_CHANGED,Intent.ACTION_MY_PACKAGE_REPLACED)) {
            for (p in plans(c)) {
                schedule(c,p)
                val old = pending(c,p.id) ?: continue
                val at = prefs(c).getLong("repeat${p.id}",0)
                if (old.substringBefore('@') != LocalDate.now().toString() || JournalRepository().hasEntryWithSourceRecordId(key(p.id,old))) clear(c,p.id)
                else if (at > System.currentTimeMillis()) set(c,p.id,old,at,"basal.repeat")
                else notify(c,p,old)
            }
            return
        }
        val p = plan(c,id) ?: return
        if (i.action == FIRE) {
            schedule(c,p)
            prefs(c).edit().remove("attempt$id").apply()
        }
        else if (pending(c,id) != date) return
        if (JournalRepository().hasEntryWithSourceRecordId(key(id,date))) { clear(c,id); return }
        when (i.action) {
            FIRE, "basal.repeat" -> {
                val config = BasalAlertOptions.read(c,id)
                notify(c,p,date,fromAlarm = true)
                val count = prefs(c).getInt("attempt$id",0)
                if (config.isActiveNow() && config.retryEnabled && (config.retryCount == 0 || count < config.retryCount)) {
                    val at = System.currentTimeMillis() + config.retryIntervalMinutes.coerceAtLeast(1)*60_000L
                    prefs(c).edit().putInt("attempt$id",count+1).putLong("repeat$id",at).apply()
                    set(c,id,date,at,"basal.repeat")
                }
            }
            LATER -> {
                BasalAlarmEffects.stop("basal$id")
                val at = System.currentTimeMillis() + BasalAlertOptions.read(c,id).defaultSnoozeMinutes.coerceAtLeast(1) * 60_000L
                set(c,id,date,at,"basal.repeat")
                prefs(c).edit().putLong("repeat$id",at).apply()
                requireNotNull(c.getSystemService(NotificationManager::class.java)).cancel("basal$id",1)
            }
            CONFIRM -> confirm(c,p,date,p.dose,System.currentTimeMillis())
        }
    }
    suspend fun confirm(c: Context,p: BasalPlan,date: String,dose: String,time: Long) {
        if (!RestrictedMode.current().canEditJournal || pending(c,p.id) != date || plan(c,p.id) != p) return
        val units = dose.replace(',','.').toFloatOrNull()?.takeIf { it.isFinite() && it > 0 } ?: return
        val repo = JournalRepository()
        val key = key(p.id,date)
        if (!repo.hasEntryWithSourceRecordId(key)) repo.upsertEntry(JournalEntryInput(timestamp=time,type=JournalEntryType.INSULIN,
            title=p.name,amount=units,insulinPresetId=p.id,sourceRecordId=key))
        clear(c,p.id)
    }
}
class BasalReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context,intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { BasalReminder.handle(context,intent) }
            finally { pending.finish() }
        }
    }
}
