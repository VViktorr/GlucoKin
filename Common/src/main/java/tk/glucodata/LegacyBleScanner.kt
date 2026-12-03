package tk.glucodata

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter

@Suppress("DEPRECATION")
@SuppressLint("MissingPermission")
internal class LegacyBleScanner(private val bluetooth: SensorBluetooth) : Scanner {
    private val callback = BluetoothAdapter.LeScanCallback { device, _, record ->
        bluetooth.checkdevice(device, null, null)
        SensorGattCallbacks.matchScan(device, null, null)?.onScanRecord(record)
    }

    override fun init(): Boolean {
        if (Log.doLog) Log.i(TAG, "ArchScanner.init")
        return true
    }

    override fun start(): Boolean {
        if (Log.doLog) Log.d(TAG, "SCAN: starting scan.")
        val callbacks = SensorBluetooth.gattcallbacks
        if (callbacks.isEmpty()) {
            Log.e(TAG, "nothing to scan for")
            return false
        }
        val service = callbacks.singleOrNull()?.getService()
        val adapter = SensorBluetooth.currentScanAdapter()
        return if (service != null) adapter.startLeScan(arrayOf(service), callback)
        else adapter.startLeScan(callback)
    }

    override fun stop() {
        SensorBluetooth.currentScanAdapter().stopLeScan(callback)
    }

    private companion object {
        const val TAG = "SensorBluetooth"
    }
}
