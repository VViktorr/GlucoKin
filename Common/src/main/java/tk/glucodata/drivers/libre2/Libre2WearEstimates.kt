package tk.glucodata.drivers.libre2

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal object Libre2WearEstimates {
    private val changes = MutableStateFlow(0L)
    val revision = changes.asStateFlow()

    @Synchronized
    fun recordScan(context: Context, serial: String, sample: Libre2WearSample) {
        val prefs = preferences(context)
        val scanned = "$serial.scan"
        if (sample.scannedAtMs < prefs.getLong(scanned, 0L)) return
        prefs.edit()
            .putLong(scanned, sample.scannedAtMs)
            .putInt("$serial.age", sample.ageMinutes)
            .putInt("$serial.last", sample.lastMinute)
            .apply()
        changes.value++
    }

    fun confirmedStart(context: Context, serial: String): Long =
        preferences(context).getLong("$serial.start", 0L)

    @Synchronized
    fun setConfirmedStart(context: Context, serial: String, timeMs: Long) {
        preferences(context).edit().putLong("$serial.start", timeMs).apply()
        changes.value++
    }

    @Synchronized
    fun adjustedDates(context: Context, serial: String, dates: Libre2WearDates): Libre2WearDates? {
        val prefs = preferences(context)
        val sample = Libre2WearSample(
            scannedAtMs = prefs.getLong("$serial.scan", 0L),
            ageMinutes = prefs.getInt("$serial.age", 0),
            lastMinute = prefs.getInt("$serial.last", 0),
        )
        return dates.withConfirmedStart(prefs.getLong("$serial.start", 0L), sample)
    }

    @Synchronized
    fun latestPredictedEnd(context: Context, serial: String, snapshot: LongArray): Long? {
        val bleEnd = snapshot.getOrNull(6)?.takeIf { it > 0L }
        val bleAt = snapshot.getOrNull(7)?.takeIf { it >= 0L } ?: return bleEnd
        val prefs = preferences(context)
        val shortSerial = serial.takeLast(11)
        val scanAt = prefs.getLong("$shortSerial.scan", 0L)
        if (scanAt <= bleAt) return bleEnd

        val start = snapshot[2]
        val duration = snapshot[3] - start
        val age = prefs.getInt("$shortSerial.age", 0)
        val elapsed = age * 60_000L
        if (start <= 0L || scanAt < start || age <= 0 || elapsed > duration) return bleEnd

        return scanAt + duration - elapsed
    }

    private fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences("libre2_wear_estimates", Context.MODE_PRIVATE)
}
