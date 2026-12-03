package tk.glucodata

import android.annotation.SuppressLint
import android.nfc.Tag
import android.os.VibrationEffect
import android.os.Vibrator

/** Applies the status and reading returned by a Libre scan with a six-byte patch info record. */
@SuppressLint("MissingPermission")
internal object LibreNfcScanResult {
    @JvmStatic
    fun decode(uid: ByteArray, info: ByteArray, data: ByteArray, startedAt: Long, libre2Gen1: Boolean): Int =
        if (libre2Gen1) Libre2Gen1Nfc.processScan(uid, info, data, startedAt)
        else Natives.nfcdata(uid, info, data)

    @JvmStatic
    fun handle(
        curve: GlucoseCurve,
        activity: MainActivity,
        vibrator: Vibrator,
        tag: Tag,
        uid: ByteArray,
        info: ByteArray,
        libre2Gen1: Boolean,
        status: Int,
        glucose: Int,
    ): Int {
        val serial = Natives.getserial(uid, info)
        val result = if (libre2Gen1) Libre2Gen1Nfc.handleScanResult(uid, serial, status, glucose)
        else updateLegacySession(uid, serial, status, glucose)

        if (Log.doLog) Log.d(TAG, "Badscan $result")
        vibrator.cancel()
        var displayStatus = if (libre2Gen1) {
            Libre2Gen1Nfc.handleStreamingStatus(tag, info, serial, result)
        } else {
            result
        }

        when (displayStatus and 0xff) {
            8 -> {
                enableStreaming(tag, uid, info)
                displayStatus = 0
            }
            9 -> {
                val currentSerial = Natives.getserial(uid, info)
                if (Log.doLog) Log.d(TAG, "Streaming enabled, resetDevice $currentSerial")
                resetBle(currentSerial)
                displayStatus = 0
            }
            4 -> SensorBluetooth.sensorEnded(Natives.getserial(uid, info))
            3 -> if (glucose == 0) {
                activate(activity, vibrator, tag, uid, info)
                displayStatus = 0
            }
            0x85, 5 -> {
                if ((displayStatus and 0xff) == 0x85) {
                    enableStreaming(tag, uid, info)
                    displayStatus = displayStatus and 0x80.inv()
                }
                vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(50, 300, 100, 10), -1))
                curve.render.badscan = ScanNfcV.calendar(activity, displayStatus, Natives.getserial(uid, info), 0)
            }
            0x87, 7 -> {
                if ((displayStatus and 0xff) == 0x87) {
                    enableStreaming(tag, uid, info)
                    displayStatus = displayStatus and 0x80.inv()
                }
                vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(50, 150, 50, 50, 12, 8, 15, 73), -1))
                curve.render.badscan = ScanNfcV.calendar(activity, displayStatus, Natives.getserial(uid, info), 0)
            }
        }
        return displayStatus
    }

    private fun updateLegacySession(uid: ByteArray, serial: String?, status: Int, glucose: Int): Int {
        val result = status and ScanNfcV.RESTART_BLE_FLAG.inv()
        if (result != status) {
            if (Log.doLog) Log.d(TAG, "State rebuilt, resetDevice $serial")
            resetBle(serial)
        }
        if (ScanNfcV.shouldSyncDecodedHistory(result, glucose)) {
            HistorySyncAccess.mergeFullSyncForSensor(serial)
        }
        if (Libre2Gen1Nfc.shouldResetAfterActivation(uid, result, glucose)) {
            resetBle(serial)
            Libre2Gen1Nfc.clearPendingActivation()
        }
        return result
    }

    private fun activate(activity: MainActivity, vibrator: Vibrator, tag: Tag, uid: ByteArray, info: ByteArray) {
        val success = AlgNfcV.activate(tag, info, uid)
        if (success) {
            val timings = longArrayOf(20, 10, 40, 5, 2, 15, 35, 7, 12)
            val amplitudes = intArrayOf(0, 255, 0, 255, 0, 255, 0, 255, 0)
            vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
            Libre2Gen1Nfc.rememberActivation(uid)
        } else {
            ScanNfcV.failure(vibrator)
        }
        activity.runOnUiThread { activity.activateresult(success) }
    }

    @JvmStatic
    fun enableStreaming(tag: Tag, uid: ByteArray, info: ByteArray): Boolean {
        if (!Natives.streamingAllowed()) {
            if (Log.doLog) Log.d(TAG, "!Natives.streamingAllowed()")
            return false
        }
        if (!AlgNfcV.enableStreaming(tag, info)) {
            if (Log.doLog) Log.d(TAG, "Enable streaming failed")
            return false
        }
        val serial = Natives.getserial(uid, info)
        if (Log.doLog) Log.d(TAG, "Streaming enabled, resetDevice $serial")
        resetBle(serial)
        return true
    }

    @JvmStatic
    fun resetBle(serial: String?) {
        if (SensorBluetooth.resetDevice(serial)) LibreNfcScanner.requestBluetoothPermission()
    }

    private const val TAG = "ScanNfcV"
}
