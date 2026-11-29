package tk.glucodata

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.os.Build

@SuppressLint("MissingPermission")
internal object AndroidGattTransport {
    @JvmStatic
    @Suppress("DEPRECATION")
    fun open(device: BluetoothDevice, autoConnect: Boolean, callback: BluetoothGattCallback): BluetoothGatt? =
        if (Applic.isWearable || Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            device.connectGatt(Applic.app, autoConnect, callback, BluetoothDevice.TRANSPORT_LE)
        } else {
            device.connectGatt(Applic.app, autoConnect, callback)
        }

    @JvmStatic
    fun disconnectAndClose(gatt: BluetoothGatt) {
        try {
            gatt.disconnect()
        } finally {
            gatt.close()
        }
    }

    // The deadline holds the callback's monitor, which also guards GATT replacement.
    @JvmStatic
    fun retryExpiredAttempt(callback: SuperGattCallback, attempt: BluetoothGatt) {
        if (callback.mBluetoothGatt !== attempt || callback.stop ||
            (callback.dataptr == 0L && !callback.allowConnectWithoutDataptr()) ||
            CloneSensorRegistry.isCloneSensor(callback.SerialNumber) ||
            SensorOwnershipRuntime.blocksLocalConnection(callback.SerialNumber)
        ) return

        Log.i("SuperGattCallback", "${callback.SerialNumber} no connection result before deadline; retrying")
        callback.onConnectionAttemptTimeout()
        callback.closeGattTransport()
        callback.connectDevice(0)
    }
}
