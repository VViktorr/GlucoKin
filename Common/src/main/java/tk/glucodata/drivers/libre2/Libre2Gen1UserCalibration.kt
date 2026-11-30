package tk.glucodata.drivers.libre2

import kotlin.math.exp
import kotlin.math.sqrt

/** Port of the shared GPL-3.0-or-later calibrate/calculate.hpp and calculate.cpp
 * coefficient calculation (Juggluco, Jaap Korthals Altes).
 * Samples have already been matched and admitted by the shared data store.
 * No storage, sensor-selection or UI policy is performed here.
 */
internal object Libre2Gen1UserCalibration {
    /** Each input row is sensor glucose, reference glucose, age weight. */
    @JvmStatic
    fun coefficients(samples: DoubleArray, streamDeviation: Double, offsetOnly: Boolean): DoubleArray? {
        if (samples.isEmpty() || samples.size % 3 != 0) return null
        val count = samples.size / 3
        var total = 0.0
        var distance = 0.0
        var sum = 0.0
        for (i in 0 until count) {
            val x = samples[3 * i]
            val y = samples[3 * i + 1]
            val w = samples[3 * i + 2]
            if (!x.isFinite() || !y.isFinite() || !w.isFinite() || w <= 0.0) return null
            total += w
            distance += w * (y - x)
            sum += x
        }
        if (!total.isFinite() || total <= 0.0) return null
        val decay = exp(-total / 3.0)
        if (total >= 4.0 && !offsetOnly && streamDeviation.isFinite()) {
            val mean = sum / count
            var variance = 0.0
            for (i in 0 until count) {
                val dx = samples[3 * i] - mean
                variance += dx * dx
            }
            if (sqrt(variance / count) > streamDeviation * 0.7) {
                var numeratorA = 0.0
                var numeratorB = 0.0
                var denominator = 0.0
                for (i in 0 until count - 1) {
                    val xi = samples[3 * i]
                    val yi = samples[3 * i + 1]
                    val wi = samples[3 * i + 2]
                    var a = 0.0
                    var b = 0.0
                    var d = 0.0
                    for (j in i + 1 until count) {
                        val xj = samples[3 * j]
                        val yj = samples[3 * j + 1]
                        val wj = samples[3 * j + 2]
                        val dx = xi - xj
                        a += wj * dx * (yi - yj)
                        b += wj * dx * (xi * yj - xj * yi)
                        d += wj * (dx * dx)
                    }
                    numeratorA += wi * a
                    numeratorB += wi * b
                    denominator += wi * d
                }
                if (denominator <= 0.0 || !denominator.isFinite()) return null
                val rawA = numeratorA / denominator
                val rawB = numeratorB / denominator
                val slope = rawA - (rawA - 1.0) * decay
                val offset = rawB * (1.0 - decay)
                if (!slope.isFinite() || !offset.isFinite()) return null
                return doubleArrayOf(slope, offset, total)
            }
        }
        val offset = distance / total * (1.0 - decay)
        return if (offset.isFinite()) doubleArrayOf(1.0, offset, total) else null
    }
}
