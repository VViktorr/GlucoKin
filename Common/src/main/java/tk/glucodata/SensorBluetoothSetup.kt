package tk.glucodata

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context

internal object SensorBluetoothSetup {
    @JvmStatic
    @SuppressLint("MissingPermission")
    fun initialize(bluetooth: SensorBluetooth): Boolean {
        if (Log.doLog) Log.v(TAG, "initializeBluetooth")
        if (!Applic.canBluetooth()) {
            Applic.missingScanPermission()
            Log.e(TAG, "No Bluetooth permission")
            return false
        }

        val manager = Applic.app.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager?
        SensorBluetooth.setBluetoothManager(manager)
        if (manager == null) {
            if (Log.doLog) Log.i(TAG, "BluetoothManager unavailable")
            return false
        }
        val adapter = manager.adapter
        SensorBluetooth.setBluetoothAdapter(adapter)
        if (adapter == null) {
            if (Log.doLog) Log.i(TAG, "BluetoothAdapter unavailable")
            return false
        }

        val callbacks = SensorBluetooth.gattcallbacks
        if (callbacks.isEmpty()) {
            if (Log.doLog) Log.i(TAG, "initializeBluetooth no gattcallbacks")
            return false
        }
        for (callback in callbacks) {
            val address = callback.mActiveDeviceAddress ?: continue
            if (BluetoothAdapter.checkBluetoothAddress(address)) {
                Log.i(TAG, "checkBluetoothAddress($address) succeeded")
                callback.mActiveBluetoothDevice = adapter.getRemoteDevice(address)
            } else {
                Log.i(TAG, "checkBluetoothAddress($address) failed")
                callback.setDeviceAddress(null)
            }
        }
        bluetooth.addReceivers()
        return bluetooth.connectToAllActiveDevices(0)
    }

    private const val TAG = "SensorBluetooth"
}
