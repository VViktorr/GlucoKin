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
}
