package tk.glucodata.drivers.libre2

import kotlin.math.exp
import kotlin.math.sqrt

/** Port of the shared GPL-3.0-or-later calibrate/calculate.hpp and calculate.cpp
 * coefficient calculation (Juggluco, Jaap Korthals Altes).
 * Samples have already been matched and admitted by the shared data store.
 * No storage, sensor-selection or UI policy is performed here.
 */
internal object Libre2Gen1UserCalibration {
    /** Shared store rows: timestamp, glucose, rate, valid. Reference rows:
     * source group, timestamp, glucose (already converted to mg/dL).
     * Reference groups arrive in their original order, newest first within each.
     * An empty result means no eligible pairs; null indicates malformed input.
     */
    @JvmStatic
    fun selectSamples(stream: DoubleArray, references: DoubleArray, now: Long,
                      minimum: Int, maximum: Int): DoubleArray? {
        if (stream.size % 4 != 0 || references.size % 3 != 0 ||
            now !in 0L..0xffffffffL || minimum > maximum) return null
        val count = stream.size / 4
        fun time(i: Int) = stream[4 * i].toLong()
        fun glucose(i: Int) = stream[4 * i + 1]
        fun valid(i: Int) = stream[4 * i + 3] != 0.0
        var nextTime = 0xffffffffL
        var previousGroup = -1
        var end = count
        val selected = ArrayList<Double>()
        for (row in references.indices step 3) {
            val group = references[row].toInt()
            val timestamp = references[row + 1].toLong()
            val reference = references[row + 2]
            if (group < previousGroup || timestamp !in 0L..now || !reference.isFinite()) return null
            if (group != previousGroup) {
                end = count
                previousGroup = group
            }
            if (timestamp > nextTime || end == 0) continue
            var low = 0
            var high = end
            while (low < high) {
                val mid = low + (high - low) / 2
                if (time(mid) < timestamp) low = mid + 1 else high = mid
            }
            var index = low
            while (index < end && !valid(index)) index++
            if (index == end) {
                index--
                while (index >= 0 && !valid(index)) index--
                if (index < 0 || time(index) + 180 < timestamp) continue
            }
            if (time(index) - timestamp > 180) continue
            val rate = stream[4 * index + 2]
            if (rate >= 1.0 || rate <= -1.0) continue
            val current = glucose(index)
            var neighbour = index - 1
            var unsuitable = false
            while (neighbour >= 0 && time(neighbour) > time(index) - 360) {
                if (glucose(neighbour) < current - 9 || glucose(neighbour) > current + 9) {
                    unsuitable = true
                    break
                }
                neighbour--
            }
            neighbour = index + 1
            while (!unsuitable && neighbour < end && time(neighbour) < time(index) + 360) {
                if (glucose(neighbour) < current - 9 || glucose(neighbour) > current + 9) {
                    unsuitable = true
                    break
                }
                neighbour++
            }
            if (unsuitable) continue
            val weight = 2.0 / (1.0 + exp(2.3148148148148148e-6 * (now - timestamp)))
            if (weight <= 0.0) continue
            // Legacy selection reserves the interval even for an out-of-range pair.
            nextTime = (timestamp - 1800) and 0xffffffffL
            end = index
            if (current < minimum || current > maximum) continue
            selected.add(current)
            selected.add(reference)
            selected.add(weight)
        }
        return selected.toDoubleArray()
    }

    /** Fit directly from the store snapshot, with no native sample-selection pass. */
    @JvmStatic
    fun fitReadings(stream: DoubleArray, references: DoubleArray, now: Long,
                    minimum: Int, maximum: Int, offsetOnly: Boolean): DoubleArray? {
        val samples = selectSamples(stream, references, now, minimum, maximum) ?: return null
        if (samples.isEmpty()) return samples
        var count = 0
        var sum = 0.0
        for (row in stream.indices step 4) {
            if (stream[row + 3] != 0.0) {
                sum += stream[row + 1]
                count++
            }
        }
        val mean = if (count > 0) sum / count else Double.NaN
        var variance = 0.0
        for (row in stream.indices step 4) {
            if (stream[row + 3] != 0.0) {
                val delta = stream[row + 1] - mean
                variance += delta * delta
            }
        }
        val deviation = if (count > 0) sqrt(variance / count) else Double.NaN
        return coefficients(samples, deviation, offsetOnly)
    }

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
