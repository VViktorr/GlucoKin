package tk.glucodata

import tk.glucodata.drivers.nightscout.NightscoutFollowerRegistry

internal object SensorBluetoothLifecycle {
    @JvmStatic
    fun start(useBluetooth: Boolean) {
        val sensors = SensorBluetooth.filterActiveSensorNames(Natives.activeSensors())
        val hasSensors = !sensors.isNullOrEmpty()
        if (hasSensors) SuperGattCallback.glucosealarms.setLossAlarm()
        if (Log.doLog) Log.v(TAG, "SensorBluetooth.start($useBluetooth)")
        if (!useBluetooth) return

        val current = SensorBluetooth.blueone
        if (current == null) {
            val bluetooth = SensorBluetooth()
            SensorBluetooth.blueone = bluetooth
            if (hasSensors) bluetooth.startDevices(sensors)
            else bluetooth.addPersistedManagedCallbacks()
        } else if (hasSensors) {
            current.connectDevices(0)
        } else {
            current.addPersistedManagedCallbacks()
        }
        SensorBluetooth.blueone?.bluetoothStarted = true
    }

    @JvmStatic
    fun syncNativeDevicesNoBluetooth(): Boolean {
        return try {
            val bluetooth = SensorBluetooth.blueone ?: SensorBluetooth().also { SensorBluetooth.blueone = it }
            bluetooth.bluetoothStarted = false
            bluetooth.stopScanBeforeReset()
            removeDevices()
            val active = Natives.activeSensors()
            if (!active.isNullOrEmpty()) SensorGattCallbacks.restore(bluetooth, active)
            // The follower needs a callback even when no native sensor is active.
            NightscoutFollowerRegistry.ensureFollowerRunning(Applic.app)
            true
        } catch (failure: Throwable) {
            Log.stack(TAG, "syncNativeDevicesNoBluetooth", failure)
            false
        }
    }

    @JvmStatic
    fun resetDevices(bluetooth: SensorBluetooth): Boolean {
        if (!Natives.getusebluetooth()) {
            if (Log.doLog) Log.d(TAG, "resetDevices !getusebluetooth()")
            return false
        }
        bluetooth.stopScanBeforeReset()
        removeDevices()
        SensorGattCallbacks.restore(bluetooth, Natives.activeSensors())
        bluetooth.updateDevicers()
        return bluetooth.initializeBluetooth()
    }

    private fun removeDevices() {
        if (Log.doLog) Log.i(TAG, "removeDevices()")
        val callbacks = SensorBluetooth.gattcallbacks
        var index = 0
        while (index < callbacks.size) {
            callbacks[index].free()
            index++
        }
        callbacks.clear()
        Natives.setmaxsensors(0)
    }

    @JvmStatic
    fun teardown(bluetooth: SensorBluetooth) {
        bluetooth.removeReceivers()
        if (SensorBluetooth.currentBluetoothManager() != null) {
            bluetooth.stopScan(false)
            removeDevices()
        }
    }

    @JvmStatic
    fun shutdown() {
        val bluetooth = SensorBluetooth.blueone
        if (Log.doLog) Log.i(TAG, if (bluetooth == null) "destructor blueone==null" else "destructor blueone!=null")
        if (bluetooth != null) {
            bluetooth.destruct()
            SensorBluetooth.blueone = null
        }
    }

    private const val TAG = "SensorBluetooth"
}
