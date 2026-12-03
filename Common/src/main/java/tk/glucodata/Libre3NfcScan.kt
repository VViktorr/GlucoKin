package tk.glucodata

import android.nfc.Tag
import android.os.Vibrator
import tk.glucodata.drivers.libre3.Libre3ManagedNfc
import tk.glucodata.drivers.libre3.Libre3Persistence

internal object Libre3NfcScan {
    data class Result(val status: Int, val glucose: Int = 0)

    fun scan(curve: GlucoseCurve, activity: MainActivity, vibrator: Vibrator, tag: Tag): Result {
        val result = Libre3ManagedNfc.scanForUi(tag)
        vibrator.cancel()
        if (result[0] == Libre3ManagedNfc.RESULT_PAIRED) {
            LibreNfcScanner.requestBluetoothPermission()
            ScanNfcV.askcalendar = true
            val serial = Libre3ManagedNfc.lastPairedSensorId()
            if (serial != null) {
                val record = Libre3Persistence.loadSensor(activity, serial)
                if (record != null) {
                    val readyAt = record.startTimeMs + record.warmupMinutes * 60_000L
                    val waitMinutes = ((readyAt - System.currentTimeMillis() + 59_999L) / 60_000L).coerceAtLeast(0L)
                    val account = Natives.getlibreAccountIDnumber()
                    val accountId = if ((account and 0xffffffffL) == record.receiverId) account else 0L
                    curve.render.badscan = NfcSensorCalendar.showManaged(
                        activity, serial, waitMinutes, record.startTimeMs, record.expectedEndMs,
                        accountId, Libre3ManagedNfc.lastScanActivated()
                    )
                }
            }
        } else {
            ScanNfcV.failure(vibrator)
        }
        curve.requestRender()
        return Result(result[0], result[1])
    }
}
