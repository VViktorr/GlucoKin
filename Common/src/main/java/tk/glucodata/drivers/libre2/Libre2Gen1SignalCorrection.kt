package tk.glucodata.drivers.libre2

/** Refreshes the reference anchors and applies sensor-age corrections to Gen1 readings. */
internal object Libre2Gen1SignalCorrection {
    private const val MISSING_REFERENCE = 4294967296f
    private val weights = intArrayOf(11, 6, 1)
    private val slowDecay = Double.fromBits(0x3ff005b060000000L)
    private val fastDecay = Double.fromBits(0x3ff00a80a0000000L)

    fun apply(words: ShortArray) {
        val age = unsigned(words, 102)
        val first = unsigned(words, 103)
        val last = unsigned(words, 104)
        val preparedFirst = unsigned(words, 105)
        val sourceOffset = unsigned(words, 106)
        val early = (unsigned(words, 107) and 4) != 0
        val late = (unsigned(words, 107) and 8) != 0
        val referenceValues = FloatArray(3) { readFloat(words, 96 + 2 * it) }
        for (index in maxOf(preparedFirst, 3) until 6) {
            val source = sourceOffset + index - preparedFirst
            if (source < 32) {
                referenceValues[index - 3] =
                    if (words[3 * source + 2].toInt() == 0) readFloat(words, 3 * source) else MISSING_REFERENCE
            }
        }
        var sum = 0f
        var denominator = 0
        for (i in weights.indices) {
            if (referenceValues[i] != MISSING_REFERENCE) {
                sum += weights[i] * referenceValues[i]
                denominator += weights[i]
            }
        }
        val reference = if (denominator != 0) (sum / denominator).coerceIn(97f, 125f) else 0f
        val historical = FloatArray(32)
        for (i in 0 until minOf(32, last - first + 1)) {
            val index = first + i
            val minute = (15 * index) and 0xffff
            val signal = if (words[3 * i + 2].toInt() == 0) {
                signalCorrection(index, reference, readFloat(words, 3 * i), early)
            } else {
                0f
            }
            historical[i] = lateCorrection(minute, late) + (ageCorrection(minute, early) + signal)
        }
        val latest = maxOf(0, last - first)
        val signal = if (latest < 32 && words[3 * latest + 2].toInt() == 0) {
            signalCorrection(last, reference, readFloat(words, 3 * latest), early)
        } else {
            0f
        }
        val current = lateCorrection(age, late) + (ageCorrection(age, early) + signal)
        for (i in referenceValues.indices) writeFloat(words, 2 * i, referenceValues[i])
        for (i in historical.indices) writeFloat(words, 6 + 2 * i, historical[i])
        writeFloat(words, 70, current)
    }

    private fun signalCorrection(index: Int, reference: Float, history: Float, enabled: Boolean): Float {
        if (!enabled || !(reference > 0f) || !(reference > history)) return 0f
        val factor = if (index in 4..96) (index / -96f + 1f) * 0.3f else 0f
        val correction = (reference - history) * factor
        return if (correction < 36f) correction else 36f
    }

    private fun ageCorrection(age: Int, enabled: Boolean): Float {
        if (!enabled || age !in 60..5760) return 0f
        val exponent = -age.toDouble()
        return minOf((80.0 * (Math.pow(slowDecay, exponent) - Math.pow(fastDecay, exponent))).toFloat(), 8f)
    }

    private fun lateCorrection(age: Int, enabled: Boolean): Float {
        if (!enabled || age < 11520) return 0f
        return ((minOf(age, 24480) - 11520) * 15f) / 12960f
    }

    private fun unsigned(words: ShortArray, index: Int): Int = words[index].toInt() and 0xffff
    private fun readFloat(words: ShortArray, index: Int): Float =
        Float.fromBits(unsigned(words, index) or (unsigned(words, index + 1) shl 16))

    private fun writeFloat(words: ShortArray, index: Int, value: Float) {
        val bits = value.toRawBits()
        words[index] = bits.toShort()
        words[index + 1] = (bits ushr 16).toShort()
    }
}
