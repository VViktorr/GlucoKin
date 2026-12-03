package tk.glucodata.drivers.libre2

import kotlin.math.roundToLong

internal data class Libre2WearDates(val startMs: Long, val officialEndMs: Long, val expectedEndMs: Long) {
    fun withConfirmedStart(confirmedStartMs: Long, sample: Libre2WearSample): Libre2WearDates? {
        if (confirmedStartMs <= 0L || startMs <= 0L) return null
        val shift = confirmedStartMs - startMs
        return Libre2WearDates(
            confirmedStartMs,
            if (officialEndMs > 0L) officialEndMs + shift else 0L,
            sample.predictEnd(confirmedStartMs) ?: if (expectedEndMs > 0L) expectedEndMs + shift else 0L,
        )
    }
}

internal data class Libre2WearSample(val scannedAtMs: Long, val ageMinutes: Int, val lastMinute: Int) {
    fun predictEnd(confirmedStartMs: Long): Long? {
        if (confirmedStartMs <= 0L || ageMinutes < 24 * 60 || lastMinute <= 0) return null
        val elapsedMs = scannedAtMs - confirmedStartMs
        val msPerMinute = elapsedMs.toDouble() / ageMinutes
        if (msPerMinute !in 54_000.0..66_000.0) return null
        return confirmedStartMs + (lastMinute * msPerMinute).roundToLong()
    }

    companion object {
        fun fromFram(fram: ByteArray, scannedAtMs: Long): Libre2WearSample? {
            if (fram.size != Libre2Gen1Crypto.FRAM_SIZE || scannedAtMs <= 0L) return null
            for ((start, end) in listOf(0 to 24, 24 to 320, 320 to 344)) {
                if (Libre2Gen2Crypto.crc16(fram, start + 2, end - start - 2) != word(fram, start)) {
                    return null
                }
            }
            val age = word(fram, 0x13c)
            val lastMinute = word(fram, 0x146)
            if (age == 0 || lastMinute == 0 || (fram[4].toInt() and 0xff) !in 2..4) return null

            val trendPointer = fram[26].toInt() and 0xff
            val historyPointer = fram[27].toInt() and 0xff
            val readingAge = minOf(age, lastMinute)
            val lag = (readingAge - trendPointer) and 15
            if (trendPointer >= 16 || historyPointer >= 32 || lag > minOf(readingAge, 5)) return null
            return Libre2WearSample(scannedAtMs, age, lastMinute)
        }

        private fun word(bytes: ByteArray, offset: Int): Int =
            (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)
    }
}
