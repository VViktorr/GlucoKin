package tk.glucodata.drivers.libre2

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Selects and serializes the NFC points that can fill or refresh history slots. */
internal object Libre2Gen1ScanHistory {
    const val HISTORY_START_MESSAGE_WORDS = 28

    /** Preserve the two legacy start-index transitions and their distinct notification rules. */
    fun planHistoryStart(words: ShortArray) {
        val first = dword(words, 0)
        val previousEnd = dword(words, 2)
        val previousStart = dword(words, 4)
        val lowered = minOf(first, previousStart)
        val next = if (first >= previousEnd && lowered <= 0) first else lowered
        words[6] = next.toShort()
        words[7] = (next ushr 16).toShort()
        words[8] = if (next != lowered) 1 else 0
        words[9] = 1
    }

    const val SCAN_LAYOUT_MESSAGE_WORDS = 80

    /** Plan all history positions and the initial cursor transition together.
     * The shared native writer still holds its lock while applying the plan.
     */
    fun planScanLayout(words: ShortArray) {
        words[79] = 0
        val positions = words.copyOf(POSITION_MESSAGE_WORDS)
        planPositions(positions)
        if (positions[3].toInt() != 1) return
        val start = ShortArray(HISTORY_START_MESSAGE_WORDS)
        positions.copyInto(start, 0, 4, 6)
        words.copyInto(start, 2, 68, 72)
        planHistoryStart(start)
        positions.copyInto(words, 0, 0, POSITION_MESSAGE_WORDS)
        start.copyInto(words, 72, 6, 9)
        words[79] = 1
    }

    const val POSITION_MESSAGE_WORDS = 68

    /** Round NFC history minutes to their database slots, without floating-point arithmetic. */
    fun planPositions(words: ShortArray) {
        val count = word(words, 0)
        val interval = dword(words, 1)
        words[3] = 0
        if (count !in 1..32 || interval <= 0) return
        for (i in 0 until count) {
            val slot = 4 + 2 * i
            val id = dword(words, slot)
            if (id !in 0..65535) return
            val position = (2L * id + interval) / (2L * interval)
            words[slot] = position.toShort()
            words[slot + 1] = (position ushr 16).toShort()
        }
        words[3] = 1
    }

    const val MESSAGE_WORDS = 269
    const val BATCH_FIRST_WORD = 266
    const val BATCH_LAST_WORD = 267
    const val BATCH_COUNT_WORD = 268
    const val RAW_INPUT_MESSAGE_WORDS = MESSAGE_WORDS + 1

    /** Gen1 supplies the raw FRAM history directly; the store supplies only slot metadata. */
    fun applyRawInput(words: ShortArray, rawHistory: ShortArray?) {
        words[MESSAGE_WORDS] = 0
        words[9] = 0
        val count = word(words, 0)
        if (rawHistory?.size != 32 || count !in 1..32) return
        for (i in 0 until count) words[10 + 8 * i + 5] = rawHistory[i]
        apply(words)
        words[MESSAGE_WORDS] = 1
    }

    fun apply(words: ShortArray) {
        words[9] = 0
        val count = word(words, 0)
        val first = word(words, 1)
        val previousEnd = word(words, 2)
        val maximum = word(words, 3)
        if (count !in 1..32 || maximum == 0 || previousEnd > maximum) return
        val currentId = dword(words, 4)
        val now = dword(words, 6)
        var last = maxOf(first, previousEnd) - 1
        var batchFirst = 0xffff
        var batchLast = 0
        var batchCount = 0
        val written = IntArray(count) { -1 }
        for (i in 0 until count) {
            val slot = 10 + 8 * i
            val id = word(words, slot)
            val position = word(words, slot + 1)
            val quality = word(words, slot + 2)
            val value = word(words, slot + 3)
            val previous = word(words, slot + 4)
            val raw = words[slot + 5]
            val flags = word(words, slot + 6)
            words[slot] = 0
            if (position >= maximum) continue
            if (quality == 0) last = maxOf(last, position)
            if (quality != 0 || value !in 39..501) continue
            if (previous == 2 || (position < previousEnd && (previous == 1 || position in written))) continue

            val timestamp = now - (currentId - id) * 60
            batchFirst = minOf(batchFirst, position)
            batchLast = maxOf(batchLast, position)
            batchCount++
            words[slot] = 1
            words[slot + 2] = timestamp.toShort()
            words[slot + 3] = (timestamp ushr 16).toShort()
            words[slot + 4] = id.toShort()
            words[slot + 5] = raw
            words[slot + 6] = (10 * value).toShort()
            words[slot + 7] = (flags and 0xbfff).toShort()
            val unixSeconds = timestamp.toLong() and 0xffffffffL
            if (unixSeconds in 1598911201L..2145909599L) written[i] = position
        }
        words[8] = (last + 1).coerceIn(previousEnd, maximum).toShort()
        words[BATCH_FIRST_WORD] = batchFirst.toShort()
        words[BATCH_LAST_WORD] = batchLast.toShort()
        words[BATCH_COUNT_WORD] = batchCount.toShort()
        words[9] = 1
    }

    const val HISTORY_BATCH_WORDS = 228

    /** Validate every destination before writing the batch under the native history lock.
     * A conflicting row or duplicate below the previous end requests the sequential fallback.
     * The buffer contains only the bounded range of mapped history slots.
     */
    fun writeHistoryBatch(words: ShortArray, destination: ByteBuffer): Boolean {
        if (words.size != HISTORY_BATCH_WORDS || destination.isReadOnly) return false
        val count = word(words, 0)
        val previousEnd = word(words, 1)
        val stride = word(words, 2)
        val first = word(words, 3)
        if (count !in 1..32 || stride < 12 || destination.limit() != destination.capacity() ||
            destination.capacity() % stride != 0) return false
        val slots = destination.capacity() / stride
        val data = destination.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val seen = HashSet<Int>(count)
        for (i in 0 until count) {
            val row = 4 + 7 * i
            val position = word(words, row)
            val index = position - first
            if (index !in 0 until slots) return false
            if (!seen.add(position) && position < previousEnd) return false
            val offset = index * stride
            val oldTime = data.getInt(offset).toLong() and 0xffffffffL
            val oldValue = data.getShort(offset + 8).toInt() and 0xffff
            val oldFlags = data.getShort(offset + 10).toInt() and 0xffff
            val valid = oldTime in 1598911201L..2145909599L && oldValue in 381..5019
            if (valid && (oldFlags and 0x4000 != 0 || position < previousEnd)) return false
        }
        for (i in 0 until count) {
            val row = 4 + 7 * i
            val offset = (word(words, row) - first) * stride
            for (j in 0 until 6) data.putShort(offset + 2 * j, words[row + 1 + j])
        }
        return true
    }

    /** Resolves conflicts against the current mapped rows in their original order.
     * Return a bit per committed candidate, or -1 if the whole view is invalid.
     * Validate every address before writing anything. A duplicate below the old
     * end is skipped only if the previous write really created a valid record.
     */
    fun writeHistoryResolved(words: ShortArray, destination: ByteBuffer): Long {
        if (words.size != HISTORY_BATCH_WORDS || destination.isReadOnly) return -1
        val count = word(words, 0)
        val previousEnd = word(words, 1)
        val stride = word(words, 2)
        val first = word(words, 3)
        if (count !in 1..32 || stride < 12 || destination.limit() != destination.capacity() ||
            destination.capacity() % stride != 0) return -1
        val slots = destination.capacity() / stride
        val offsets = IntArray(count)
        for (i in 0 until count) {
            val row = 4 + 7 * i
            val index = word(words, row) - first
            if (index !in 0 until slots) return -1
            offsets[i] = index * stride
        }
        val data = destination.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        var committed = 0L
        for (i in 0 until count) {
            val row = 4 + 7 * i
            val position = word(words, row)
            val offset = offsets[i]
            val time = data.getInt(offset).toUInt().toLong()
            val value = data.getShort(offset + 8).toInt() and 0xffff
            val flags = data.getShort(offset + 10).toInt() and 0xffff
            val valid = time in 1598911201L..2145909599L && value in 381..5019
            if (valid && (flags and 0x4000 != 0 || position < previousEnd)) continue
            for (j in 0 until 6) data.putShort(offset + 2 * j, words[row + 1 + j])
            committed = committed or (1L shl i)
        }
        return committed
    }

    const val SCAN_START_CURSOR_WORDS = 6

    fun commitScanStart(words: ShortArray, destination: ByteBuffer): Boolean {
        if (words.size != SCAN_START_CURSOR_WORDS || destination.isReadOnly ||
            destination.capacity() != Int.SIZE_BYTES || destination.limit() != destination.capacity()) return false
        val expected = dword(words, 0)
        val target = dword(words, 2)
        val maximum = dword(words, 4)
        if (target !in 0 until maximum) return false
        val cursor = destination.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        if (cursor.getInt(0) != expected) return false
        cursor.putInt(0, target)
        return true
    }

    const val SCAN_END_CURSOR_WORDS = 4

    fun advanceScanEnd(words: ShortArray, destination: ByteBuffer): Boolean {
        if (words.size != SCAN_END_CURSOR_WORDS || destination.isReadOnly ||
            destination.capacity() != Int.SIZE_BYTES || destination.limit() != destination.capacity()) return false
        val target = dword(words, 0)
        val maximum = dword(words, 2)
        if (maximum <= 0 || target !in 0..maximum) return false
        val cursor = destination.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val current = cursor.getInt(0)
        if (current !in target..maximum) cursor.putInt(0, target)
        return true
    }

    const val REWIND_CURSORS_WORDS = 5

    /** Rewind shared sync cursors in place, never advancing a cursor that is already earlier.
     * A native view covers exactly count cursor fields separated by the ABI's stride.
     * No other fields (including Clone flags) are modified.
     */
    fun rewindCursors(words: ShortArray, destination: ByteBuffer): Boolean {
        if (words.size != REWIND_CURSORS_WORDS || destination.isReadOnly ||
            destination.limit() != destination.capacity()) return false
        val count = word(words, 0)
        val stride = word(words, 1)
        val width = word(words, 2)
        val target = dword(words, 3).toUInt().toLong()
        if (count == 0 || (width != 2 && width != 4) || stride < width ||
            (width == 2 && target > 0xffffL)) return false
        val size = (count.toLong() - 1) * stride + width
        if (size != destination.capacity().toLong()) return false
        val data = destination.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until count) {
            val offset = i * stride
            if (width == 2) {
                val current = data.getShort(offset).toInt() and 0xffff
                if (current.toLong() > target) data.putShort(offset, target.toShort())
            } else {
                val current = data.getInt(offset).toUInt().toLong()
                if (current > target) data.putInt(offset, target.toInt())
            }
        }
        return true
    }

    const val SYNC_COMMIT_WORDS = 48

    /** Commit scan history and its Clone/LibreView rewind in one borrowed view.
     * The caller holds the shared history write lock. Validate every field and
     * committed slot before changing the view; never advance a peer cursor.
     */
    fun commitScanSynchronization(words: ShortArray, destination: ByteBuffer): Boolean {
        if (words.size != SYNC_COMMIT_WORDS || destination.isReadOnly ||
            destination.limit() != destination.capacity()) return false
        val endAt = word(words, 0)
        val streamEndAt = word(words, 1)
        val streamStartAt = word(words, 2)
        val pendingAt = word(words, 3)
        val peerAt = word(words, 4)
        val peers = word(words, 5)
        val stride = word(words, 6)
        val count = word(words, 7)
        val end = dword(words, 8)
        val maximum = dword(words, 10)
        val size = destination.capacity()
        if (maximum !in 1..65535 || end !in 0..maximum || count > 32 ||
            (peers > 0 && stride < Int.SIZE_BYTES)) return false
        val fields = mutableListOf(endAt to 4, streamEndAt to 2, streamStartAt to 2, pendingAt to 2)
        if (peers > 0) {
            val last = peerAt.toLong() + (peers.toLong() - 1) * stride + Int.SIZE_BYTES
            if (last > size) return false
            for (i in 0 until peers) fields.add(peerAt + i * stride to 4)
        }
        val ordered = fields.sortedBy { it.first }
        if (ordered.any { (at, width) -> at > size - width } ||
            ordered.zipWithNext().any { (a, b) -> a.first + a.second > b.first }) return false

        var oldest = -1
        for (i in 0 until count) {
            val position = word(words, 12 + i)
            if (position >= maximum) return false
            if (oldest < 0 || position < oldest) oldest = position
        }
        val data = destination.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val currentEnd = data.getInt(endAt)
        if (oldest >= 0 && data.getShort(streamEndAt).toInt() != 0) {
            val target = oldest.toUInt()
            for (i in 0 until peers) {
                val at = peerAt + i * stride
                if (data.getInt(at).toUInt() > target) data.putInt(at, oldest)
            }
            val streamStart = data.getShort(streamStartAt).toInt() and 0xffff
            val pending = data.getShort(pendingAt).toInt() and 0xffff
            val rewind = maxOf(oldest, streamStart)
            if (pending > rewind) data.putShort(pendingAt, rewind.toShort())
        }
        // Publish the scan-end cursor after the peer rewind has been applied.
        if (currentEnd !in end..maximum) data.putInt(endAt, end)
        return true
    }

    const val SCAN_COMMIT_MESSAGE_WORDS = 84

    /** Plan synchronization from the rows actually committed under the native history lock.
     * Each position is an unsigned 16-bit index; no uncommitted candidate may rewind a cursor.
     */
    fun planScanCommit(words: ShortArray) {
        if (words.size != SCAN_COMMIT_MESSAGE_WORDS) return
        words.fill(0, 38, 43)
        val count = word(words, 5)
        if (count > 32) return
        var firstChanged = -1
        for (i in 0 until count) {
            val position = word(words, 6 + i)
            if (firstChanged == -1 || position < firstChanged) firstChanged = position
        }
        val hasBleHistory = word(words, 2) != 0
        val streamStart = word(words, 3)
        words[38] = firstChanged.toShort()
        words[39] = (firstChanged ushr 16).toShort()
        val rewind = firstChanged >= 0 && hasBleHistory
        words[40] = if (rewind) 1 else 0
        words[41] = if (rewind) maxOf(firstChanged, streamStart).toShort() else 0
        words[42] = 1
    }

    const val SYNC_MESSAGE_WORDS = 18

    /** Uses the oldest row actually written, after native storage rechecks BLE precedence. */
    fun planSync(words: ShortArray) {
        val firstChanged = words[0].toInt()
        val hasBleHistory = word(words, 1) != 0
        val streamStart = word(words, 2)
        val pendingLibreview = word(words, 3)
        words[4] = 0
        words[5] = words[3]
        if (firstChanged == -1 || !hasBleHistory) return
        val changedPosition = word(words, 0)
        words[4] = 1
        words[5] = minOf(pendingLibreview, maxOf(changedPosition, streamStart)).toShort()
    }

    private fun word(words: ShortArray, index: Int): Int = words[index].toInt() and 0xffff
    private fun dword(words: ShortArray, index: Int): Int = word(words, index) or (word(words, index + 1) shl 16)
}
