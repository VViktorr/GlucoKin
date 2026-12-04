package tk.glucodata

import android.content.Context

/** Last accepted NFC measurement per sensor. Store mg/dL so changing units is lossless. */
internal object Libre2Gen1ScanReading {
    const val PREFS_NAME = "libre2_gen1_scan_readings"
    const val SOURCE = "libre2-gen1-nfc"

    data class Reading(val minute: Int, val time: Long, val mgdl: Int) {
        fun point() = GlucosePoint(time, mgdl.toFloat())
    }

    private fun preferences() = Applic.app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun key(serial: String) = SensorIdentity.canonicalSensorId(serial) ?: serial

    @Synchronized
    fun fresh(serial: String?, now: Long, maxAge: Long): Reading? {
        if (serial.isNullOrBlank() || Applic.app == null) return null
        val id = key(serial)
        val prefs = preferences()
        val time = prefs.getLong("$id.time", 0L)
        if (time <= 0 || time > now || now - time > minOf(maxAge, Notify.glucosetimeout)) return null
        return Reading(prefs.getInt("$id.minute", -1), time, prefs.getInt("$id.mgdl", 0))
            .takeIf { GlucoseValuePlausibility.isPlausibleMgdl(it.mgdl.toFloat()) }
    }

    @Synchronized
    fun accept(serial: String, records: ShortArray, scannedAt: Long, mgdl: Int): Reading? {
        if (!GlucoseValuePlausibility.isPlausibleMgdl(mgdl.toFloat())) return null
        val id = key(serial)
        val prefs = preferences()
        val minute = records[240].toInt() and 0xffff
        val age = records[254].toInt() and 0xffff
        val time = measurementTime(minute, age, scannedAt, prefs.getInt("$id.minute", -1)) ?: return null
        prefs.edit().putInt("$id.minute", minute).putLong("$id.time", time).putInt("$id.mgdl", mgdl).apply()
        return Reading(minute, time, mgdl)
    }

    internal fun measurementTime(minute: Int, age: Int, scannedAt: Long, previousMinute: Int): Long? {
        if (minute <= previousMinute || minute <= 0 || minute > age) return null
        val lag = (age - minute) * 60_000L
        return (scannedAt - lag).takeIf { it > 0 && lag <= Notify.glucosetimeout }
    }
}
