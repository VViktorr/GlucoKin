package tk.glucodata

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
    fun removeDevices() {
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
