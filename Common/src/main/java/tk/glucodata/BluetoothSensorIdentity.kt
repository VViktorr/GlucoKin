package tk.glucodata

import tk.glucodata.drivers.ManagedBluetoothSensorDriver

/** Identity and native roster filtering, shared by the Java Bluetooth facade and Kotlin callers. */
internal object BluetoothSensorIdentity {
    @JvmStatic
    fun indexOfMatching(sensors: Array<out String?>?, serial: String?): Int {
        if (sensors == null || !SensorIdentity.isUsableSensorId(serial)) return -1
        return sensors.indexOfFirst { SensorIdentity.matches(it, serial) }
    }

    @JvmStatic
    fun distinctRuntimeSensorIds(sensorIds: Iterable<String?>?): ArrayList<String> {
        val distinct = ArrayList<String>()
        sensorIds?.forEach { serial ->
            if (serial != null && SensorIdentity.isUsableSensorId(serial) &&
                distinct.none { SensorIdentity.matches(it, serial) }
            ) distinct.add(serial)
        }
        return distinct
    }

    @JvmStatic
    fun callbackMatchesSensorId(callback: SuperGattCallback?, sensorId: String?): Boolean {
        if (callback == null || sensorId == null) return false
        // A blank expected identity can mean "any sensor"; never use an empty callback identity.
        if (SensorIdentity.isUsableSensorId(callback.SerialNumber) &&
            SensorIdentity.matches(sensorId, callback.SerialNumber)
        ) return true
        return callback is ManagedBluetoothSensorDriver && callback.matchesManagedSensorId(sensorId)
    }

    @JvmStatic
    fun filterActiveSensorNames(names: Array<out String?>?): Array<String>? {
        if (names == null) return null
        val valid = ArrayList<String>(names.size)
        for (name in names) {
            if (name != null && SensorIdentity.isUsableSensorId(name)) {
                valid.add(name)
            } else if (name != null && name.any { Character.isISOControl(it) }) {
                finishCorruptActiveSensorName(name)
            } else {
                // Placeholders have no reliable identity. Do not pass them to native lookup.
                clearCurrentCorruptSensorName(name)
                Log.w(TAG, "Ignored invalid active sensor identity $name")
            }
        }
        return valid.toTypedArray()
    }

    private fun finishCorruptActiveSensorName(name: String) {
        val displayName = name.replace("\u001D", "<GS>")
        try {
            val sensorPtr = Natives.str2sensorptr(name)
            if (sensorPtr == 0L) {
                clearCurrentCorruptSensorName(name)
                Log.w(TAG, "Ignored corrupt active sensor name $displayName")
                return
            }
            Natives.finishfromSensorptr(sensorPtr)
            clearCurrentCorruptSensorName(name)
            Log.w(TAG, "Finished corrupt active sensor name $displayName")
        } catch (error: Throwable) {
            Log.e(TAG, "finish corrupt active sensor failed: ${error.message}")
        }
    }

    private fun clearCurrentCorruptSensorName(name: String?) {
        try {
            val current = Natives.lastsensorname()
            if (name == current || !SensorIdentity.isUsableSensorId(current)) {
                SensorBluetooth.setCurrentSensorSelection("")
            }
        } catch (error: Throwable) {
            Log.e(TAG, "clear corrupt current sensor failed: ${error.message}")
        }
    }

    private const val TAG = "SensorBluetooth"
}
