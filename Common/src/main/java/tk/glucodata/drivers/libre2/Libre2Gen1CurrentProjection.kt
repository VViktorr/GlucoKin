package tk.glucodata.drivers.libre2

import kotlin.math.abs

/** Projects current glucose and rate from the calibrated Gen1 BLE windows. */
internal object Libre2Gen1CurrentProjection {
    private val far = floatArrayOf(-3.24f,-3.37f,-4.01f,-5.83f,-6.44f,-6.08f,-7.38f,-7.47f,-7.64f,-6.9f,-6.52f,-5.67f,-3.82f,-4.63f,-5.73f)
    private val near = floatArrayOf(16.77f,17.46f,18.67f,20.93f,22.33f,22.74f,24.39f,25.08f,25.57f,25.34f,25.99f,25.34f,24.11f,25.51f,27.06f)
    private val historyRateFar = floatArrayOf(-.324f,-.337f,-.401f,-.583f,-.644f,-.608f,-.738f,-.747f,-.764f,-.69f,-.652f,-.567f,-.382f,-.463f,-.573f)
    private val historyRateNear = floatArrayOf(1.477f,1.546f,1.667f,1.893f,2.033f,2.074f,2.239f,2.308f,2.357f,2.334f,2.399f,2.334f,2.211f,2.351f,2.506f)
    private val historyGlucoseWeights = intArrayOf(92,91,91,90,89,88,88,87,86,85,85,84,83,82,82)
    private val historyRateWeights = intArrayOf(92,91,91,90,89,88,88,87,86,86,85,83,83,82,82)
    private val previousWeights = intArrayOf(120,105,91,78,66,55,45,36,28,21,15,10,6,3,1,0)
    private val lag1 = intArrayOf(15,7,12)
    private val lag2 = intArrayOf(6,2,4)
    private val rate1 = floatArrayOf(.217f,1.054f,.634f)
    private val rate2 = floatArrayOf(1.02f,.169f,.585f)
    private val projection1 = floatArrayOf(14f,12f,13f)
    private val projection2 = floatArrayOf(6f,4f,7f)
    private val rateWeights = floatArrayOf(91f,90f,91f)

    fun apply(words: ShortArray) {
        val trend = FloatArray(48)
        val history = FloatArray(48)
        val tq = IntArray(48) { 0x8000 }
        val hq = IntArray(48) { 0x8000 }
        for (i in 0 until 16) {
            trend[i + 15] = readFloat(words, 3 * i)
            tq[i + 15] = unsigned(words, 3 * i + 2)
        }
        for (i in 0 until 32) {
            history[i + 2] = readFloat(words, 48 + 3 * i)
            hq[i + 2] = unsigned(words, 50 + 3 * i)
        }
        val phase = unsigned(words, 144) % 15
        val ti = unsigned(words, 145) + 15
        val hi = unsigned(words, 146) + 2
        val gap = unsigned(words, 147)
        val previousQuality = unsigned(words, 148)
        val requireHistory = words[149].toInt() != 0
        val previousGlucose = readFloat(words, 150)
        val previousRate = readFloat(words, 152)
        val correction = readFloat(words, 154)

        val historyStatus = hq[hi] or hq[hi - 1] or hq[hi - 2]
        val historyRate = (history[hi] - history[hi - 1]) * (historyRateNear[phase] / 15f) +
            (history[hi] - history[hi - 2]) * (historyRateFar[phase] / 30f)
        val validHistoryRate = historyStatus == 0 && !(historyRate < -5f || historyRate > 5.5f)
        var total = 0f
        var totalWeight = 0f
        var rateTotal = 0f
        var rateWeight = 0f
        if (historyStatus == 0) {
            val weight = historyGlucoseWeights[phase].toFloat()
            total = project(history[hi], history[hi - 2], history[hi - 1], 30, 15, far[phase], near[phase]) * weight
            totalWeight = weight
        }
        if (historyStatus == 0 && historyRate >= -5f && historyRate <= 5.5f) {
            rateWeight = historyRateWeights[phase].toFloat()
            rateTotal = historyRate * rateWeight
        }
        val status = IntArray(4)
        val rates = FloatArray(4)
        rates[3] = historyRate
        status[3] = if (validHistoryRate) 0 else 0x8000
        for (i in 0 until 3) {
            val a = ti - lag1[i]
            val b = ti - lag2[i]
            var quality = tq[ti] or tq[a] or tq[b]
            if (ti - 15 < lag1[i] || ti - 15 < lag2[i]) quality = 0x8000
            if (quality == 0) {
                val rate = (trend[ti] - trend[b]) * (rate2[i] / lag2[i]) +
                    (trend[ti] - trend[a]) * (rate1[i] / lag1[i])
                rates[i] = rate
                if (rate < -5f || rate > 5.5f) {
                    quality = 0x8000
                } else {
                    if (rate >= -5f && rate <= 5.5f) {
                        rateTotal += rate * rateWeights[i]
                        rateWeight += rateWeights[i]
                    }
                    total += project(trend[ti], trend[a], trend[b], lag1[i], lag2[i], projection1[i], projection2[i]) * 91f
                    totalWeight += 91f
                }
            }
            status[i] = quality
        }
        if (tq[ti] == 0) {
            total += trend[ti] * 10f
            totalWeight += 10f
        }
        var any = false
        var low = 0f
        var high = 0f
        for (i in status.indices) {
            if (status[i] != 0) continue
            if (!any || rates[i] < low) low = rates[i]
            if (!any || rates[i] > high) high = rates[i]
            any = true
        }

        val projectedGlucose = if (totalWeight > 0f) total / totalWeight + correction else 0f
        val projectedRate = if (rateWeight > 0f) rateTotal / rateWeight else 0f
        val previousWeight = if (gap < 16) previousWeights[gap].toFloat() else 0f
        val current = if (gap == 0) 0f else 120f / (previousWeight + 120f)
        val previous = if (gap == 0) 1f else previousWeight / (previousWeight + 120f)
        val glucose = if (previousGlucose > 0f) previous * previousGlucose + current * projectedGlucose else projectedGlucose
        val rate = if (previousGlucose > 0f && previousQuality == 0) previous * previousRate + current * projectedRate else projectedRate
        writeFloat(words, 0, projectedGlucose)
        writeFloat(words, 2, projectedRate)
        writeFloat(words, 4, glucose)
        writeFloat(words, 6, rate)
        writeFloat(words, 8, compressRate(rate))
        for (i in status.indices) words[10+i] = status[i].toShort()
        words[14] = if (any && high - low > 3f) 0x8000.toShort() else 0
        words[15] = ((if (!any) 0x8000 else 0) or if (requireHistory) status[3] else 0).toShort()
    }

    private fun project(current: Float, a: Float, b: Float, lagA: Int, lagB: Int, c1: Float, c2: Float): Float {
        var correction = 0f
        if (current >= 18f && current < 500f) {
            val delta = (current - b) * (c2 / lagB) + (current - a) * (c1 / lagA)
            val limit = when {
                current < 55f -> (current - 18f) * 40f / 37f
                current < 160f -> 40f
                else -> (500f - current) * 40f / 340f
            }
            val magnitude = abs(delta)
            correction = if (magnitude < limit) magnitude else limit
            if (delta < 0f) correction = -correction
        }
        return correction + current
    }

    private fun compressRate(rate: Float): Float {
        val magnitude = abs(rate)
        if (magnitude <= 1.25f) return .8f * rate
        if (magnitude >= 2f) return rate
        val compressed = ((magnitude.toDouble() - 1.25) * 1.3333333730697632 + 1.0).toFloat()
        return if (rate < 0f) -compressed else compressed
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
