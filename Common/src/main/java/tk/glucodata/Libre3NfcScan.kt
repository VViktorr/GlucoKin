package tk.glucodata

import android.nfc.Tag
import android.os.Build
import android.os.Vibrator

internal object Libre3NfcScan {
    data class Result(val status: Int, val glucose: Int = 0)

    fun scan(curve: GlucoseCurve, activity: MainActivity, vibrator: Vibrator, tag: Tag): Result {
        if (Build.VERSION.SDK_INT < 26) {
            log("No Libre 3 Android <8")
            curve.requestRender()
            return Result(0xf9)
        }

        val stream = Libre3.libre3NFC(tag)
        vibrator.cancel()
        val result = when {
            stream == 2L -> Result(status(0xfd, "streamptr==2"))
            BuildConfig.libreVersion != 3 -> Result(status(0xfe, "libreVersion!=3"))
            stream in 0L..6L -> Result(nativeStatus(stream))
            else -> acceptSensor(curve, activity, stream)
        }
        if (result.status != 0xfc) ScanNfcV.failure(vibrator)
        curve.requestRender()
        return result
    }

    private fun nativeStatus(stream: Long): Int =
        when (stream) {
            0L -> if (Natives.getlibreAccountIDnumber() == 0L) status(0xf8, "zero account ID")
                else status(0xfa, "streamptr==0")
            1L -> status(0xfb, "streamptr==1")
            3L -> status(0xfa, "0<streamptr<4")
            5L -> status(13, "terminated")
            6L -> status(4, "ended")
            else -> 0x100000
        }

    private fun acceptSensor(curve: GlucoseCurve, activity: MainActivity, stream: Long): Result {
        val serial = Natives.getSensorName(stream)
        if (serial == null) {
            log("name==null")
            Natives.freedataptr(stream)
            return Result(0xfa)
        }
        log("scanned $serial")
        if (SensorBluetooth.resetDeviceOrFree(stream, serial)) LibreNfcScanner.requestBluetoothPermission()
        ScanNfcV.askcalendar = true
        curve.render.badscan = NfcSensorCalendar.show(activity, 0xfc, serial, Natives.getlibreAccountIDnumber())
        return Result(0xfc, 1)
    }

    private fun status(code: Int, message: String): Int {
        log(message)
        return code
    }

    private fun log(message: String) {
        if (Log.doLog) Log.i("ScanNfcV", message)
    }
}
