package tk.glucodata

internal object BluetoothSensorSelection {
    @JvmStatic
    fun resolvePreferred(): String? {
        val candidates = mutableListOf<String>()
        fun add(serial: String?) {
            if (serial != null && SensorBluetooth.isValidShortSensorName(serial) &&
                candidates.none { SensorIdentity.matches(it, serial) }
            ) candidates.add(serial)
        }

        try {
            Natives.activeSensors()?.forEach(::add)
        } catch (error: Throwable) {
            Log.e(TAG, "resolvePreferredCurrentSensor activeSensors failed: ${error.message}")
        }
        SensorBluetooth.mygatts().forEach { add(it.SerialNumber) }
        return SensorIdentity.resolveAvailableMainSensor(
            Natives.lastsensorname(), candidates.firstOrNull(), candidates.toTypedArray<String?>(),
        )
    }

    @JvmStatic
    fun ensureSelected() {
        val current = Natives.lastsensorname()
        if (!current.isNullOrEmpty() && SensorIdentity.hasNativeSensorBacking(current)) return
        val resolved = resolvePreferred()
        if (!resolved.isNullOrEmpty()) {
            select(resolved)
            if (Log.doLog) Log.i(TAG, "ensureCurrentSensorSelection -> $resolved")
        }
    }

    @JvmStatic
    fun adoptIfBlank(serial: String?) {
        if (serial.isNullOrEmpty()) return
        if (Natives.lastsensorname().isNullOrEmpty() && ManagedCurrentSensor.get() == null) {
            select(serial)
            if (Log.doLog) Log.i(TAG, "adoptCurrentSensorIfBlank -> $serial")
        }
    }

    @JvmStatic
    fun select(serial: String?) {
        val previous = SensorIdentity.resolveMainSensor()
        CurrentSensorSelection.select(serial)
        refresh(previous, serial)
    }

    @JvmStatic
    fun refresh(previous: String?, serial: String?) {
        if (previous == null || serial == null || !SensorIdentity.matches(previous, serial)) {
            if (!Applic.isWearable && !serial.isNullOrBlank()) {
                MultiSensorSelection.moveToFront(serial, WearSensorSelectionSync.candidates(serial))
            }
            Notify.clearSignalLoss()
            Notify.stoplossalarm()
            SuperGattCallback.resetLossNotificationLatches()
            SuperGattCallback.repostLossForSelectedSensor(serial)
        }
        if (serial.isNullOrEmpty()) {
            try {
                Notify.stoplossalarm()
                GlucoseUpdateBroadcaster.sendNow()
                UiRefreshBus.requestImmediateDataRefresh()
            } catch (error: Throwable) {
                Log.stack(TAG, "onMainSensorCleared", error)
            }
        }
    }

    private const val TAG = "SensorBluetooth"
}
