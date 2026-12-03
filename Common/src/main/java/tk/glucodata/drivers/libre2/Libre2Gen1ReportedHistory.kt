package tk.glucodata.drivers.libre2

/** Projects the historical glucose values from the filtered Gen1 samples. */
internal object Libre2Gen1ReportedHistory {
    private val lag1 = intArrayOf(-15, -15, 15)
    private val lag2 = intArrayOf(15, -30, 30)
    private val coefficient1 = floatArrayOf(.53f, 15.89f, 14.77f)
    private val coefficient2 = floatArrayOf(14.33f, -1.21f, -3.24f)
    private val weights = floatArrayOf(94f, 94f, 92f)

    fun apply(words: ShortArray) {
        val glucose = FloatArray(40)
        val flags = IntArray(40) { 0x8000 }
        for (i in 0 until 32) {
            glucose[i + 2] = readFloat(words, i * 3)
            flags[i + 2] = words[i * 3 + 2].toInt() and 0xffff
        }
        for (i in 0 until 31) {
            val current = i + 2
            var sum = 0f
            var totalWeight = 0f
            for (mode in weights.indices) {
                val a = current - lag1[mode] / 15
                val b = current - lag2[mode] / 15
                if ((flags[current] or flags[a] or flags[b]) == 0) {
                    val projected = Libre2Gen1CurrentProjection.project(glucose[current], glucose[a], glucose[b],
                        lag1[mode], lag2[mode], coefficient1[mode], coefficient2[mode])
                    sum += projected * weights[mode]
                    totalWeight += weights[mode]
                }
            }
            if (flags[current] == 0) {
                sum += glucose[current] * 75f
                totalWeight += 75f
            }
            var value = 0f
            var quality = flags[current] or 0x8000
            if (totalWeight > 0f) {
                value = Libre2Gen1ReadingResult.curve(sum / totalWeight + readFloat(words, 96 + 2 * i))
                if (value < 0f) value = 0f
                quality = 0
            }
            val bits = value.toRawBits()
            words[i * 3] = bits.toShort()
            words[i * 3 + 1] = (bits ushr 16).toShort()
            words[i * 3 + 2] = quality.toShort()
        }
    }

    private fun readFloat(words: ShortArray, index: Int): Float =
        Float.fromBits((words[index].toInt() and 0xffff) or (words[index + 1].toInt() shl 16))
}
