package tk.glucodata

internal object ExternalGlucoseReading {
    @JvmStatic
    fun publish(
        sensorSerial: String?,
        reading: LiveReadingLanes?,
        rate: Float,
        timestampMillis: Long,
        generation: Int,
        sensorStartMillis: Long,
    ) {
        if (reading == null || !reading.hasValue || timestampMillis <= 0L) return
        val serial = sensorSerial?.takeUnless { it.isEmpty() } ?: Natives.lastsensorname()
        val glucose = if (reading.isResolved) {
            reading.resolvedValue
        } else {
            // Resolve the incoming lanes directly while the asynchronous Room write is pending.
            val display = CurrentDisplaySource.resolveIncomingReading(
                reading, rate, timestampMillis, serial, generation, 0, "external-current",
                DisplayTrendSource.TREND_WINDOW_MS, true,
            )
            if (display != null) {
                display.primaryValue
            } else {
                val stock = reading.stockAuto.takeIf { it.isFinite() && it > 0.1f } ?: reading.stockRaw
                if (!stock.isFinite() || stock <= 0f) return
                Log.w("SuperGattCallback", "processExternalCurrentReading: display resolution failed for " +
                    "$serial; publishing the stock value")
                stock
            }
        }

        if (SuperGattCallback.glucosealarms == null) {
            SuperGattCallback.glucosealarms = GlucoseAlarmsAccess.create(Applic.app)
        }
        val mgdl = Math.round(glucose * if (Applic.unit == 1) Applic.mgdLmult else 1f)
        SuperGattCallback.dowithglucose(
            serial, mgdl, glucose, rate, 0, timestampMillis,
            sensorStartMillis, Notify.glucosetimeout, generation, reading,
        )
    }
}
