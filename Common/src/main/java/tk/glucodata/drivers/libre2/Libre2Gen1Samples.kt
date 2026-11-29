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
}
