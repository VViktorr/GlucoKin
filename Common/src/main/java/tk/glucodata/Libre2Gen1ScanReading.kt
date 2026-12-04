package tk.glucodata

import android.content.Context

/** Last accepted NFC measurement per sensor. Store mg/dL so changing units is lossless. */
internal object Libre2Gen1ScanReading {
    const val PREFS_NAME = "libre2_gen1_scan_readings"
    const val MAX_AGE_MS = 60_000L
    const val SOURCE = "libre2-gen1-nfc"

    data class Reading(val minute: Int, val time: Long, val mgdl: Int)

    internal fun isFresh(time: Long, now: Long, maxAge: Long): Boolean =
        time > 0L && time <= now && now - time < MAX_AGE_MS && now - time <= maxAge

    private fun preferences() = Applic.app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun key(serial: String) = SensorIdentity.canonicalSensorId(serial) ?: serial

    @Synchronized
    fun fresh(serial: String?, now: Long, maxAge: Long): Reading? {
        if (serial.isNullOrBlank() || Applic.app == null) return null
        val id = key(serial)
        val prefs = preferences()
        val time = prefs.getLong("$id.time", 0L)
        if (!isFresh(time, now, maxAge)) return null
        armExpiry(serial, time)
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
        return store(serial, Reading(minute, time, mgdl))
    }

    @Synchronized
    fun acceptFromPhone(serial: String, reading: Reading): Boolean {
        if (reading.minute !in 0..65535 || !GlucoseValuePlausibility.isPlausibleMgdl(reading.mgdl.toFloat()) ||
            !isFresh(reading.time, System.currentTimeMillis(), MAX_AGE_MS) ||
            reading.minute <= preferences().getInt("${key(serial)}.minute", -1)) return false
        store(serial, reading)
        return true
    }

    private val handler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val deadlines = mutableMapOf<String, Long>()

    @Synchronized
    private fun armExpiry(serial: String, time: Long) {
        val id = key(serial)
        if (deadlines[id] == time) return
        deadlines[id] = time
        val expire = android.app.AlarmManager.OnAlarmListener {
            val stillCurrent = synchronized(this) { deadlines.remove(id, time) }
            if (stillCurrent) {
                val main = SensorIdentity.resolveMainSensor()
                if (SensorIdentity.matches(main, serial) &&
                    CurrentGlucoseSource.getFresh(Notify.glucosetimeout, serial) == null) {
                    GattSignalState.repostLossForSelectedSensor(serial)
                }
                UiRefreshBus.requestDataRefresh()
                GlucoseUpdateBroadcaster.sendNow()
                if (Applic.isWearable) GlucoseValueRefreshAccess.get()?.updateAll()
            }
        }
        val remaining = (time + MAX_AGE_MS - System.currentTimeMillis()).coerceAtLeast(1L)
        val manager = Applic.app.getSystemService(android.app.AlarmManager::class.java)
        if (manager != null && runCatching {
                manager.setExact(android.app.AlarmManager.RTC, time + MAX_AGE_MS,
                    "tk.glucodata:nfc-expiry", expire, handler)
            }.isSuccess) return
        handler.postDelayed({ expire.onAlarm() }, remaining)
    }

    private fun store(serial: String, reading: Reading): Reading {
        val (minute, time, mgdl) = reading
        val id = key(serial)
        armExpiry(serial, time)
        preferences().edit().putInt("$id.minute", minute).putLong("$id.time", time).putInt("$id.mgdl", mgdl).apply()
        return Reading(minute, time, mgdl)
    }

    internal fun measurementTime(minute: Int, age: Int, scannedAt: Long, previousMinute: Int): Long? {
        if (minute <= previousMinute || minute <= 0 || minute > age) return null
        val lag = (age - minute) * 60_000L
        return (scannedAt - lag).takeIf { it > 0 && lag < MAX_AGE_MS }
    }
}
