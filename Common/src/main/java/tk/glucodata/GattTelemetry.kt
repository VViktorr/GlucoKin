package tk.glucodata

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.os.Build
import java.util.concurrent.TimeUnit.MILLISECONDS

@SuppressLint("MissingPermission")
internal class GattTelemetry(private val callback: SuperGattCallback) {
    private var usedHighPriority = false

    fun setPriority(gatt: BluetoothGatt?) {
        if (gatt == null) {
            Log.e(TAG, "${callback.SerialNumber} setpriority BluetoothGatt==null")
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return

        if (Natives.getpriority()) {
            gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
            if (Log.doLog) Log.i(TAG, "requestConnectionPriority HIGH")
            usedHighPriority = true
        } else if (usedHighPriority) {
            gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_BALANCED)
            if (Log.doLog) Log.i(TAG, "requestConnectionPriority LOW")
            usedHighPriority = false
        }
    }

    fun requestRssi(gatt: BluetoothGatt?) {
        if (gatt == null || !canRead(gatt)) return
        reads.request(gatt, { read(gatt) }, {
            if (Log.doLog && canRead(gatt)) Log.i(TAG, "${callback.SerialNumber} RSSI callback timed out")
        })
    }

    private fun read(gatt: BluetoothGatt): Boolean {
        // The link may have turned over while another sensor was being sampled.
        if (!canRead(gatt)) return false
        try {
            if (gatt.readRemoteRssi()) return true
            if (Log.doLog) Log.i(TAG, "${callback.SerialNumber} RSSI read rejected by Android")
        } catch (error: RuntimeException) {
            if (Log.doLog) Log.stack(TAG, "${callback.SerialNumber} RSSI request failed", error)
        }
        return false
    }

    fun onRssiResult(gatt: BluetoothGatt?, rssi: Int, status: Int) {
        reads.onResult(gatt)
        if (gatt == null || !canRead(gatt)) return
        if (status == BluetoothGatt.GATT_SUCCESS) callback.readrssi = rssi
        if (Log.doLog) Log.i(TAG, "${callback.SerialNumber} onReadRemoteRssi rssi=$rssi status=$status")
    }

    private fun canRead(gatt: BluetoothGatt): Boolean =
        !callback.stop && callback.mBluetoothGatt === gatt && callback.isRssiLinkConnected(gatt)

    private companion object {
        const val TAG = "SuperGattCallback"
        const val RSSI_TIMEOUT_MILLIS = 5_000L
        val reads = RssiReadQueue<BluetoothGatt>(
            { work -> Applic.scheduler.execute(work) },
            { timeout -> Applic.scheduler.schedule(timeout, RSSI_TIMEOUT_MILLIS, MILLISECONDS) },
        )
    }
}
