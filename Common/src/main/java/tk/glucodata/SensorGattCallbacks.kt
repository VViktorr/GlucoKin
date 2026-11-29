package tk.glucodata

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
}
