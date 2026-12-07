package tk.glucodata

/** Publishes an accepted live reading to the UI, alert engines and paired devices. */
internal object LiveGlucosePublication {
    @JvmStatic
    fun publish(
        serial: String?,
        reading: LiveReadingLanes,
        glucose: Float,
        rate: Float,
        alarm: Int,
        timestampMillis: Long,
        sensorStartMillis: Long,
        freshnessMillis: Long,
        generation: Int,
    ) {
        if (glucose == 0f) return
        if (SuperGattCallback.glucosealarms == null) {
            Log.e(TAG, "glucosealarms==null")
            return
        }
        if (!MainGlucoseReading.accept(serial, timestampMillis)) return

        val notification = LiveGlucoseNotification.publish(
            serial, reading, glucose, rate, alarm, timestampMillis, freshnessMillis, generation,
        )
        val timeSeconds = timestampMillis / 1_000L
        CustomAlertAccess.checkAndTrigger(Applic.app, reading, rate, timestampMillis, serial, generation)
        PredictionAnalysisAccess.onRealtimeReading(serial, timestampMillis)
        if (Log.doLog) Log.v(TAG, "$serial $timeSeconds glucose=$glucose $rate")

        Applic.updatescreen()
        UiRefreshBus.requestImmediateDataRefresh()
        LiveGlucoseSpeech.announce(notification.reading, notification.alarmSpeechStarted)
        if (Applic.isWearable) GlucoseValueRefreshAccess.get()?.updateAll()

        LiveReadingOutputs.emit(
            serial, glucose, rate, notification.exchangeAlarm, timestampMillis,
            sensorStartMillis, timeSeconds, generation, notification.reading.value, true,
        )
    }

    private const val TAG = "SuperGattCallback"
}
