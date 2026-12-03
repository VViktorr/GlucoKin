package tk.glucodata

import android.annotation.SuppressLint
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.os.Build
import android.os.ParcelUuid
import androidx.annotation.RequiresApi

@RequiresApi(Build.VERSION_CODES.LOLLIPOP)
@SuppressLint("MissingPermission")
internal class AndroidBleScanner(
    private val bluetooth: SensorBluetooth,
    private val retryIntervalMillis: Long,
) : Scanner {
    private val settings = ScanSettings.Builder().setReportDelay(0).build()
    private var scanner: BluetoothLeScanner? = null

    private val callback = object : ScanCallback() {
        @Synchronized
        private fun processResult(result: ScanResult): Boolean {
            if (!bluetooth.mScanning) {
                Log.i(TAG, "!mScanning")
                return true
            }
            if (SensorBluetooth.gattcallbacks.isEmpty()) {
                if (Log.doLog) Log.w(TAG, "No Sensors to search for")
                bluetooth.stopScan(false)
                return true
            }
            return bluetooth.checkdevice(result.device, result.scanRecord?.deviceName, result)
        }

        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (Log.doLog) Log.d(TAG, "onScanResult")
            processResult(result)
            val sensor = SensorGattCallbacks.matchScan(result.device, result.scanRecord?.deviceName, result)
            if (sensor != null && !SensorOwnershipRuntime.blocksLocalConnection(sensor.SerialNumber)) {
                sensor.onScanResult(result)
            }
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            if (Log.doLog) Log.v(TAG, "onBatchScanResults")
            for (result in results) {
                if (processResult(result)) break
            }
        }

        override fun onScanFailed(errorCode: Int) {
            if (Log.doLog) Log.d(TAG, "BLE SCAN ERROR: scan failed with error code: $errorCode")
            if (errorCode != SCAN_FAILED_ALREADY_STARTED) {
                bluetooth.stopScan(false)
                if (errorCode != SCAN_FAILED_FEATURE_UNSUPPORTED) {
                    bluetooth.scanStarter(retryIntervalMillis)
                }
            }
        }
    }

    override fun init(): Boolean {
        val adapter = bluetooth.adapterForScan()
        if (Log.doLog) Log.i(TAG, "Scanner21.init adapter=${adapter != null}")
        if (adapter == null) return false
        scanner = adapter.bluetoothLeScanner
        return scanner != null
    }

    override fun start(): Boolean {
        val activeScanner = scanner ?: return false
        val filters = serviceFilters()
        if (Log.doLog) Log.i(TAG, "SCAN: calling startScan with ${filters?.let { "${it.size} filters" } ?: "NO FILTERS"}")
        return try {
            activeScanner.startScan(filters, settings, callback)
            true
        } catch (error: Throwable) {
            Log.stack(TAG, error)
            if (Build.VERSION.SDK_INT > 30 && !Applic.mayscan()) Applic.missingScanPermission()
            false
        }
    }

    private fun serviceFilters(): List<ScanFilter>? {
        val filters = mutableListOf<ScanFilter>()
        for (sensor in SensorBluetooth.gattcallbacks) {
            if (!sensor.usesBluetoothDiscovery()) continue
            val service = sensor.getService()
            if (service == null) {
                if (Log.doLog) Log.i(TAG, "SCAN: ${sensor.SerialNumber} has no service filter")
                return null
            }
            if (Log.doLog) Log.i(TAG, "SCAN: add filter $service for ${sensor.SerialNumber}")
            filters.add(ScanFilter.Builder().setServiceUuid(ParcelUuid(service)).build())
        }
        return filters
    }

    override fun stop() {
        val activeScanner = scanner ?: return
        if (Log.doLog) Log.i(TAG, "Scanner21.stop")
        try {
            activeScanner.stopScan(callback)
        } catch (error: Throwable) {
            Log.stack(TAG, error)
        }
    }

    private companion object {
        const val TAG = "SensorBluetooth"
    }
}
