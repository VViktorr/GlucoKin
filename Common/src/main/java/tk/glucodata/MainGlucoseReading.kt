package tk.glucodata

internal object MainGlucoseReading {
    @JvmStatic
    fun accept(serial: String?, timestampMillis: Long): Boolean {
        var main = resolveMain(serial)
        var resolvedAsMain = !main.isNullOrEmpty() && serial != null && SensorIdentity.matches(serial, main)
        var allowed = main.isNullOrEmpty() || serial == null || resolvedAsMain
        if (!allowed && SensorIdentity.isGhostMainSensor(main)) {
            SensorBluetooth.reconcileGhostMainSensor()
            main = resolveMain(serial)
            resolvedAsMain = !main.isNullOrEmpty() && SensorIdentity.matches(serial, main)
            allowed = main.isNullOrEmpty() || resolvedAsMain
        }
        if (!allowed) {
            if (Log.doLog) {
                Log.i(TAG, "Multi-sensor: Skipping notifications/broadcasts for non-main sensor " +
                    "$serial (liveMain=$main, selectedMain=${Natives.lastsensorname()})")
            }
            refresh()
            return false
        }
        if (!RealtimeReadingOrder.accept(serial, timestampMillis)) {
            refresh()
            return false
        }

        GattSignalState.clearCallbackLossState(serial)
        Notify.clearSignalLoss()
        try {
            if (CurrentSensorSelection.followMainReading(serial, resolvedAsMain) && Log.doLog) {
                Log.i(TAG, "No sensor selected; main reading adopted $serial")
            }
        } catch (error: Throwable) {
            Log.stack(TAG, "followMainReading", error)
        }
        return true
    }

    private fun resolveMain(serial: String?): String? = try {
        SensorIdentity.resolveLiveMainSensor(serial)
    } catch (_: Throwable) {
        null
    }

    private fun refresh() {
        Applic.updatescreen()
        UiRefreshBus.requestDataRefresh()
    }

    private const val TAG = "SuperGattCallback"
}
