package tk.glucodata

import android.nfc.Tag
import android.os.SystemClock
import android.view.View
import android.widget.Toast
import tk.glucodata.settings.Settings

/** Coordinates a tag scan and the associated UI and Bluetooth permission work. */
internal object LibreNfcScanner {
    private var requestPermission = false

    @JvmStatic
    fun requestBluetoothPermission() {
        requestPermission = true
    }

    @JvmStatic
    fun scan(curve: GlucoseCurve, tag: Tag) {
        requestPermission = false
        val activity = curve.context as MainActivity
        ScanNfcV.dismissMenusBeforeScan(activity)
        val vibrator = ScanNfcV.getvibrator(activity)!!
        ScanNfcV.startvibration(vibrator)
        curve.render.stepresult = GlucoseCurve.STEPBACK
        if (!tk.glucodata.drivers.libre3.Libre3ManagedNfc.isLibre3Tag(tag) && !Natives.gethaslibrary()) {
            vibrator.cancel()
            ScanNfcV.failure(vibrator)
            return
        }

        var glucose = 0
        val status = try {
            val startedAt = SystemClock.elapsedRealtime()
            val uid = tag.id
            if (Log.doLog) {
                val sensorId = uid.reversed().joinToString("") { "%02X".format(it.toInt() and 0xff) }
                Log.i(TAG, "TAG::sensid=$sensorId")
            }
            val libre3 = uid.size == 8 && uid[6] != 7.toByte()
            val info = AlgNfcV.nfcinfotimes(tag, if (libre3 || Log.doLog) 1 else 10)
            val serial = if (info?.size == 6) Natives.getserial(uid, info) else null
            when {
                RestrictedMode.refusesNfcSensor(libre3, serial) -> {
                    vibrator.cancel()
                    Applic.argToaster(activity, activity.getString(R.string.restricted_sensors_locked), Toast.LENGTH_LONG)
                    17
                }
                info?.size != 6 -> {
                    if (libre3) {
                        val result = Libre3NfcScan.scan(curve, activity, vibrator, tag)
                        glucose = result.glucose
                        result.status
                    } else {
                        if (Log.doLog) Log.i(TAG, "Read Tag Info Error")
                        vibrator.cancel()
                        17
                    }
                }
                else -> {
                    val data = AlgNfcV.readNfcTag(tag, uid, info)
                    if (data == null) {
                        vibrator.cancel()
                        if (Log.doLog) Log.i(TAG, "Read Tag Data Error")
                        18
                    } else {
                        curve.render.badscan = 0xff
                        curve.requestRender()
                        if (Log.doLog) Log.d(TAG, "Read Tag")
                        val gen1 = Gen2.getversion(info) == 1
                        val reading = LibreNfcScanResult.decode(uid, info, data, startedAt, gen1)
                        glucose = reading and 0xffff
                        Log.format("glucose=%.1f\n", glucose.toFloat() / Applic.mgdLmult)
                        LibreNfcScanResult.handle(curve, activity, vibrator, tag, uid, info, gen1, reading shr 16, glucose)
                    }
                }
            }
        } catch (error: Throwable) {
            vibrator.cancel()
            Log.stack(TAG, error.message ?: "unknown error", error)
            ScanNfcV.failure(vibrator)
            19
        }
        if (glucose == 0) {
            curve.render.badscan = status
            ScanNfcV.failure(vibrator)
        }

        curve.requestRender()
        if (curve.waitnfc) {
            curve.waitnfc = false
            (curve.context as MainActivity).setnfc()
        }
        val shouldRequestPermission = requestPermission
        activity.runOnUiThread {
            activity.curve.numcontrol?.visibility = View.GONE
            activity.curve.numberview.closenumview()
            Settings.closeview()
            if (shouldRequestPermission) activity.finepermission()
        }
    }

    private const val TAG = "ScanNfcV"
}
