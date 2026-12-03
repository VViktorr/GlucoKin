package tk.glucodata.drivers.libre2

import java.util.TreeMap

/** Gen1's Auto/History export from a bounded snapshot of the shared native store. */
internal object Libre2Gen1HistoryExport {
    /** Plan an unsent LibreView history batch without modifying the store.
     * Each row is timestamp and a flag (valid and not previously sent).
     * Result starts with the next cursor, followed by selected absolute slots.
     * Preserve the legacy rule: start is checked when finding the first row;
     * after that, send all eligible rows up to the official wear cutoff.
     */
    @JvmStatic
    fun planLibreViewHistory(rows: LongArray, first: Int, start: Long, cutoff: Long): IntArray? =
        planLibreViewHistory(rows, first, start, cutoff, first.toLong() + rows.size / 2)

    /** Defer a cursor-only result at the bitmap boundary if the real store
     * still contains history outside the representable range.
     */
    @JvmStatic
    fun planLibreViewHistory(rows: LongArray, first: Int, start: Long, cutoff: Long,
                             actualEnd: Long): IntArray? {
        if (rows.size % 2 != 0 || first < 0 ||
            start !in 0L..0xffffffffL || cutoff !in 0L..0xffffffffL ||
            actualEnd !in 0L..0xffffffffL ||
            rows.size / 2 > Int.MAX_VALUE - first) return null
        val count = rows.size / 2
        val end = first + count
        if (actualEnd < end.toLong()) return null
        for (i in 0 until count) {
            if (rows[2 * i] !in 0L..0xffffffffL || rows[2 * i + 1] !in 0L..1L) return null
        }
        val slots = ArrayList<Int>()
        var cursor = first + count
        var started = false
        for (i in 0 until count) {
            val time = rows[2 * i]
            if (rows[2 * i + 1] == 0L || (!started && time <= start)) continue
            if (time > cutoff) {
                cursor = first + i
                break
            }
            started = true
            slots.add(first + i)
        }
        if (slots.isEmpty() && cursor == end && actualEnd > end.toLong()) return null
        return IntArray(slots.size + 1).also { result ->
            result[0] = cursor
            slots.forEachIndexed { index, slot -> result[index + 1] = slot }
        }
    }

    /** Translate the acknowledged cursor when LibreView changes history mode.
     * Each input entry is the sensor minute of a valid row, or -1.
     * The old uploader deliberately rewinds to the earliest matching poll
     * when leaving real history; preserve that behavior rather than skip rows.
     */
    @JvmStatic
    fun planLibreViewMode(polls: IntArray, history: IntArray, pollCursor: Int,
                          historyCursor: Int, toRealHistory: Boolean): Int {
        if (pollCursor < 0 || historyCursor < 0 ||
            polls.any { it < -1 || it > 65535 } ||
            history.any { it < -1 || it > 65535 }) return -1
        if (toRealHistory) {
            if (pollCursor > polls.size) return -1
            // The saturated index no longer describes the last transmitted row.
            if (pollCursor == 0x3fff) return historyCursor
            for (i in pollCursor - 1 downTo 0) {
                val minute = polls[i]
                if (minute >= 0) return 1 + (minute + 6) / 15
            }
            return 4
        }
        if (historyCursor > history.size) return -1
        var boundary = 0
        for (i in historyCursor - 1 downTo 0) {
            val minute = history[i]
            if (minute >= 0) {
                boundary = minute + 8
                break
            }
        }
        for (i in polls.indices) {
            if (polls[i] >= 0 && polls[i] < boundary) return i + 1
        }
        return 0
    }

    /** Plan complete 15-minute LibreView buckets from the BLE store.
     * Each row is time, sensor minute, valid (0/1). Result is next poll cursor,
     * next history cursor, then triples (bucket minute, first slot, exclusive end).
     * No partial final bucket is acknowledged, even at the official wear cutoff.
     */
    @JvmStatic
    fun planLibreViewPollBuckets(rows: LongArray, first: Int, start: Long, cutoff: Long): IntArray? {
        if (rows.size % 3 != 0 || start !in 0L..0xffffffffL || cutoff !in 0L..0xffffffffL) return null
        val count = rows.size / 3
        if (first !in 0..count) return null
        fun time(i: Int) = rows[3 * i]
        fun minute(i: Int) = rows[3 * i + 1].toInt()
        fun valid(i: Int) = rows[3 * i + 2] == 1L
        for (i in 0 until count) {
            if (time(i) !in 0L..0xffffffffL || rows[3*i+2] !in 0L..1L ||
                (valid(i) && rows[3*i+1] !in 0L..65535L)) return null
        }
        fun empty(cursor: Int) = intArrayOf(cursor, 0)
        if (first == count) return empty(count)
        var last = count - 1
        while (last >= first && !valid(last)) last--
        if (last < first) return empty(count)
        while (last >= first && (!valid(last) || time(last) > cutoff)) last--
        if (last < first) return empty(first)
        val remainder = minute(last) % 15
        if (remainder != 7) {
            val limit = minute(last) - ((remainder + 8) % 15)
            do { last-- } while (last >= first && (!valid(last) || minute(last) > limit))
            if (last < first) return empty(first)
        }
        val end = last + 1
        var found = first
        if (time(first) < start) {
            // Same lower_bound as the shared uploader.
            var low = first
            var high = end
            while (low < high) {
                val mid = low + (high - low) / 2
                if (time(mid) < start) low = mid + 1 else high = mid
            }
            found = low
        }
        var startId = if (found > 0 && valid(found - 1)) minute(found - 1) + 1 else 0
        while (found < end && !valid(found)) found++
        if (found == end) return empty(end)
        if (startId == 0) startId = minute(found)
        val previousId = (startId + 6) / 15 * 15
        var id = previousId + 15
        while (found < end && (!valid(found) || minute(found) < previousId + 8)) found++
        if (found == end) return empty(end)
        val result = ArrayList<Int>()
        result.add(found)
        result.add(0)
        var cursor = found
        var lastHistory = 0
        while (cursor < end && id + 7 <= minute(last)) {
            val begin = cursor
            var used = -1
            while (cursor < end && minute(cursor) <= id + 7) {
                if (time(cursor) > cutoff) return null
                used = cursor
                cursor++
                while (cursor < end && !valid(cursor)) cursor++
            }
            if (used >= begin) {
                result.add(id)
                result.add(begin)
                result.add(used + 1)
                result[0] = used + 1
                lastHistory = id / 15 + 1
            }
            id += 15
        }
        result[1] = lastHistory
        return result.toIntArray()
    }

    /** Validate a proposed batch against the shared persistent format.
     * Keep planning and validation separate: a valid algorithm result may
     * still be unrepresentable in an older native store.
     */
    @JvmStatic
    fun fitsLibreViewStorage(plan: IntArray, pollCursor: Int, flagCount: Int): Boolean {
        if (flagCount !in 1..65536 || pollCursor !in 0..0x3fff ||
            plan.size < 2 || (plan.size - 2) % 3 != 0 ||
            plan[0] !in pollCursor..0x3fff || plan[1] !in 0..flagCount) return false
        var end = pollCursor
        var previousId = -1
        for (i in 2 until plan.size step 3) {
            val id = plan[i]
            val begin = plan[i+1]
            val next = plan[i+2]
            if (id !in 0..65535 || id % 15 != 0 || id <= previousId ||
                id / 15 >= flagCount || begin < end || next <= begin ||
                next > plan[0]) return false
            end = next
            previousId = id
        }
        return if (previousId < 0) plan[1] == 0
            else end == plan[0] && plan[1] == previousId / 15 + 1
    }

    /** Continue synthesized history beyond the legacy 14-bit poll cursor.
     * At saturation the existing per-bucket acknowledgement flags become the
     * source of truth. Replan from the requested date, not from a truncated
     * array index, then omit only acknowledged buckets. No disk ABI changes.
     * Return null if the remaining pending bucket cannot fit the flag table.
     */
    @JvmStatic
    fun planStoredLibreViewBuckets(rows: LongArray, first: Int, start: Long,
                                  cutoff: Long, flags: ByteArray): IntArray? {
        if (first !in 0..0x3fff || flags.isEmpty() || flags.size > 65536 ||
            flags.any { it != 0.toByte() && it != 1.toByte() }) return null
        val saturated = first == 0x3fff
        val plan = planLibreViewPollBuckets(rows, if (saturated) 0 else first, start, cutoff)
            ?: return null
        val output = ArrayList<Int>()
        output.add(first)
        output.add(0)
        var blocked = false
        for (i in 2 until plan.size step 3) {
            val id = plan[i]
            val slot = id / 15
            if (slot >= flags.size) { blocked = true; break }
            if (saturated && flags[slot] != 0.toByte()) continue
            output.add(id)
            output.add(plan[i+1])
            output.add(plan[i+2])
            output[0] = plan[i+2]
            output[1] = slot + 1
        }
        if (output.size == 2 && blocked) return null
        // At saturation, an empty plan never changes the stored index.
        if (output.size == 2 && !saturated) output[0] = minOf(first, plan[0])
        return output.toIntArray()
    }

    /** Reset/replay cursor without silently wrapping the persisted fields.
     * Restart a saturated poll from the requested date and use cleared flags.
     */
    @JvmStatic
    fun planLibreViewReset(poll: Int, history: Int, scan: Int, flagCount: Int): IntArray? {
        if (poll < 0 || history < 0 || scan !in 0..65535 || flagCount !in 1..65536) return null
        if (history > flagCount) return null
        return intArrayOf(if (poll > 0x3fff) 0 else poll, history, scan, poll)
    }

    /** Choose reset positions from valid timestamps, including sparse history.
     * Invalid slots are -1. A linear search also handles a nonmonotone store
     * conservatively without skipping an earlier qualifying record.
     */
    @JvmStatic
    fun planLibreViewResetRows(polls: LongArray, history: LongArray, scans: LongArray,
                              start: Long, flagCount: Int): IntArray? {
        if (start !in 0L..0xffffffffL) return null
        fun first(rows: LongArray): Int {
            if (rows.any { it !in -1L..0xffffffffL }) return -1
            val index = rows.indexOfFirst { it >= start }
            return if (index >= 0) index else rows.size
        }
        return planLibreViewReset(first(polls), first(history), first(scans), flagCount)
    }

    /**
     * Resolve the complete reset publication, including the absolute current
     * index. The poll cursor in the legacy history format is relative to the
     * poll slice. Do not silently narrow either representation.
     * Output: relative poll, history, scan, absolute current.
     */
    @JvmStatic
    fun planLibreViewResetPublication(polls: LongArray, history: LongArray, scans: LongArray,
                                     start: Long, flagCount: Int, pollBase: Long): LongArray? {
        val max = 0xffffffffL
        if (pollBase !in 0L..max || polls.size.toLong() > max - pollBase) return null
        val plan = planLibreViewResetRows(polls, history, scans, start, flagCount) ?: return null
        return longArrayOf(plan[0].toLong(), plan[1].toLong(), plan[2].toLong(),
            pollBase + plan[3])
    }

    /**
     * Complete replay state. The first sensor is reset to a requested date;
     * later sensors and an explicit full reset start at the beginning.
     * Output: poll, history, scan, absolute current, scan offset, replay date,
     * real-history mode, scan-initialized flag. The store still owns publication.
     */
    @JvmStatic
    fun planLibreViewResetState(polls: LongArray, history: LongArray, scans: LongArray,
                               start: Long, flagCount: Int, pollBase: Long, fullReplay: Boolean): LongArray? {
        if (start !in 0L..0xffffffffL || flagCount !in 1..65536 ||
            pollBase !in 0L..0xffffffffL) return null
        if (fullReplay) {
            if (polls.isNotEmpty() || history.isNotEmpty() || scans.isNotEmpty() || pollBase != 0L)
                return null
            return longArrayOf(0, 0, 0, 0, 0, start, 0, 0)
        }
        val plan = planLibreViewResetPublication(polls, history, scans, start, flagCount, pollBase)
            ?: return null
        return plan + longArrayOf(0, start, 0, 1)
    }

    /** Bound real-history export to both physical storage and the persisted
     * acknowledgement bitmap. Result: low 32 bits = exclusive end; bit 32
     * indicates a nonempty range to inspect. -1 refuses invalid bounds or an
     * exhausted bitmap with additional history still present.
     */
    @JvmStatic
    fun planRealHistoryRange(cursor: Long, end: Long, physical: Int, flagCount: Int): Long {
        if (physical < 0 || flagCount !in 1..65535 ||
            cursor !in 0L..flagCount.toLong() || end !in 0L..physical.toLong()) return -1
        val bounded = minOf(end, flagCount.toLong())
        if (cursor >= bounded) return if (end > bounded) -1 else bounded
        return (1L shl 32) or bounded
    }

    /** Choose the history lane from the persisted first stream-history marker. */
    @JvmStatic
    fun selectLibreViewHistoryMode(startedWithStream: Int, historyCursor: Int, pollCount: Long): Int {
        if (startedWithStream !in 0..65535 || historyCursor !in 0..65535 ||
            pollCount !in 0L..0xffffffffL) return -1
        return if ((startedWithStream != 0 &&
            (historyCursor >= startedWithStream || startedWithStream == 1)) || pollCount == 0L) 1 else 0
    }

    /** Retain the viewed queue outside an acknowledged absolute current prefix.
     * Preserve order, duplicates and the legacy negative sentinel policy.
     */
    @JvmStatic
    fun retainViewedAfterPublication(viewed: IntArray, previous: Long, next: Long): IntArray? {
        if (previous !in 0L..0xffffffffL || next !in 0L..0xffffffffL || next <= previous) return null
        return viewed.filter { it < 0 || it.toLong() >= next }.toIntArray()
    }

    /** Validate a mode transition against the persisted cursor representations. */
    @JvmStatic
    fun planStoredLibreViewMode(polls: IntArray, history: IntArray, pollCursor: Int,
                               historyCursor: Int, toRealHistory: Boolean, flagCount: Int): Int {
        if (flagCount !in 1..65535 || pollCursor !in 0..0x3fff ||
            historyCursor !in 0..flagCount) return -1
        val next = planLibreViewMode(polls, history, pollCursor, historyCursor, toRealHistory)
        return next.takeIf { it in 0..(if (toRealHistory) flagCount else 0x3fff) } ?: -1
    }

    /** Select the latest current reading and previously viewed readings.
     * Rows are (timestamp, valid, current) triples relative to the absolute
     * store base. Result: exclusive cursor, latest slot (-1 if absent), then
     * viewed slots in their original order. Only actual uploads advance it.
     */
    @JvmStatic
    fun planLibreViewCurrents(rows: LongArray, base: Int, cursor: Long,
                              viewed: IntArray, now: Long, cutoff: Long): IntArray? {
        if (rows.size % 3 != 0 || base < 0 || cursor !in 0L..0xffffffffL ||
            now !in 0L..0xffffffffL || cutoff !in 0L..0xffffffffL) return null
        val count = rows.size / 3
        if (count > Int.MAX_VALUE - base) return null
        val end = base + count
        fun time(i: Int) = rows[3 * (i - base)]
        fun valid(i: Int) = rows[3 * (i - base) + 1] == 1L
        fun current(i: Int) = rows[3 * (i - base) + 2] == 1L
        for (i in base until end) {
            val at = 3 * (i - base)
            if (time(i) !in 0L..0xffffffffL || rows[at+1] !in 0L..1L ||
                rows[at+2] !in 0L..1L || (current(i) && !valid(i))) return null
        }
        if (cursor >= end) return intArrayOf(end, -1)
        val first = maxOf(base, cursor.toInt())
        // Do not acknowledge records withheld by the official-wear filter.
        // A later change of the filter must be able to revisit these slots.
        var eligibleEnd = end
        for (i in first until end) {
            if (valid(i) && time(i) > cutoff) {
                eligibleEnd = i
                break
            }
        }
        var latest = -1
        for (i in eligibleEnd - 1 downTo first) {
            if (!current(i) || time(i) > cutoff) continue
            if (time(i) < now - 300L) return intArrayOf(first, -1)
            latest = i
            break
        }
        val limit = if (latest >= 0) latest else eligibleEnd
        val selected = viewed.filter { it in first until limit && valid(it) && time(it) <= cutoff }.distinct()
        if (latest < 0 && selected.isEmpty()) return intArrayOf(first, -1)
        return intArrayOf(eligibleEnd, latest) + selected.toIntArray()
    }

    /** Select NFC scans for LibreView. The first two results are the signed
     * offset and next record number; subsequent entries are absolute scan slots.
     * Invalid slots consume record numbers but do not produce an upload row.
     */
    @JvmStatic
    fun planLibreViewScans(times: LongArray, startId: Int, offset: Int,
                           initialized: Boolean, after: Long, start: Long, cutoff: Long): IntArray? {
        if (startId !in 0..65535 || offset !in -32768..32767 ||
            after !in 0L..0xffffffffL || start !in 0L..0xffffffffL ||
            cutoff !in 0L..0xffffffffL || times.any { it !in -1L..0xffffffffL }) return null
        var begin = startId + offset
        if (!initialized || begin !in 0..times.size) {
            begin = times.indexOfFirst { it >= after }.let { if (it < 0) times.size else it }
        }
        val nextOffset = begin - startId
        if (nextOffset !in -32768..32767) return null
        val filter = if (startId != 0) 0L else start
        val output = ArrayList<Int>()
        output.add(nextOffset)
        output.add(startId)
        var id = startId
        for (i in begin until times.size) {
            val time = times[i]
            if (time >= 0 && time > cutoff) break
            if (id == 65535) return null
            id++
            if (time > filter) output.add(i)
        }
        output[1] = id
        return output.toIntArray()
    }

    /** Aggregate planned buckets. Input rows: time, minute, valid, stored mg/dL,
     * raw counterpart, resolved export mg/dL (-1 for stock-only buckets).
     * Output per bucket: average timestamp, rounded mg/dL, average raw, mixed flag.
     * The shared exchange resolver still applies the user's smoothing/view mode.
     */
    @JvmStatic
    fun aggregateLibreViewPollBuckets(rows: LongArray, plan: IntArray): LongArray? {
        if (rows.size % 6 != 0 || plan.size < 2 || (plan.size - 2) % 3 != 0) return null
        val count = rows.size / 6
        if (plan[0] !in 0..count) return null
        val result = LongArray((plan.size - 2) / 3 * 4)
        var previousEnd = 0
        for (i in 0 until result.size / 4) {
            val id = plan[2+3*i]
            val begin = plan[3+3*i]
            val end = plan[4+3*i]
            if (id !in 0..65535 || id % 15 != 0 || begin < previousEnd ||
                begin >= end || end > plan[0]) return null
            var timeSum = 0L
            var glucoseSum = 0L
            var rawSum = 0L
            var resolvedSum = 0L
            var n = 0
            var nRaw = 0
            var nResolved = 0
            for (j in begin until end) {
                val at = 6*j
                if (rows[at+2] == 0L) continue
                val time = rows[at]
                val minute = rows[at+1]
                val glucose = rows[at+3]
                val raw = rows[at+4]
                val resolved = rows[at+5]
                if (rows[at+2] != 1L || time !in 0L..0xffffffffL ||
                    minute !in (id-7).toLong()..(id+7).toLong() ||
                    glucose !in 1L..65535L || raw !in 0L..Int.MAX_VALUE.toLong() ||
                    resolved !in -1L..65535L) return null
                timeSum += time
                glucoseSum += glucose
                if (raw > 0) { rawSum += raw; nRaw++ }
                if (resolved >= 0) { resolvedSum += resolved; nResolved++ }
                n++
            }
            if (n == 0 || (nResolved != 0 && nResolved != n)) return null
            fun rounded(sum: Long, divisor: Int) = (sum + divisor / 2) / divisor
            result[4*i] = timeSum / n
            result[4*i+1] = rounded(if (nResolved == n) resolvedSum else glucoseSum, n)
            result[4*i+2] = if (nRaw > 0) rounded(rawSum, nRaw) else 0
            result[4*i+3] = if (nResolved == n) 1 else 0
            previousEnd = end
        }
        if (result.isNotEmpty() && previousEnd != plan[0]) return null
        return result
    }

    /**
     * Plan publication after a successful HTTP response. All inputs are snapshots;
     * JNI owns the shared store and must recheck the observed fields before writing.
     * Kind 0: current cursor/date, next cursor, uploaded absolute slots.
     * Kind 1: scan id/offset/initialized/date/send-all, next id/offset, uploaded ids.
     * The result is the absolute current cursor or packed offset:u16/id:u16.
     */
    @JvmStatic
    fun planLibreViewPublication(kind: Int, expected: LongArray, observed: LongArray,
                                 proposed: LongArray, uploaded: IntArray): Long {
        if (!expected.contentEquals(observed)) return -1
        val u32 = 0L..0xffffffffL
        return when (kind) {
            0 -> {
                if (expected.size != 2 || proposed.size != 1 || expected.any { it !in u32 } ||
                    proposed[0] !in u32 || proposed[0] <= expected[0] || uploaded.isEmpty() ||
                    uploaded.any { it.toLong() < expected[0] || it.toLong() >= proposed[0] }) return -1
                if (uploaded.toSet().size != uploaded.size) return -1
                proposed[0]
            }
            1 -> {
                if (expected.size != 5 || proposed.size != 2 ||
                    expected[0] !in 0L..65535L || expected[1] !in -32768L..32767L ||
                    expected[2] !in 0L..1L || expected[3] !in u32 || expected[4] != 0L ||
                    proposed[0] !in expected[0]..65535L || proposed[1] !in -32768L..32767L) return -1
                var previous = expected[0]
                for (id in uploaded) {
                    if (id.toLong() <= previous || id.toLong() > proposed[0]) return -1
                    previous = id.toLong()
                }
                ((proposed[1] and 0xffffL) shl 16) or proposed[0]
            }
            else -> -1
        }
    }

    /** Acknowledge a successfully uploaded batch using the original minute/15
     * flag mapping. Validate the entire batch before touching the borrowed view.
     */
    @JvmStatic
    fun markLibreViewSent(minutes: IntArray, flags: java.nio.ByteBuffer): Boolean {
        if (flags.isReadOnly || flags.limit() != flags.capacity() ||
            minutes.any { it !in 0..65535 || it / 15 >= flags.capacity() }) return false
        for (minute in minutes) flags.put(minute / 15, 1)
        return true
    }

    /** Validate acknowledgement cursors together with the flag batch.
     * Zero in a proposed cursor means keep the existing cursor (legacy ABI).
     * Return both selected cursors packed as history:u16, poll:u16, or -1.
     * The caller stages the flag view and publishes it only after validation.
     */
    @JvmStatic
    fun planLibreViewAcknowledgement(minutes: IntArray, flags: java.nio.ByteBuffer,
                                     currentPoll: Int, currentHistory: Int,
                                     nextPoll: Int, nextHistory: Int): Long {
        if (flags.capacity() !in 1..65535 ||
            currentPoll !in 0..0x3fff || currentHistory !in 0..flags.capacity() ||
            nextPoll !in 0..0x3fff || nextHistory !in 0..flags.capacity() ||
            flags.isReadOnly || flags.limit() != flags.capacity()) return -1
        // Reject malformed persisted flags before acknowledging any row.
        for (i in 0 until flags.capacity()) {
            val flag = flags.get(i).toInt()
            if (flag !in 0..1) return -1
        }
        if (!markLibreViewSent(minutes, flags)) return -1
        val poll = if (nextPoll == 0) currentPoll else nextPoll
        val history = if (nextHistory == 0) currentHistory else nextHistory
        return (history.toLong() shl 16) or poll.toLong()
    }

    private data class Reading(val time: Long, val id: Long, val raw: Long, val resolved: Boolean)
    private data class Lanes(val auto: Long, val history: Long)

    fun export(packed: LongArray, start: Long, calibratedAt: Long, slope: Double, offset: Double,
               enabled: Boolean, laneOnly: Boolean): LongArray? {
        require(packed.size >= 3 && (packed.size - 3) % 4 == 0)
        val count = (packed.size - 3) / 4
        require((0..2).all { packed[it] in 0L..count.toLong() })
        require(packed[0] + packed[1] + packed[2] == count.toLong())
        var cursor = 3
        fun read(n: Int): List<Reading> = List(n) {
            val row = Reading(packed[cursor], packed[cursor + 1], packed[cursor + 2], packed[cursor + 3] != 0L)
            cursor += 4
            row
        }
        val history = read(packed[0].toInt())
        val scans = read(packed[1].toInt())
        val polls = read(packed[2].toInt())
        fun value(row: Reading): Long {
            if (!enabled || row.resolved) return row.raw
            val v = Libre2Gen1ReadingResult.calibrate(row.raw / 10.0, row.time.toUInt(),
                calibratedAt.toUInt(), slope, offset)
            return if (v.isNaN()) row.raw else (v * 10.0).toLong()
        }
        if (laneOnly) {
            val points = history.filter { it.time > start }
            if (points.isEmpty()) return null
            return LongArray(points.size * 2).also { result ->
                points.forEachIndexed { index, point ->
                    result[2 * index] = point.time
                    result[2 * index + 1] = value(point)
                }
            }
        }

        val streamIds = polls.mapTo(HashSet()) { it.id }
        val streamMinutes = polls.mapTo(HashSet()) { it.time / 60 }
        val streamTimes = polls.map { it.time }.sorted()
        fun covered(time: Long): Boolean {
            val found = streamTimes.binarySearch(time)
            if (found >= 0) return true
            val after = -found - 1
            return after > 0 && after < streamTimes.size &&
                streamTimes[after] - time <= 300 && time - streamTimes[after - 1] <= 300
        }

        val byId = HashMap<Long, Long>()
        val byMinute = HashMap<Long, Long>()
        val samples = TreeMap<Long, Lanes>()
        for (row in history) {
            val v = value(row)
            val minute = row.time / 60
            if (row.id in streamIds) byId[row.id] = v else byMinute[minute] = v
            if (row.time <= start || row.id in streamIds || minute in streamMinutes) continue
            samples[row.time] = Lanes(if (covered(row.time)) 0 else v, v)
        }
        for (row in scans) {
            if (row.time <= start) continue
            val minute = row.time / 60 * 60
            var raw = 0L
            val iterator = samples.subMap(minute, true, minute + 60, false).entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.value.history > 0) {
                    raw = entry.value.history
                    iterator.remove()
                }
            }
            samples[row.time] = Lanes(value(row), raw)
        }
        for (row in polls) {
            if (row.time <= start) continue
            // A stream reading wins exact timestamp collisions; sensor id has
            // priority over the clock-minute match, as in the shared C++ path.
            samples[row.time] = Lanes(value(row), byId[row.id] ?: byMinute[row.time / 60] ?: 0L)
        }
        if (samples.isEmpty()) return null
        return LongArray(samples.size * 3).also { result ->
            var index = 0
            for ((time, lanes) in samples) {
                result[index++] = time
                result[index++] = lanes.auto
                result[index++] = lanes.history
            }
        }
    }
}
