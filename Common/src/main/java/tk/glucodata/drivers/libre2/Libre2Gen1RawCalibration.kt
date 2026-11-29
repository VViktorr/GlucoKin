package tk.glucodata.drivers.libre2

/** Calibrates the raw trend or history window for the Gen1 BLE processing pipeline. */
internal object Libre2Gen1RawCalibration {
    fun apply(words: ShortArray) {
        val count = words[544].toInt()
        val radius = if (count == 16) 3 else 1
        val upper = words[545].toInt()
        val lower = words[546].toInt()
        val coefficient = unsigned(words, 547) / 1000.0
        val divisor = readFloat(words, 548)
        val offset = readFloat(words, 550)
        val flags = IntArray(count) { unsigned(words, it * 5 + 4) }
        val signal = FloatArray(count)
        val measured = FloatArray(count)
        val usableTemperature = FloatArray(count)

        for (i in 0 until count) {
            val slot = i * 5
            var status = flags[i]
            var sample = words[slot].toFloat()
            if (count == 16) {
                status = 0
                var sum = 0f
                var valid = 0
                for (j in i - 2..i + 2) {
                    val flag = if (j in 0 until count) flags[j] else 0x8000
                    status = status or flag
                    if (flag == 0) {
                        sum += words[j * 5].toFloat()
                        valid++
                    }
                }
                sample = if (valid > 0) sum / valid else 0f
                if (sample != 0f) status = 0
                if (status != 0) sample = 0f
            }
            if (status == 0) {
                if (upper == lower || !(sample > lower)) {
                    status = 0x8000
                } else {
                    signal[i] = ((sample - lower) * 65f * 1000f) / (upper - lower)
                }
            }
            if (status == 0) {
                val numerator = words[slot + 1].toInt()
                val denominator = words[slot + 3].toInt()
                if (numerator <= 0) {
                    status = 0x1000
                } else if (denominator == 0) {
                    status = 0x0800
                } else {
                    val ratio = (72500f * numerator) / denominator
                    val resistance = ratio.toDouble() - 1000.0
                    if (!(resistance > 0.0)) {
                        status = 0x0800
                    } else {
                        val x = Math.log(resistance)
                        val linear = 0.0001964561 * x + 0.0009180023
                        val quadratic = 7.061775e-7 * x * x + linear
                        val cubic = 5.283566e-8 * x * x * x + quadratic
                        val temperature = (1.0 / cubic - 273.15).toFloat()
                        measured[i] = temperature
                        if (temperature < 0f || temperature > 50f) status = 0x0800
                    }
                }
            }
            if (status == 0) usableTemperature[i] = measured[i]
            words[slot + 4] = status.toShort()
        }
        val temperatureFlags = IntArray(count) { unsigned(words, it * 5 + 4) }
        for (i in 0 until count) {
            var sum = 0f
            var valid = 0
            for (j in maxOf(0, i - radius)..minOf(count - 1, i + radius)) {
                if (temperatureFlags[j] == 0) {
                    sum += usableTemperature[j]
                    valid++
                }
            }
            val mean = if (valid > 0) sum / valid else 0f
            val smoothed = if (mean > 0f) mean else 32.5f
            val slot = i * 5
            var status = unsigned(words, slot + 4) and 0x87ff
            val compensated = if (status == 0) {
                (signal[i].toDouble() * Math.pow(coefficient, 32.5 - smoothed)).toFloat()
            } else {
                0f
            }
            if (divisor == 0f) status = status or 0x8000
            words[slot + 4] = status.toShort()
            val output = 160 + slot * 2
            writeFloat(words, output, compensated)
            writeFloat(words, output + 2, measured[i])
            writeFloat(words, output + 4, 0f)
            writeFloat(words, output + 6, smoothed)
            writeFloat(words, output + 8, usableTemperature[i])
            writeFloat(words, 480 + i * 2, if (status == 0) compensated / divisor + offset else 0f)
        }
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
