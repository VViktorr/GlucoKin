package tk.glucodata

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor

/** Shared CCCD writes for drivers using the legacy Android GATT subscription API. */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
internal object GattSubscriptions {
    @JvmStatic
    fun disable(serial: String?, gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic): Boolean {
        gatt.setCharacteristicNotification(characteristic, false)
        val descriptor = characteristic.getDescriptor(SuperGattCallback.mCharacteristicConfigDescriptor)
        if (!descriptor.setValue(BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE)) {
            Log.e(TAG, "$serial descriptor.setValue() failed")
            return false
        }
        return gatt.writeDescriptor(descriptor)
    }

    @JvmStatic
    fun enable(
        serial: String?,
        gatt: BluetoothGatt?,
        characteristic: BluetoothGattCharacteristic?,
        value: ByteArray?,
    ): Boolean {
        try {
            val link = requireNotNull(gatt)
            val target = requireNotNull(characteristic)
            val bytes = requireNotNull(value)
            val descriptor = target.getDescriptor(SuperGattCallback.mCharacteristicConfigDescriptor)
            if (!descriptor.setValue(bytes)) {
                Log.e(TAG, "$serial descriptor.setValue() failed")
                return false
            }

            val originalWriteType = target.writeType
            target.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            val written = try {
                link.writeDescriptor(descriptor)
            } finally {
                target.writeType = originalWriteType
            }
            if (!written) {
                Log.e(TAG, "$serial bluetoothGatt.writeDescriptor(descriptor) failed")
                return false
            }

            if (Log.doLog) Log.showbytes("$TAG $serial enableNotification ", bytes)
            if (!link.setCharacteristicNotification(target, bytes[0] != 0.toByte())) {
                Log.e(TAG, "$serial setCharacteristicNotification(${target.uuid}) failed")
                return false
            }
            return true
        } catch (error: Throwable) {
            Log.stack(TAG, "enableGattDescriptor", error)
            return false
        }
    }

    private const val TAG = "SuperGattCallback"
}
