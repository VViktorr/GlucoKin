package tk.glucodata

import kotlin.math.abs

internal object LiveReadingHistory {
    private const val MATCH_WINDOW_SECONDS = 60L
    private const val MINUTE_MILLIS = 60_000L

    private data class Match(val timestampMillis: Long, val rawMgdl: Float)

    @JvmStatic
    fun findRawMgdlNear(serial: String?, timeSeconds: Long): Float =
        matchNear(serial, timeSeconds)?.rawMgdl ?: Float.NaN

    @JvmStatic
    fun storeInRoom(serial: String?, timestampMillis: Long, autoMgdl: Float, rawMgdl: Float, rate: Float) {
        if (serial.isNullOrEmpty() || timestampMillis <= 0L) return
        val hasAuto = autoMgdl.isFinite() && autoMgdl > 0f
        val hasRaw = rawMgdl.isFinite() && rawMgdl > 0f
        if (!hasAuto && !hasRaw) return

        val timeSeconds = timestampMillis / 1_000L
        val match = matchNear(serial, timeSeconds)
        val matchedTimestamp = match?.timestampMillis ?: 0L
        var storedTime = if (matchedTimestamp > 0L) matchedTimestamp else timeSeconds * 1_000L
        if (matchedTimestamp <= 0L) {
            val latestRoomTime = HistorySyncAccess.getLatestTimestampForSensor(serial)
            if (latestRoomTime > 0L && latestRoomTime / MINUTE_MILLIS == storedTime / MINUTE_MILLIS) {
                storedTime = latestRoomTime
            }
        }
        val storedAuto = if (hasAuto) autoMgdl else 0f
        val matchedRaw = match?.rawMgdl ?: Float.NaN
        val storedRaw = if (hasRaw) rawMgdl else matchedRaw.takeIf { it.isFinite() && it > 0f } ?: 0f
        HistorySyncAccess.storeCurrentReadingAsync(storedTime, storedAuto, storedRaw, rate, serial)
    }

    @JvmStatic
    fun syncLegacyRoomHistory(serial: String?, timestampMillis: Long) {
        if (!serial.isNullOrEmpty() && timestampMillis > 0L) {
            HistorySyncAccess.syncRecentSensorFromNative(serial, timestampMillis)
        }
    }

    private fun matchNear(serial: String?, timeSeconds: Long): Match? {
        val history = loadRecentHistory(serial, timeSeconds - (MATCH_WINDOW_SECONDS + 30L)) ?: return null
        var best: Match? = null
        var bestDelta = Long.MAX_VALUE
        for (index in 0 until (history.size - 2) step 3) {
            val recordedTime = history[index]
            val delta = abs(recordedTime - timeSeconds)
            if (delta <= MATCH_WINDOW_SECONDS && delta < bestDelta) {
                val rawTenths = history[index + 2]
                val rawMgdl = if (rawTenths > 0L) rawTenths.toFloat() / 10f else Float.NaN
                best = Match(recordedTime * 1_000L, rawMgdl)
                bestDelta = delta
            }
        }
        return best
    }

    private fun loadRecentHistory(serial: String?, startTimeSeconds: Long): LongArray? {
        if (!serial.isNullOrEmpty() && !SensorIdentity.shouldUseNativeHistorySync(serial)) return null

        var history = if (serial.isNullOrEmpty()) null else readSensorHistory(serial, startTimeSeconds)
        if ((history == null || history.isEmpty()) && serial != null && serial.startsWith("X-") && serial.length > 2) {
            history = readSensorHistory(serial.substring(2), startTimeSeconds)
        }
        if (history != null && history.isNotEmpty()) return history

        val current = SensorIdentity.resolveMainSensor()
        if (!current.isNullOrEmpty() && !SensorIdentity.shouldUseNativeHistorySync(current)) return null
        return try {
            Natives.getGlucoseHistory(startTimeSeconds)
        } catch (_: Throwable) {
            null
        }
    }

    private fun readSensorHistory(serial: String, startTimeSeconds: Long): LongArray? =
        try {
            Natives.getGlucoseHistoryForSensor(serial, startTimeSeconds)
        } catch (_: Throwable) {
            null
        }
}
