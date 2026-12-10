package tk.glucodata

import android.bluetooth.BluetoothGatt

/** Shared outage state and connection diagnostics for a sensor callback. */
internal class GattSignalState(private val callback: SuperGattCallback) {
    @Volatile private var lossRecorded = false
    @Volatile private var lossNotified = false

    fun markLocalReadingAccepted(sampleTimeMs: Long) {
        val serial = callback.SerialNumber
        if (Applic.isWearable) WatchReadingRoutes.local(serial, sampleTimeMs)
        WearSensorClaim.onLocalReadingAccepted(serial, sampleTimeMs)
        SensorOwnershipRuntime.noteLocalReading(serial, sampleTimeMs)
        callback.charcha[0] = sampleTimeMs
        callback.clearLossOfSignalState()
        // A mirrored reading does not establish that this process owns a local BLE link.
        if (callback.hasLocallyConnectedGatt()) CloneSensorRegistry.markLocalSensor(serial)
    }

    @Synchronized
    fun noteLoss(now: Long) {
        val wallNow = System.currentTimeMillis()
        val serial = callback.SerialNumber
        callback.constatstatusstr = LOSS
        callback.constatchange[1] = now
        if (!lossRecorded) {
            lossRecorded = true
            BleErrorHistory.record(serial, LOSS, wallNow)
        }
        if (!lossNotified && isNotificationSensor() && Applic.app != null) postLoss()
        val lastReading = callback.charcha[0]
        val age = if (lastReading == 0L) "never" else "${(wallNow - lastReading) / 1_000}s ago"
        Log.i(TAG, "$serial loss of signal, last reading $age")
    }

    @Synchronized
    fun clearLoss() {
        val hadLoss = callback.constatstatusstr == LOSS || lossRecorded || lossNotified
        if (callback.constatstatusstr == LOSS) callback.constatstatusstr = ""
        lossRecorded = false
        lossNotified = false
        if (Notify.hasSignalLoss() && isNotificationSensor()) Notify.clearSignalLoss()
        if (hadLoss) Log.i(TAG, "${callback.SerialNumber} loss of signal cleared")
    }

    fun recordEstablishedLinkDrop(status: Int) {
        BleErrorHistory.record(callback.SerialNumber, "Status=$status", System.currentTimeMillis())
    }

    @Synchronized
    fun setConnectionStatus(status: Int, durable: Boolean) {
        if (status == BluetoothGatt.GATT_SUCCESS) {
            if (callback.constatstatusstr.startsWith("Status=")) callback.constatstatusstr = ""
            return
        }
        val label = "Status=$status"
        callback.constatstatusstr = label
        if (durable) BleErrorHistory.record(callback.SerialNumber, label, System.currentTimeMillis())
    }

    @Synchronized
    private fun repostLoss() {
        if (callback.constatstatusstr == LOSS) postLoss()
    }

    private fun postLoss() {
        lossNotified = true
        val lastReading = callback.charcha[0].takeUnless { it == 0L }
            ?: SuperGattCallback.lastfoundL.takeUnless { it == 0L }
            ?: Natives.lastglucosetime()
        Notify.notifySignalLoss(lastReading)
    }

    private fun isNotificationSensor(): Boolean =
        try {
            val main = Natives.lastsensorname()
            val serial = callback.SerialNumber
            main != null && serial != null && SensorIdentity.matches(serial, main)
        } catch (error: Throwable) {
            Log.stack(TAG, "${callback.SerialNumber} isNotificationSensor", error)
            false
        }

    companion object {
        private const val TAG = "SuperGattCallback"
        private const val LOSS = "Loss of signal"

        @JvmStatic
        fun clearCallbackLossState(serial: String?) {
            findCallback(serial)?.clearLossOfSignalState()
        }

        @JvmStatic
        fun resetLossNotificationLatches() {
            for (callback in SensorBluetooth.gattcallbacks) callback?.signalState?.lossNotified = false
        }

        @JvmStatic
        fun repostLossForSelectedSensor(serial: String?) {
            val callback = findCallback(serial) ?: return
            callback.signalState.repostLoss()
        }

        private fun findCallback(serial: String?): SuperGattCallback? {
            if (serial.isNullOrEmpty()) return null
            return SensorBluetooth.gattcallbacks.firstOrNull { callback ->
                val candidate = callback?.SerialNumber
                candidate != null && SensorIdentity.matches(candidate, serial)
            }
        }

        @JvmStatic
        fun describeStatus(status: Int): String = when (status) {
            BluetoothGatt.GATT_SUCCESS -> "success"
            8 -> "link timeout"
            19 -> "peer terminated the link"
            22 -> "local host terminated the link"
            133 -> "GATT error"
            147 -> "connection attempt failed"
            else -> "GATT status $status"
        }
    }
}
