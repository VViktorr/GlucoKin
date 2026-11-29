package tk.glucodata

import java.util.concurrent.TimeUnit.MILLISECONDS
import tk.glucodata.drivers.ManagedBluetoothSensorDriver

/** Applies the native glucose result to the shared live-reading pipeline. */
internal object NativeGlucoseReading {
    @JvmStatic
    fun handle(callback: SuperGattCallback, packed: Long, timeMillis: Long, preferredRawMgdl: Float) {
        process(callback, packed, timeMillis, preferredRawMgdl, 0)
    }

    private fun process(
        callback: SuperGattCallback,
        packed: Long,
        timeMillis: Long,
        preferredRawMgdl: Float,
        retries: Int,
    ) {
        val glucoseTenthsMgdl = packed.toInt()
        val alarm = ((packed shr 48) and 0xffL).toInt()
        val rate = SuperGattCallback.packedRate(packed)
        val serial = callback.SerialNumber
        val managed = callback as? ManagedBluetoothSensorDriver
        val storeLive = managed?.managesLiveRoomStorage() == true && !serial.isNullOrEmpty()
        val viewMode = Natives.getViewMode(callback.dataptr)
        val rawPrimary = viewMode == 1 || viewMode == 3
        val calibrate = LiveCalibrationPolicy.appliesGenericCalibration(
            managed?.integratesUserCalibration(rawPrimary) == true,
        )
        val hasPreferredRaw = preferredRawMgdl.isUsableGlucose()
        val hasNativeReading = glucoseTenthsMgdl != 0
        val fetchRaw = if (hasNativeReading) hasPreferredRaw || viewMode in 1..3 else rawPrimary

        if (hasNativeReading && Log.doLog) Log.i(TAG, "$serial alarm=$alarm")
        val rawMgdl = when {
            !fetchRaw -> Float.NaN
            hasPreferredRaw -> preferredRawMgdl
            else -> LiveReadingHistory.findRawMgdlNear(serial, timeMillis / 1_000L)
        }
        val hasRaw = rawMgdl.isUsableGlucose()
        if (rawPrimary && !hasRaw && retries < 3) {
            if (Log.doLog) {
                val reason = if (hasNativeReading) "History lookup failed" else "RAW mode: no raw value found"
                Log.i(TAG, "$reason, retrying (${retries + 1}/3)...")
            }
            Applic.scheduler.schedule(
                Runnable { process(callback, packed, timeMillis, preferredRawMgdl, retries + 1) },
                200,
                MILLISECONDS,
            )
            return
        }
        if (!hasNativeReading && !(rawPrimary && hasRaw)) {
            if (Log.doLog) Log.i(TAG, "$serial onCharacteristicChanged: Glucose failed")
            callback.charcha[1] = timeMillis
            return
        }

        val autoMgdl = glucoseTenthsMgdl / 10f
        val autoDisplay = if (!hasNativeReading) Float.NaN
            else if (Applic.unit == 1) glucoseTenthsMgdl / (Applic.mgdLmult * 10f) else autoMgdl
        val useRaw = rawPrimary && hasRaw
        var display = if (useRaw) displayUnits(rawMgdl) else autoDisplay
        var mgdl = Math.round(if (useRaw) rawMgdl else autoMgdl)
        if (hasNativeReading && useRaw && Log.doLog) Log.i(TAG, "Using RAW value: $display (mgdl: $mgdl)")

        if (storeLive) {
            LiveReadingHistory.storeInRoom(serial, timeMillis, autoMgdl, rawMgdl, rate)
        } else {
            LiveReadingHistory.syncLegacyRoomHistory(serial, timeMillis)
        }

        val reading = LiveReadingLanes.stock(autoDisplay, if (hasRaw) displayUnits(rawMgdl) else Float.NaN)
        if (calibrate) {
            display = CalibrationAccess.getCalibratedValue(display, timeMillis, rawPrimary, false, serial)
            mgdl = Math.round(display * if (Applic.unit == 1) Applic.mgdLmult else 1f)
        }
        if (!hasNativeReading && Log.doLog) Log.i(TAG, "RAW mode during warmup: using raw=$display mgdl=$mgdl")
        callback.markLocalReadingAccepted(timeMillis)
        SuperGattCallback.dowithglucose(
            serial, mgdl, display, rate, alarm, timeMillis,
            callback.sensorstartmsec, callback.showtime, callback.sensorgen, reading,
        )
        callback.charcha[0] = timeMillis
        HealthConnectExport.write(callback)
        SensorBluetooth.othersworking(callback, timeMillis)
    }

    private fun displayUnits(mgdl: Float): Float = if (Applic.unit == 1) mgdl / Applic.mgdLmult else mgdl

    private fun Float.isUsableGlucose(): Boolean = isFinite() && this > 0f

    private const val TAG = "SuperGattCallback"
}
