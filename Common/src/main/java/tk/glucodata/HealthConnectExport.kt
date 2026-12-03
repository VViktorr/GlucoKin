package tk.glucodata

import android.os.Build

/** Exports the native glucose history after a local live reading is accepted. */
internal object HealthConnectExport {
    @JvmStatic
    fun write(callback: SuperGattCallback) {
        if (Applic.isWearable || !Natives.gethealthConnect() || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return
        }

        val sensorPtr = callback.nativeSensorPtr()
        // A sensor without a native record must leave the other sensors eligible to export.
        if (sensorPtr == 0L || !claimExport(callback)) return

        HealthConnectAccess.get()?.writeAll(sensorPtr, callback.SerialNumber)
    }

    private fun claimExport(callback: SuperGattCallback): Boolean {
        if (SensorBluetooth.blueone == null) return true
        val callbacks = SensorBluetooth.gattcallbacks
        if (callbacks.size <= 1) return true
        if (callback.stopHealth) return false

        for (other in callbacks) {
            if (other !== callback) other.stopHealth = true
        }
        return true
    }
}
