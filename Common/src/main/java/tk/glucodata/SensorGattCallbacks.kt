package tk.glucodata

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanResult
import android.os.Build
import tk.glucodata.drivers.aidex.AiDexNativeFactory

internal object SensorGattCallbacks {
    @JvmStatic
    fun create(name: String, dataPtr: Long): SuperGattCallback {
        if (name.startsWith("X-")) {
            return AiDexNativeFactory.createBleManager(name, dataPtr)
        }

        val hasLibre3 = BuildConfig.libreVersion == 3
        val hasDexcom = BuildConfig.DexCom == 1
        val hasSibionics = BuildConfig.SiBionics == 1
        if (hasLibre3 || hasDexcom || hasSibionics) {
            val version = Natives.getLibreVersion(dataPtr)
            if (hasLibre3 && version == 3) return Libre3GattCallback(name, dataPtr)
            if (hasDexcom) {
                when (version) {
                    0x40 -> return DexGattCallback(name, dataPtr)
                    0x20 -> return AccuGattCallback(name, dataPtr)
                    SensorSourceResolver.SENSOR_KIND_CARESENS_AIR -> return AirGattCallback(name, dataPtr)
                }
            }
            if (hasSibionics && version == 0x10) return SiGattCallback(name, dataPtr)
        }

        return if (Natives.getsensorgen(dataPtr) == 1) {
            Libre2Gen1KotlinGattCallback(name, dataPtr)
        } else {
            Libre2GattCallback(name, dataPtr)
        }
    }

    @JvmStatic
    fun reset(bluetooth: SensorBluetooth, serial: String?, dataPtrOut: LongArray): Boolean {
        if (serial == null) {
            dataPtrOut[0] = 0L
            return false
        }

        bluetooth.stopScanBeforeReset()
        val current = SensorBluetooth.gattcallbacks.firstOrNull { serial == it.SerialNumber }
        if (current != null) {
            if (Log.doLog) Log.d("SensorBluetooth", "reset free $serial")
            dataPtrOut[0] = current.resetdataptr()
            return bluetooth.checkandconnect(current, 0)
        }

        if (Log.doLog) Log.d("SensorBluetooth", "reset add $serial")
        val dataPtr = Natives.getdataptr(serial)
        dataPtrOut[0] = dataPtr
        return bluetooth.addDevice(serial, dataPtr)
    }

    @JvmStatic
    @SuppressLint("MissingPermission")
    fun matchScan(device: BluetoothDevice, advertisedName: String?, scanResult: ScanResult?): SuperGattCallback? {
        try {
            val deviceName = (advertisedName?.takeUnless { it.isEmptyDeviceName() } ?: device.name)
                ?.takeUnless { it.isEmptyDeviceName() }
            if (Log.doLog) Log.i("SensorBluetooth", "deviceName=$deviceName")

            val address = device.address
            val callbacks = SensorBluetooth.gattcallbacks
            for (callback in callbacks) {
                val activeAddress = callback.mActiveDeviceAddress
                if (activeAddress != null && address == activeAddress) {
                    val currentName = callback.mDeviceName
                    if (deviceName != null && (currentName == null || currentName.isEmptyDeviceName())) {
                        callback.mDeviceName = deviceName
                        SensorDisplayName.pushIfChanged()
                    }
                    return callback
                }
            }

            if (deviceName != null) {
                for (callback in callbacks) {
                    if (callback.matchDeviceName(deviceName, address)) {
                        val nameChanged = deviceName != callback.mDeviceName
                        callback.mDeviceName = deviceName
                        if (nameChanged) SensorDisplayName.pushIfChanged()
                        return callback
                    }
                    if (Log.doLog) Log.d("SensorBluetooth", "not: ${callback.SerialNumber}")
                }
            } else if (Log.doLog) {
                Log.d("SensorBluetooth", "Scan returns device without name")
            }

            return scanResult?.let { result -> callbacks.firstOrNull { it.matchScanResult(result) } }
        } catch (error: Throwable) {
            Log.stack("SensorBluetooth", "getCallback", error)
            if (!Applic.canBluetooth()) Applic.missingScanPermission()
            return null
        }
    }

    // Match String.trim() in the original Java scanner, including ASCII control characters.
    private fun String.isEmptyDeviceName(): Boolean = all { it <= ' ' }

    @JvmStatic
    @SuppressLint("MissingPermission")
    fun handleScan(
        bluetooth: SensorBluetooth,
        manager: BluetoothManager?,
        device: BluetoothDevice,
        advertisedName: String?,
        scanResult: ScanResult?,
    ): Boolean {
        try {
            val callback = matchScan(device, advertisedName, scanResult)
            if (callback == null) {
                if (Log.doLog) Log.d("SensorBluetooth", "BLE unknown device")
                return false
            }

            val firstSighting = callback.foundtime == 0L
            var shouldConnect = firstSighting
            if (firstSighting) {
                callback.foundtime = System.currentTimeMillis()
                if (callback.mBluetoothGatt != null && callback.mActiveBluetoothDevice === device) {
                    val state = checkNotNull(manager).getConnectionState(device, BluetoothProfile.GATT)
                    if (state == BluetoothGatt.STATE_CONNECTED || state == BluetoothGatt.STATE_CONNECTING) {
                        shouldConnect = false
                        if (Log.doLog) Log.i("SensorBluetooth", "old device connected state=$state")
                    }
                }
            } else if (Log.doLog) {
                Log.i("SensorBluetooth", "old device connected foundtime=${callback.foundtime}")
            }

            callback.setDevice(device)
            val allFound = SensorBluetooth.everyScanTargetFound(SensorBluetooth.gattcallbacks)
            if (allFound) bluetooth.stopScan(false)
            if (shouldConnect) bluetooth.connectToActiveDevice(callback, 0)
            return allFound
        } catch (error: Throwable) {
            Log.stack("SensorBluetooth", "checkdevice", error)
            if (Build.VERSION.SDK_INT > 30 && !Applic.mayscan()) Applic.missingScanPermission()
            return true
        }
    }
}
