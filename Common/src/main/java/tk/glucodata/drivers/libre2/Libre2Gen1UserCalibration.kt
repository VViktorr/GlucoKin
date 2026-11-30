package tk.glucodata.drivers.libre2

import kotlin.math.exp
import kotlin.math.sqrt

/** Port of the shared GPL-3.0-or-later calibrate/calculate.hpp and calculate.cpp
 * coefficient calculation (Juggluco, Jaap Korthals Altes).
 * The native store supplies bounded snapshots and serializes record mutations.
 * Gen1 sample matching, coefficient fitting and record updates live here.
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
        // Reject malformed primitive values before narrowing JNI doubles to integers.
        for (row in stream.indices step 4) {
            val stamp = stream[row]
            val flag = stream[row + 3]
            if (!stamp.isFinite() || stamp < 0.0 || stamp > 4294967295.0 ||
                stamp != stamp.toLong().toDouble() || !stream[row + 1].isFinite() ||
                (flag != 0.0 && flag != 1.0)) return null
        }
        fun time(i: Int) = stream[4 * i].toLong()
        fun glucose(i: Int) = stream[4 * i + 1]
        fun valid(i: Int) = stream[4 * i + 3] != 0.0
        var nextTime = 0xffffffffL
        var previousGroup = -1
        var end = count
        val selected = ArrayList<Double>()
        for (row in references.indices step 3) {
            val rawGroup = references[row]
            val rawTimestamp = references[row + 1]
            val reference = references[row + 2]
            if (!rawGroup.isFinite() || rawGroup < 0.0 || rawGroup > Int.MAX_VALUE.toDouble() ||
                rawGroup != rawGroup.toInt().toDouble() || !rawTimestamp.isFinite() ||
                rawTimestamp < 0.0 || rawTimestamp > now.toDouble() ||
                rawTimestamp != rawTimestamp.toLong().toDouble() || !reference.isFinite()) return null
            val group = rawGroup.toInt()
            val timestamp = rawTimestamp.toLong()
            if (group < previousGroup) return null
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

    /** Check whether the reference-entry UI can use a stable Gen1 reading.
     * -1: malformed snapshot; 0: no matching sample; 1: usable sample.
     * Use the same selection policy as the coefficient worker.
     */
    @JvmStatic
    fun referenceEligibility(stream: DoubleArray, timestamp: Long, minimum: Int, maximum: Int): Int {
        val samples = selectSamples(stream, doubleArrayOf(0.0, timestamp.toDouble(), 0.0),
            timestamp, minimum, maximum) ?: return -1
        return if (samples.isEmpty()) 0 else 1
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

    private fun validCoefficients(records: DoubleArray): Boolean {
        if (records.size % 3 != 0 || records.size > 150) return false
        var previous = -1.0
        for (i in records.indices step 3) {
            val t = records[i]
            if (!t.isFinite() || t < 0 || t > 4294967295.0 || t != t.toLong().toDouble() ||
                t < previous || !records[i+1].isFinite() || !records[i+2].isFinite()) return false
            previous = t
        }
        return true
    }

    private fun coefficientBefore(records: DoubleArray, time: Long, latest: Boolean): Int {
        if (latest) return records.size - 3
        var low = 0
        var high = records.size / 3
        while (low < high) {
            val middle = low + (high - low) / 2
            if (records[3 * middle] < time) low = middle + 1 else high = middle
        }
        return 3 * (low - 1)
    }

    private fun applyCoefficient(records: DoubleArray, at: Int, time: Long, value: Double): Double =
        if (at < 0) Double.NaN else Libre2Gen1ReadingResult.calibrate(value, time.toUInt(),
            records[at].toLong().toUInt(), records[at+1], records[at+2])

    /** Shared export calibration selects the newest coefficient strictly before
     * the reading, or the latest overall when calibration of past data is on.
     * NaN means no applicable calibration. A malformed snapshot also returns NaN.
     */
    @JvmStatic
    fun calibrateAt(records: DoubleArray, time: Long, value: Double, calibratePast: Boolean): Double {
        if (time !in 0L..0xffffffffL || !value.isFinite() || !validCoefficients(records)) return Double.NaN
        return applyCoefficient(records, coefficientBefore(records, time, calibratePast), time, value)
    }

    /** Shared export Auto lane, before exchange smoothing. Validate and
     * select coefficients once per batch; keep the native round() convention.
     * Each input row is (timestamp, stored mg/dL). Missing calibration keeps
     * the original reading. Nonrepresentable results refuse the entire batch.
     */
    @JvmStatic
    fun calibrateExportBatch(records: DoubleArray, rows: LongArray, latest: Boolean): IntArray? {
        if (rows.size % 2 != 0 || !validCoefficients(records)) return null
        val result = IntArray(rows.size / 2)
        for (i in result.indices) {
            val time = rows[2*i]
            val raw = rows[2*i+1]
            if (time !in 0L..0xffffffffL || raw !in 1L..Int.MAX_VALUE.toLong()) return null
            val v = applyCoefficient(records, coefficientBefore(records, time, latest), time, raw.toDouble())
            if (v.isNaN()) {
                result[i] = raw.toInt()
                continue
            }
            if (!v.isFinite()) return null
            val rounded = if (v < 0.0) kotlin.math.ceil(v-0.5) else kotlin.math.floor(v+0.5)
            if (rounded < Int.MIN_VALUE.toDouble() || rounded > Int.MAX_VALUE.toDouble()) return null
            result[i] = rounded.toInt()
        }
        return result
    }

    /** Graph output consists of (input index, calibrated value) pairs.
     * NaN preserves the original record, including its resolved-glucose flag.
     * Keep the legacy graph's distinct forward/latest and historical policies.
     */
    @JvmStatic
    fun planGraph(records: DoubleArray, rows: DoubleArray, latest: Boolean, allValues: Boolean): DoubleArray? {
        if (rows.size % 4 != 0 || !validCoefficients(records)) return null
        val count = rows.size / 4
        fun time(i: Int) = rows[4*i].toLong()
        fun valid(i: Int) = rows[4*i+2] == 1.0
        fun resolved(i: Int) = rows[4*i+3] == 1.0
        for (i in 0 until count) {
            val t = rows[4*i]
            if (!t.isFinite() || t < 0 || t > 4294967295.0 || t != t.toLong().toDouble() ||
                !rows[4*i+1].isFinite() ||
                (rows[4*i+2] != 0.0 && rows[4*i+2] != 1.0) ||
                (rows[4*i+3] != 0.0 && rows[4*i+3] != 1.0)) return null
        }
        fun original() = if (allValues) DoubleArray(count*2) {
            if (it%2 == 0) (it/2).toDouble() else Double.NaN
        } else DoubleArray(0)
        if (records.isEmpty() || count == 0) return original()
        fun value(i: Int, at: Int) = applyCoefficient(records, at, time(i), rows[4*i+1])
        // Primitive storage: avoid allocating a Pair and two boxed numbers
        // per glucose row when drawing long historical windows.
        val output = DoubleArray(count * 2)
        var used = 0
        fun append(index: Int, value: Double) {
            output[used++] = index.toDouble()
            output[used++] = value
        }
        var at = records.size - 3
        if (latest) {
            for (i in 0 until count) {
                if (!valid(i)) continue
                val v = if (resolved(i)) Double.NaN else value(i, at)
                if (resolved(i) || v.isFinite()) append(i, v)
            }
        } else {
            var i = count - 1
            while (i >= 0 && !valid(i)) i--
            if (i < 0) return DoubleArray(0)
            at = coefficientBefore(records, time(i), false)
            if (at < 0) return original()
            while (i >= 0) {
                if (valid(i)) {
                    if (resolved(i)) append(i, Double.NaN)
                    else {
                        while (at >= 0 && records[at] > time(i)) at -= 3
                        if (at < 0) {
                            if (allValues) for (j in i downTo 0) append(j, Double.NaN)
                            break
                        }
                        val v = value(i, at)
                        if (v.isFinite() || allValues) append(i, if (v.isFinite()) v else Double.NaN)
                    }
                }
                i--
            }
            // Reverse complete (slot, value) pairs, not individual doubles.
            var left = 0
            var right = used - 2
            while (left < right) {
                val slot = output[left]
                val value = output[left+1]
                output[left] = output[right]
                output[left+1] = output[right+1]
                output[right] = slot
                output[right+1] = value
                left += 2
                right -= 2
            }
        }
        return output.copyOf(used)
    }

    /** Count coefficients strictly before a Clone restart timestamp. */
    @JvmStatic
    fun cloneCursorAt(times: LongArray, time: Long): Int {
        if (times.size > 50 || time !in 0L..0xffffffffL) return -1
        var previous = -1L
        var count = 0
        for (t in times) {
            if (t !in 0L..0xffffffffL || t < previous) return -1
            if (t < time) count++
            previous = t
        }
        return count
    }

    /** Clone sends the suffix [first,count), or just the new count after deletion. */
    @JvmStatic
    fun cloneSendStart(count: Int, cursor: Long): Int {
        if (count !in 0..50 || cursor !in 0L..0xffffffffL) return -1
        return minOf(count.toLong(),cursor).toInt()
    }

    /** Acknowledge only the unchanged coefficient suffix actually transmitted. */
    @JvmStatic
    fun cloneAcknowledgedCursor(sentCount: Int, sentCursor: Long, sentStart: Int,
                                observedCount: Int, observedCursor: Long,
                                sameCoefficients: Boolean): Int {
        val expectedStart = cloneSendStart(sentCount, sentCursor)
        if (!sameCoefficients || expectedStart < 0 || sentStart != expectedStart ||
            sentCount != observedCount || sentCursor != observedCursor ||
            sentCursor == sentCount.toLong()) return -1
        return sentCount
    }

    /** Shared calibration ABI: timestamp (u32), weight (f32), a and b (f64).
     * Native callers serialize writers with the calibration mutex and lend only
     * the calibration table, its count and the adjacent Clone cursor array.
     * Return -2 for invalid input, -1 for a refused operation, or an index.
     */
    @JvmStatic
    fun mutateRecords(buffer: java.nio.ByteBuffer, capacity: Int, peers: Int,
                      operation: Int, key: Long, weight: Float, a: Double, b: Double): Int {
        val stride = 24
        if (capacity !in 1..50 || peers < 0 || buffer.isReadOnly ||
            buffer.limit() != buffer.capacity() || operation !in 0..4 ||
            key !in 0L..0xffffffffL) return -2
        val countAt = capacity * stride
        val cursorAt = countAt + 4
        if (cursorAt.toLong() + 4L * peers > buffer.capacity()) return -2
        val data = buffer.duplicate().order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val count = data.getInt(countAt)
        if (count !in 0..capacity) return -2
        fun time(i: Int) = data.getInt(i * stride).toUInt().toLong()
        for (i in 1 until count) if (time(i) < time(i - 1)) return -2
        if ((operation == 0 || operation == 3) &&
            (!weight.isFinite() || !a.isFinite() || !b.isFinite() || weight <= 0f)) return -2

        fun lowerBound(t: Long): Int {
            var i = 0
            while (i < count && time(i) < t) i++
            return i
        }
        fun upperBound(t: Long): Int {
            var i = 0
            while (i < count && time(i) <= t) i++
            return i
        }
        fun move(from: Int, to: Int, rows: Int) {
            if (rows <= 0 || from == to) return
            val bytes = ByteArray(rows * stride)
            val source = data.duplicate()
            source.position(from * stride)
            source.get(bytes)
            val target = data.duplicate()
            target.position(to * stride)
            target.put(bytes)
        }
        fun rewind(index: Int) {
            for (i in 0 until peers) {
                val at = cursorAt + 4 * i
                if (data.getInt(at).toUInt() > index.toUInt()) data.putInt(at, index)
            }
        }
        fun put(index: Int, timestamp: Long) {
            val at = index * stride
            data.putInt(at, timestamp.toInt())
            data.putFloat(at + 4, weight)
            data.putDouble(at + 8, a)
            data.putDouble(at + 16, b)
        }
        when (operation) {
            0 -> { // Insert or replace by timestamp, removing duplicate records.
                val index = lowerBound(key)
                val after = upperBound(key)
                // A full table may replace an existing timestamp, but not
                // insert a new one. Do not evict an unrelated calibration.
                if (count == capacity && index == after) return -1
                move(after, index + 1, count - after)
                put(index, key)
                if (index < count) rewind(index)
                data.putInt(countAt, count - (after - index) + 1)
                return index
            }
            1 -> { // Remove all matching timestamps; return the recalculation boundary.
                val index = lowerBound(key)
                val after = upperBound(key)
                if (index == after) return index
                move(after, index, count - after)
                if (after < count) rewind(index)
                data.putInt(countAt, count - (after - index))
                return index
            }
            2 -> { // Explicit deletion from the calibration list.
                if (key >= count.toLong()) return -1
                val index = key.toInt()
                move(index + 1, index, count - index - 1)
                if (index + 1 < count) rewind(index)
                data.putInt(countAt, count - 1)
                return index
            }
            4 -> { // A Clone receiver rewinds downstream peers after a coefficient update.
                if (key > capacity.toLong()) return -1
                rewind(key.toInt())
                return key.toInt()
            }
            else -> { // Recalculated coefficients, with stable timestamp.
                if (key >= count.toLong()) return -1
                val index = key.toInt()
                put(index, time(index))
                rewind(index)
                return index
            }
        }
    }

    /** Replace a reference timestamp and its coefficients as one transaction.
     * Failure leaves the previous table and all Clone cursors untouched.
     */
    @JvmStatic
    fun replaceRecords(buffer: java.nio.ByteBuffer, capacity: Int, peers: Int,
                       oldTime: Long, newTime: Long, weight: Float, a: Double, b: Double): Int {
        if (capacity !in 1..50 || peers < 0 || buffer.isReadOnly ||
            buffer.limit() != buffer.capacity() || oldTime !in 0L..0xffffffffL ||
            newTime !in 0L..0xffffffffL) return -2
        val length = capacity * 24L + 4L + peers * 4L
        if (length > buffer.capacity()) return -2
        val staged = java.nio.ByteBuffer.allocate(length.toInt())
        for (i in 0 until length.toInt()) staged.put(i, buffer.get(i))
        val removed = mutateRecords(staged, capacity, peers, 1, oldTime, 0f, 0.0, 0.0)
        if (removed < 0) return removed
        val inserted = mutateRecords(staged, capacity, peers, 0, newTime, weight, a, b)
        if (inserted < 0) return inserted
        val firstChanged = minOf(removed, inserted)
        // Replacing the final row can leave the count unchanged. A peer that
        // had already sent the whole table must send that changed row again.
        staged.order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val cursorAt = capacity * 24 + 4
        for (i in 0 until peers) {
            val at = cursorAt + 4 * i
            if (staged.getInt(at).toUInt() > firstChanged.toUInt()) staged.putInt(at, firstChanged)
        }
        for (i in 0 until length.toInt()) buffer.put(i, staged.get(i))
        return firstChanged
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
