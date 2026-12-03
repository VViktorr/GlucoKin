package tk.glucodata

import tk.glucodata.drivers.ManagedSensorIdentityRegistry

/** Keeps the live callbacks in sync with native sensors and persisted managed sensors. */
internal object SensorInventoryReconciliation {
    @JvmStatic
    fun update(bluetooth: SensorBluetooth): Boolean {
        if (!Natives.getusebluetooth()) {
            if (Log.doLog) Log.d(TAG, "updateDevicers !getusebluetooth()")
            bluetooth.destruct()
            SensorBluetooth.blueone = null
            return false
        }

        val callbacks = SensorBluetooth.gattcallbacks
        // Clone retirement uses this same monitor. Snapshot and update under one lock.
        synchronized(callbacks) {
            val candidates = activeSensorIds()
            val unmatched = arrayOfNulls<String>(candidates.size)
            for (index in candidates.indices) unmatched[index] = candidates[index]
            val removedIndices = mutableListOf<Int>()
            var matched = 0
            for (index in callbacks.indices) {
                val callback = callbacks[index]
                val consumed = consumeMatches(unmatched, callback)
                if (consumed == 0) {
                    removedIndices.add(index)
                } else {
                    callback.stopHealth = false
                    matched += consumed
                }
            }
            if (matched == unmatched.size && removedIndices.isEmpty()) return false

            bluetooth.stopScanBeforeReset()
            for (index in removedIndices.asReversed()) {
                val callback = callbacks[index]
                val serial = callback.SerialNumber
                if (Log.doLog) Log.i(TAG, "remove $serial${removalReason(callback)}")
                callback.free(SuperGattCallback.LifecycleReason.INVENTORY_REMOVAL)
                callbacks.removeAt(index)
                SensorGattCallbacks.rehomeAfterRemoval(serial, candidates)
            }
            for (serial in unmatched) {
                if (serial != null) add(bluetooth, serial)
            }
        }
        return bluetooth.reconnectAfterInventoryUpdate()
    }

    private fun activeSensorIds(): List<String> {
        val candidates = mutableListOf<String>()
        val nativeSensors = SensorBluetooth.filterActiveSensorNames(Natives.activeSensors())
        nativeSensors?.filterTo(candidates, SensorBluetooth::isValidShortSensorName)
        ManagedSensorIdentityRegistry.persistedSensorIds(Applic.app)
            .filterTo(candidates, SensorBluetooth::isValidShortSensorName)
        return SensorBluetooth.distinctRuntimeSensorIds(candidates)
    }

    private fun consumeMatches(unmatched: Array<String?>, callback: SuperGattCallback): Int {
        var consumed = 0
        for (index in unmatched.indices) {
            val serial = unmatched[index] ?: continue
            if (SensorBluetooth.callbackMatchesSensorId(callback, serial)) {
                unmatched[index] = null
                consumed++
            }
        }
        return consumed
    }

    private fun add(bluetooth: SensorBluetooth, serial: String) {
        if (!SensorBluetooth.isValidShortSensorName(serial)) {
            if (Log.doLog) Log.w(TAG, "add skip invalid name $serial")
            return
        }
        if (Log.doLog) Log.i(TAG, "add $serial")
        val persisted = SensorGattCallbacks.hasPersistedManagedRecord(serial)
        val managedOnly = SensorGattCallbacks.shouldSuppressGenericManagedShell(serial)
        val dataPtr: Long
        val callback: SuperGattCallback
        if (persisted || managedOnly) {
            dataPtr = SensorGattCallbacks.resolvePersistedManagedDataptr(serial)
            callback = ManagedSensorIdentityRegistry.createManagedCallback(Applic.app, serial, dataPtr) ?: return
        } else {
            dataPtr = Natives.getdataptr(serial)
            if (dataPtr == 0L) return
            callback = bluetooth.getGattCallback(serial, dataPtr)
        }
        SensorBluetooth.gattcallbacks.add(callback)
        if (dataPtr != 0L) bluetooth.adoptCurrentSensorIfBlank(serial)
        bluetooth.resetScanBackoff()
    }

    private fun removalReason(callback: SuperGattCallback): String {
        val serial = callback.SerialNumber ?: return ""
        if (callback.dataptr == 0L) return ""
        return try {
            Natives.activeSensorReason(serial)?.let { ": native $it" }.orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    private const val TAG = "SensorBluetooth"
}
