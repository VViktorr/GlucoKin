package tk.glucodata

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tk.glucodata.ui.DisplayValues
import tk.glucodata.ui.GlucosePoint
import kotlin.math.roundToInt
import kotlin.math.sin

/** In-memory readings for the debug display pipeline. They never enter native storage or the live publisher. */
internal object DemoGlucoseSource {
    private data class Session(val sensor: Int, val startedAt: Long)
    @Volatile private var session: Session? = null

    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private var updates: Job? = null
    private var alarmBand = 0
    val selectedSensor: Int? get() = session?.sensor

    fun select(sensor: Int?) {
        if (!BuildConfig.SENSOR_DEMO) return
        session = sensor?.let { Session(it, System.currentTimeMillis()) }
        updates?.cancel()
        alarmBand = 0
        Applic.app.getSystemService(NotificationManager::class.java)?.cancel(DEMO_NOTIFICATION_ID)
        refresh()
        updates = if (sensor == null) null else scope.launch {
            while (true) {
                delay(5_000)
                refresh()
            }
        }
    }

    private fun refresh() {
        UiRefreshBus.requestImmediateDataRefresh()
        GlucoseWidget.update()
        updateLocalAlarm()
    }

    private fun updateLocalAlarm() {
        val reading = resolve()?.snapshot ?: return
        val band = when {
            reading.sharedMgdl < 70 -> -1
            reading.sharedMgdl > 180 -> 1
            else -> 0
        }
        if (alarmBand == band) return
        alarmBand = band
        val context = Applic.app
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (band == 0) {
            manager.cancel(DEMO_NOTIFICATION_ID)
            return
        }
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(NotificationChannel(
            DEMO_CHANNEL, "DEMO", NotificationManager.IMPORTANCE_HIGH
        ))
        val title = context.getString(if (band < 0) R.string.low_range else R.string.high_range)
        val notification = Notification.Builder(context, DEMO_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("DEMO · $title")
            .setContentText(reading.primaryStr)
            .setLocalOnly(true)
            .build()
        runCatching { manager.notify(DEMO_NOTIFICATION_ID, notification) }
    }

    private const val DEMO_CHANNEL = "debug_sensor_demo"
    private const val DEMO_NOTIFICATION_ID = 806521

    fun resolve(): CurrentDisplaySource.ResolvedReading? {
        if (!BuildConfig.SENSOR_DEMO) return null
        val selected = session ?: return null
        val step = (System.currentTimeMillis() - selected.startedAt).coerceAtLeast(0L) / 5_000L
        val time = selected.startedAt + step * 5_000L
        val mmol = Applic.unit == 1
        val scale = if (mmol) 18.0182f else 1f
        val points = List(288) { index ->
            val age = 287L - index
            val value = sample(selected.sensor, step - age) / scale
            GlucosePoint(value, "", time - age * 300_000L, rawValue = value)
        }
        val value = points.last().value
        val rate = (value - points[286].value) * scale / 5f
        val number = if (mmol) String.format(Applic.usedlocale, "%.1f", value) else value.roundToInt().toString()
        val label = "$number · DEMO"
        return CurrentDisplaySource.ResolvedReading(
            CurrentDisplaySource.Snapshot(
                time, rate, "DEMO-${selected.sensor + 1}", 0, 0, 0, "demo",
                value, value, value, (value * scale).roundToInt(), mmol,
                DisplayValues(value, primaryStr = label, fullFormatted = label)
            ), points, points
        )
    }

    fun sample(sensor: Int, step: Long): Int =
        (100 + sensor * 8 + 47 * sin(step * .17 + sensor)).roundToInt()
}
