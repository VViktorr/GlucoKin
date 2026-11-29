package tk.glucodata.drivers.libre2

/** Extracts the ten ADC, temperature and signed thermistor-delta triples from a verified payload. */
internal object Libre2Gen1Samples {
    fun decode(payload: ByteArray): IntArray {
        return IntArray(30).also { samples ->
            for (index in 0 until 10) {
                val offset = index * 4
                val bits = (payload[offset].toInt() and 0xff) or
                    ((payload[offset + 1].toInt() and 0xff) shl 8) or
                    ((payload[offset + 2].toInt() and 0xff) shl 16) or
                    (payload[offset + 3].toInt() shl 24)
                val delta = (bits ushr 26) and 31
                samples[index * 3] = bits and 0x3fff
                samples[index * 3 + 1] = (bits ushr 14) and 0xfff
                samples[index * 3 + 2] = if (bits < 0) -delta else delta
            }
        }
    }

    /** Builds the chronological trend and history windows and their aligned sensor minute. */
    fun prepareFram(fram: ByteArray): ShortArray? {
        if (fram.size != 344) return null
        val trendPointer = unsigned(fram, 26)
        val historyPointer = unsigned(fram, 27)
        if (trendPointer >= 16 || historyPointer >= 32) return null

        val framAge = word(fram, 316)
        val footerAge = word(fram, 0x146)
        val age = if (footerAge in 1..framAge) footerAge else framAge
        val lag = (age - trendPointer) and 15
        if (lag > minOf(age, 5)) return null
        val minute = age - lag
        val thermistor = (unsigned(fram, 0x156) ushr 4) or (unsigned(fram, 0x157) shl 4)
        val records = ShortArray(241)
        unpackRing(fram, 28, 16, if (minute < 16) 0 else trendPointer,
            minOf(minute, 16), thermistor, records, 0)
        unpackRing(fram, 124, 32, if (minute < 482) 0 else historyPointer,
            minOf((minute - 2).coerceAtLeast(0) / 15, 32), thermistor, records, 80)
        records[240] = minute.toShort()
        return records
    }

    private fun unpackRing(
        fram: ByteArray, start: Int, size: Int, pointer: Int, count: Int, thermistor: Int,
        records: ShortArray, destination: Int,
    ) {
        for (index in 0 until count) {
            val offset = start + 6 * ((pointer + index) % size)
            var bits = 0L
            for (byte in 0 until 6) {
                bits = bits or (unsigned(fram, offset + byte).toLong() shl (8 * byte))
            }
            val delta = ((bits ushr 38) and 0x1ff).toInt()
            val slot = destination + 5 * index
            records[slot] = (bits and 0x3fff).toShort()
            records[slot + 1] = ((bits ushr 26) and 0xfff).toShort()
            records[slot + 2] = ((bits ushr 14) and 0xc00).toShort()
            records[slot + 3] = (thermistor + if (bits ushr 47 == 0L) delta else -delta).toShort()
            records[slot + 4] = ((bits ushr 14) and 0x3ff).toShort()
        }
    }

    private fun word(bytes: ByteArray, offset: Int): Int =
        unsigned(bytes, offset) or (unsigned(bytes, offset + 1) shl 8)

    private fun unsigned(bytes: ByteArray, offset: Int): Int = bytes[offset].toInt() and 0xff
}
