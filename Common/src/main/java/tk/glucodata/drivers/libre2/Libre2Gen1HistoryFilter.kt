package tk.glucodata.drivers.libre2

/** Fits the three historical neighborhoods used by the Gen1 BLE pipeline. */
internal object Libre2Gen1HistoryFilter {
    private data class Fit(val slope: Float, val intercept: Float, val weight: Float, val valid: Boolean)

    fun apply(words: ShortArray) {
        val values = FloatArray(40)
        val status = IntArray(40) { 0x8000 }
        for (i in 0 until 32) {
            val slot = i * 3
            val bits = (words[slot].toInt() and 0xffff) or (words[slot + 1].toInt() shl 16)
            val glucose = Float.fromBits(bits)
            values[i + 2] = glucose
            status[i + 2] = (words[slot + 2].toInt() and 0xffff) or if (glucose > 0f) 0 else 0x8000
        }
        for (i in 0 until 32) {
            val a = fit(values, status, i + 2, 0)
            val b = fit(values, status, i + 2, 1)
            val c = fit(values, status, i + 2, 2)
            val bridgeWeight = if (a.valid && c.valid && (a.weight > 0f || c.weight > 0f)) 4f else 0f
            val bridge = (a.intercept + c.intercept) * 0.5f
            val denominator = a.weight + b.weight + c.weight + bridgeWeight
            val numerator = a.intercept * a.weight + b.intercept * b.weight +
                c.intercept * c.weight + bridge * bridgeWeight
            val slopes = floatArrayOf(a.slope, b.slope, c.slope, (a.slope + c.slope) * 0.5f)
            val weights = floatArrayOf(a.weight, b.weight, c.weight, bridgeWeight)
            var any = false
            var low = 0f
            var high = 0f
            for (j in slopes.indices) {
                if (weights[j] <= 0f) continue
                val slope = slopes[j]
                if (!any || slope < low) low = slope
                if (!any || slope > high) high = slope
                any = true
            }
            val glucose = if (denominator > 0f) numerator / denominator else 0f
            val valid = glucose > 0f && !(any && high - low > 5f)
            val bits = if (valid) glucose.toRawBits() else 0
            val slot = i * 3
            words[slot] = bits.toShort()
            words[slot + 1] = (bits ushr 16).toShort()
            words[slot + 2] = if (valid) 0 else (words[slot + 2].toInt() or 0x8000).toShort()
        }
    }

    private fun fit(values: FloatArray, status: IntArray, index: Int, mode: Int): Fit {
        val first = maxOf(0, index + mode - 2)
        val last = index + mode
        var coordinate = 15 * (mode - 2)
        var count = 0
        var sx = 0f
        var sxx = 0f
        var sy = 0f
        var sxy = 0f
        for (i in first..last) {
            if (status[i] == 0) {
                val x = coordinate.toFloat()
                sx += x
                sxx = (coordinate * coordinate).toFloat() + sxx
                sy = values[i] + sy
                sxy = x * values[i] + sxy
                count++
            }
            coordinate += 15
        }
        val determinant = count.toFloat() * sxx - sx * sx
        val inverse = if (determinant != 0f) 1f / determinant else determinant
        val slope = (count.toFloat() * sxy - sx * sy) * inverse
        val intercept = (sy * sxx - sxy * sx) * inverse
        val weight = when {
            count < 2 || slope > 5.5f || slope < -5f -> 0f
            mode == 1 -> if (count == 2) 3f else 4f
            else -> if (count == 2) 0.5f else 1f
        }
        return Fit(slope, intercept, weight, count >= 2)
    }
}
