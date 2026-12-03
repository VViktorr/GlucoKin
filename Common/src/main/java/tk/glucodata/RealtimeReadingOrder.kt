package tk.glucodata

/** Rejects stale realtime readings before they can update the live display and alarms. */
internal object RealtimeReadingOrder {
    private val lock = Any()
    private var lastSensorId: String? = null
    private var lastTimestampMillis = 0L

    @JvmStatic
    fun accept(sensorId: String?, readingTimeMillis: Long): Boolean = synchronized(lock) {
        val previous = lastSensorId
        val memoryTime = if (previous != null && SensorIdentity.matches(sensorId, previous)) lastTimestampMillis else 0L
        val nativeTime = try {
            val nativeMain = Natives.lastsensorname()
            if (nativeMain != null && SensorIdentity.matches(sensorId, nativeMain)) Natives.lastglucosetime() else 0L
        } catch (error: Throwable) {
            Log.stack(TAG, "acceptRealtimeReading", error)
            0L
        }

        if (!RealtimeReadingPolicy.shouldDispatch(readingTimeMillis, memoryTime, nativeTime)) {
            if (Log.doLog) {
                Log.w(TAG, "Ignoring stale realtime callback sensor=$sensorId time=$readingTimeMillis" +
                    " inMemoryHighWater=$memoryTime nativeHighWater=$nativeTime")
            }
            return@synchronized false
        }
        lastSensorId = sensorId
        lastTimestampMillis = maxOf(readingTimeMillis, memoryTime)
        true
    }

    private const val TAG = "SuperGattCallback"
}
