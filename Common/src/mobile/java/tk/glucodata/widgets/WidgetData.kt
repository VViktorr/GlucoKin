package tk.glucodata.widgets

import android.content.Context
import tk.glucodata.Applic
import tk.glucodata.CurrentDisplaySource
import tk.glucodata.DisplayDataState
import tk.glucodata.GlucosePoint
import tk.glucodata.Natives
import tk.glucodata.Notify
import tk.glucodata.R
import tk.glucodata.SensorIdentity
import tk.glucodata.SensorVisuals
import tk.glucodata.NotificationHistorySource
import tk.glucodata.DisplayTrendSource
import tk.glucodata.WidgetDisplaySource
import java.util.Calendar
import kotlin.math.abs

data class WidgetRange(
    val veryLow: Float,
    val low: Float,
    val high: Float,
    val veryHigh: Float
)

data class WidgetRangeStats(
    val veryLow: Float,
    val low: Float,
    val inRange: Float,
    val high: Float,
    val veryHigh: Float,
    val average: Float
)

data class WidgetSnapshot(
    val now: Long,
    val current: CurrentDisplaySource.Snapshot?,
    val history: List<GlucosePoint>,
    val dataState: DisplayDataState.Status,
    val sensorSerial: String?,
    val viewMode: Int,
    val hasCalibration: Boolean,
    val statusText: String?,
    val delta: Float?,
    val range: WidgetRange,
    val isMmol: Boolean,
    val sensorDays: WidgetSensorDays? = null,
    val sensorColor: Int? = null
) {
    val hasFreshReading: Boolean get() = current != null && dataState.isFresh
    val valueText: String get() = current?.primaryStr ?: "—"
    val rate: Float get() = current?.displayRate ?: Float.NaN
    val unitText: String get() = if (isMmol) "mmol/L" else "mg/dL"

    fun stats(period: WidgetStatsPeriod): WidgetRangeStats? {
        val from = if (period == WidgetStatsPeriod.TODAY) {
            Calendar.getInstance().apply {
                timeInMillis = now
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        } else now - period.hours * 3_600_000L
        val points = history.filter { it.timestamp >= from && it.value.isFinite() && it.value > 0.1f }
        if (points.isEmpty()) return null
        var veryLow = 0; var low = 0; var inRange = 0; var high = 0; var veryHigh = 0
        var sum = 0.0
        points.forEach { point ->
            val v = point.value
            sum += v
            when {
                v < range.veryLow -> veryLow++
                v < range.low -> low++
                v <= range.high -> inRange++
                v <= range.veryHigh -> high++
                else -> veryHigh++
            }
        }
        val n = points.size.toFloat()
        return WidgetRangeStats(veryLow/n, low/n, inRange/n, high/n, veryHigh/n, (sum/points.size).toFloat())
    }
}

data class WidgetSensorDays(val total: Int, val endMs: Long) {
    fun remainingAt(nowMs: Long): Float =
        ((endMs - nowMs) / 86_400_000.0).coerceIn(0.0, total.toDouble()).toFloat()
}

object WidgetDataSource {
    private fun thresholds(): WidgetRange {
        val fallback = if (Applic.unit == 1) WidgetRange(3.0f, 3.9f, 10.0f, 13.9f)
        else WidgetRange(54f, 70f, 180f, 250f)
        return try {
            val low = Natives.targetlow()
            val high = Natives.targethigh()
            val margin = if (Applic.unit == 1) 1.0f else 18.0f
            val veryLow = if (Natives.hasalarmverylow()) Natives.alarmverylow() else low - margin
            val veryHigh = if (Natives.hasalarmveryhigh()) Natives.alarmveryhigh() else high + margin
            WidgetRange(veryLow, low, high, veryHigh)
        } catch (_: Throwable) { fallback }
    }

    fun load(context: Context, historyMillis: Long): WidgetSnapshot =
        read(context, historyMillis, armDeadline = true)

    internal fun preview(context: Context, historyMillis: Long): WidgetSnapshot =
        read(context, historyMillis, armDeadline = false)

    // Keep the dashboard's selected order for the colours, then include other active sensors.
    internal fun sensorOrder(): List<String> {
        val primary = WidgetDisplaySource.resolveActiveSensorSerial()
        val available = SensorIdentity.distinctLogicalSensorIds(buildList<String?> {
            add(primary)
            runCatching { Natives.activeSensors()?.forEach { add(it) } }
            // Legacy callbacks may survive a finished sensor. Only drivers that manage
            // their own active list can add a sensor missing from Natives.activeSensors().
            runCatching {
                tk.glucodata.SensorBluetooth.mygatts()?.forEach { driver ->
                    if (driver is tk.glucodata.drivers.ManagedBluetoothSensorDriver &&
                        driver.isManagedOutsideNativeActiveSet()
                    ) add(driver.SerialNumber)
                }
            }
            if (tk.glucodata.BuildConfig.SENSOR_DEMO) {
                val demo = tk.glucodata.DemoGlucoseSource
                demo.registeredFamilies().forEach { add(demo.serial(it)) }
            }
        })
        if (available.size < 2) return available
        val selected = tk.glucodata.MultiSensorSelection.selectedAvailable(available, primary)
        return SensorIdentity.distinctLogicalSensorIds(listOf(primary) + selected + available)
    }

    internal fun forSensor(context: Context, historyMillis: Long, pinned: String?): WidgetSnapshot {
        val order = sensorOrder()
        val index = if (pinned == null) order.indices.firstOrNull() ?: -1 else
            order.indexOfFirst { SensorIdentity.matches(it, pinned) }
        val serial = order.getOrNull(index) ?: pinned
        val reading = read(context, historyMillis, armDeadline = true, page = serial,
            unavailable = pinned != null && index < 0)
        return if (index < 0) reading else reading.copy(sensorColor = SensorVisuals.distinctColorArgbs(order)[index])
    }

    private fun read(context: Context, historyMillis: Long, armDeadline: Boolean, page: String? = null, unavailable: Boolean = false): WidgetSnapshot {
        val now = System.currentTimeMillis()
        val serial = page ?: WidgetDisplaySource.resolveActiveSensorSerial()
        val current = if (unavailable) null else WidgetDisplaySource.resolveWidgetSnapshot(Notify.glucosetimeout, serial)
            ?.takeIf { page == null || SensorIdentity.matches(it.sensorId, page) }
        val history: List<GlucosePoint> = if (unavailable) emptyList() else if (page == null) {
            WidgetDisplaySource.resolveChartHistory(current, historyMillis)
        } else {
            // The merged dashboard timeline can contain another sensor at the same time.
            val start = (now - historyMillis).coerceAtLeast(0L)
            val points = runCatching {
                NotificationHistorySource.getDisplayHistory(start, Applic.unit == 1, page)
                    .filter { it.sensorSerial == null || SensorIdentity.matches(it.sensorSerial, page) }
            }.getOrDefault(emptyList())
            DisplayTrendSource.augmentHistory(points, current, page, start)
        }
        val display = WidgetDisplaySource.resolveDisplaySnapshot(current, history, serial)
            ?.takeIf { page == null || SensorIdentity.matches(it.sensorId, page) }
        val state = WidgetDisplaySource.resolveDataState(display, history, serial)
        val viewMode = display?.viewMode ?: WidgetDisplaySource.resolveViewMode(serial)
        if (armDeadline && state.isFresh) {
            tk.glucodata.GlucoseUpdateBroadcaster.armFreshnessDeadline(state.latestTimestampMillis)
        }
        val status = statusText(context, serial, state)
        return WidgetSnapshot(
            now = now,
            current = display,
            history = history,
            dataState = state,
            sensorSerial = serial,
            viewMode = viewMode,
            hasCalibration = WidgetDisplaySource.hasCalibration(serial, viewMode),
            statusText = status,
            delta = delta(display, history),
            range = thresholds(),
            isMmol = Applic.unit == 1,
            sensorDays = sensorDays(context, serial),
            sensorColor = serial?.let { SensorVisuals.colorArgb(it) }
        )
    }

    private fun sensorDays(context: Context, serial: String?): WidgetSensorDays? {
        val sensor = tk.glucodata.SensorIdentity.resolveNativeHistorySensorNames(serial)
            .firstNotNullOfOrNull { name -> runCatching { Natives.getSensorUiSnapshot(name) }.getOrNull() }
            ?: return null
        val start = sensor.getOrNull(2)?.takeIf { it > 0L } ?: return null
        val observedEnd = serial?.let {
            tk.glucodata.drivers.libre2.Libre2WearEstimates.latestPredictedEnd(context, it, sensor)
        }
        val expectedEnd = observedEnd?.takeIf { it > start } ?: sensor.getOrNull(3) ?: 0L
        val officialEnd = sensor.getOrNull(4) ?: 0L
        // The expected end includes any extra wear time reported by the sensor backend.
        val end = expectedEnd.takeIf { it > start } ?: officialEnd
        if (end <= start) return null
        fun days(milliseconds: Long): Int =
            if (milliseconds > 0L) (1L + (milliseconds - 1L) / 86_400_000L).toInt() else 0

        return WidgetSensorDays(days(end - start), end)
    }

    private fun delta(current: CurrentDisplaySource.Snapshot?, history: List<GlucosePoint>): Float? {
        val point = current ?: return null
        val previous = history.asReversed().firstOrNull {
            it.timestamp < point.timeMillis - 30_000L &&
                it.timestamp >= point.timeMillis - 10 * 60_000L &&
                (it.sensorSerial == null || tk.glucodata.SensorIdentity.matches(it.sensorSerial, point.sensorId))
        } ?: return null
        val previousValue = CurrentDisplaySource.resolveDisplayValuesForPoint(
            previous, point.viewMode, point.isMmol, point.sensorId
        ).primaryValue
        return (point.primaryValue - previousValue).takeIf {
            it.isFinite() && previousValue > 0f && point.primaryValue > 0f
        }
    }

    fun statusText(context: Context, serial: String?, state: DisplayDataState.Status): String? =
        tk.glucodata.WidgetStatusText.resolve(context, serial, state)
}
