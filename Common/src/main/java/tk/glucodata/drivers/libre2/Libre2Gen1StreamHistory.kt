package tk.glucodata.drivers.libre2

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Plans the completed BLE history point before the shared sensor store is updated. */
internal object Libre2Gen1StreamHistory {
    const val HISTORY_BASELINE_WORDS = 3

    fun initializeHistoryBaseline(words: ShortArray, destination: ByteBuffer): Boolean {
        if (words.size != HISTORY_BASELINE_WORDS || destination.isReadOnly ||
            destination.capacity() != Short.SIZE_BYTES || destination.limit() != destination.capacity() ||
            words[2].toInt() !in 0..1) return false
        val end = dword(words, 0).toUInt()
        if (end > 0xffffu) return false
        val cursor = destination.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        if (words[2].toInt() == 1 || cursor.getShort(0).toInt() == 0) {
            cursor.putShort(0, maxOf(end.toInt(), 1).toShort())
        }
        return true
    }

    const val BLE_STATE_MESSAGE_WORDS = 13

    /** Selects whether to reuse state, try one checkpoint reload, or wait for a scan. */
    fun planBleState(words: ShortArray) {
        if (words.size != BLE_STATE_MESSAGE_WORDS) return
        val usable = words[0].toInt() != 0
        val reloaded = words[1].toInt() != 0
        val wearMinutes = words[2].toInt() and 0xffff
        words[3] = when {
            usable -> 0
            reloaded -> 2
            else -> 1
        }
        words[4] = if (usable && wearMinutes < 7 * 24 * 60) 1 else 0
        words[5] = 1
    }

    const val FRAME_SAVE_MESSAGE_WORDS = 17

    /** Selects how the shared sensor store handles a decoded BLE frame. */
    fun planFrameSave(words: ShortArray) {
        if (words.size != FRAME_SAVE_MESSAGE_WORDS) return
        val glucose = words[0].toInt() and 0xffff
        val quality = words[1].toInt() and 0xffff
        val now = dword(words, 2).toUInt()
        val warmupEnd = dword(words, 4).toUInt() + dword(words, 6).toUInt()
        val minute = words[8].toInt() and 0xffff
        val warmupMinutes = words[9].toInt() and 0xffff
        val wearMinutes = words[10].toInt() and 0xffff
        val saveHistory = words[11].toInt() != 0
        val hasValue = glucose != 0 && quality == 0

        words[12] = if (hasValue) 1 else 0
        words[13] = if (!hasValue && now >= warmupEnd) 1 else 0
        words[14] = if (!saveHistory) 0 else if (hasValue) 1 else 2
        words[15] = when {
            minute < warmupMinutes -> 0
            minute > wearMinutes -> 2
            else -> 1
        }
        words[16] = 1
    }

    const val FRAME_COMPLETION_WORDS = 19

    private const val RETAIN_STATE = 1
    private const val WAKE_BACKUP = 2
    private const val CHECKPOINT = 4
    private const val PUBLISH = 8

    /** Plans completion after the shared store accepts, rejects or deduplicates a BLE frame. */
    fun planFrameCompletion(words: ShortArray) {
        if (words.size != FRAME_COMPLETION_WORDS) return
        // Never allow an invalid outcome to reuse a previous successful plan.
        words.fill(0, 2, 5)
        val outcome = words[0].toInt()
        words[2] = when (outcome) {
            0, 1 -> 0
            2 -> (RETAIN_STATE or WAKE_BACKUP).toShort()
            3 -> {
                val effects = RETAIN_STATE or PUBLISH
                (if (words[1].toInt() != 0) effects or CHECKPOINT else effects).toShort()
            }
            else -> return
        }
        words[3] = if (outcome == 1) 1 else 0
        words[4] = 1
    }

    const val HISTORY_CURSOR_WORDS = 7

    /** Publish only after the history slot has been written under the store lock.
     * The start field can be initialized once; the end field is advanced last.
     */
    fun commitHistoryCursors(words: ShortArray, destination: ByteBuffer): Boolean {
        if (words.size != HISTORY_CURSOR_WORDS || destination.isReadOnly ||
            destination.limit() != destination.capacity()) return false
        val startAt = words[0].toInt() and 0xffff
        val endAt = words[1].toInt() and 0xffff
        val expectedEnd = words[2].toInt() and 0xffff
        val nextEnd = words[3].toInt() and 0xffff
        val position = dword(words, 4)
        val initialize = words[6].toInt()
        val size = destination.capacity()
        if (startAt > size - 4 || endAt > size - 2 ||
            (startAt < endAt + 2 && endAt < startAt + 4) ||
            position !in 0..65534 || nextEnd != position + 1 ||
            nextEnd <= expectedEnd || initialize !in 0..1) return false
        val data = destination.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        if ((data.getShort(endAt).toInt() and 0xffff) != expectedEnd) return false
        if (initialize == 1 && data.getInt(startAt) == 0) data.putInt(startAt, position)
        data.putShort(endAt, nextEnd.toShort())
        return true
    }

    const val APPEND_METADATA_WORDS = 9
    const val BOUNDED_APPEND_METADATA_WORDS = 11

    /** Plan a metadata publication before any new record bytes become visible.
     * The last two words carry the minimum mapped capacity of all parallel
     * files. The native store supplies the physical bounds and owns copying.
     */
    fun planBoundedAppendMetadata(words: ShortArray, destination: ByteBuffer): Boolean {
        if (words.size != BOUNDED_APPEND_METADATA_WORDS) return false
        val expected = dword(words, 3).toUInt()
        val capacity = dword(words, 9).toUInt()
        if (expected >= capacity) return false
        return commitAppendMetadata(words.copyOf(APPEND_METADATA_WORDS), destination)
    }

    /** The record is already written. Validate the entire metadata view before
     * touching it and publish the count last; padding and unrelated fields stay intact.
     */
    fun commitAppendMetadata(words: ShortArray, destination: ByteBuffer): Boolean {
        if (words.size != APPEND_METADATA_WORDS || destination.isReadOnly ||
            destination.limit() != destination.capacity()) return false
        val countOffset = words[0].toInt() and 0xffff
        val valueOffset = words[1].toInt() and 0xffff
        val width = words[2].toInt()
        val expected = dword(words, 3).toUInt()
        val size = destination.capacity()
        if (countOffset > size - 4 || expected == UInt.MAX_VALUE) return false
        if (width != 0 && (width != 4 && width != 8 || valueOffset > size - width ||
                (countOffset < valueOffset + width && valueOffset < countOffset + 4))) return false
        val data = destination.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        if (data.getInt(countOffset).toUInt() != expected) return false
        for (i in 0 until width / 2) data.putShort(valueOffset + 2 * i, words[5 + i])
        data.putInt(countOffset, (expected + 1u).toInt())
        return true
    }

    const val POLL_RECORD_MESSAGE_WORDS = 44

    /** Plan a BLE append and serialize its existing 20-byte database record.
     * The shared native writer checks capacity and publishes the index after writing.
     */
    fun planPollRecord(words: ShortArray) {
        if (words.size != POLL_RECORD_MESSAGE_WORDS) return
        words[34] = 0
        if (words[22].toInt() != 0) {
            planPollSave(words)
        } else {
            words[14] = 1
            words[15] = 1
        }
        if (words[15].toInt() != 0) {
            words.copyInto(words, 24, 4, 6) // timestamp
            words.copyInto(words, 26, 0, 2) // sensor minute
            words.copyInto(words, 28, 16, 22) // glucose, trend, raw rate bits
        }
        words[34] = 1
    }

    const val POLL_SAVE_MESSAGE_WORDS = 16

    fun planPollSave(words: ShortArray) {
        // Also called with the enclosing poll-record message.
        if (words.size != POLL_SAVE_MESSAGE_WORDS && words.size != POLL_RECORD_MESSAGE_WORDS) return
        val id = dword(words, 0)
        val previousId = dword(words, 2)
        val now = dword(words, 4).toUInt().toLong()
        val previousTime = dword(words, 6).toUInt().toLong()
        val previousInterval = Double.fromBits(
            dword(words, 8).toUInt().toLong() or (dword(words, 10).toLong() shl 32),
        )
        words[14] = 1
        val gap = id - previousId
        if (gap <= 0) {
            words[15] = 0
            return
        }
        words[15] = 1
        val predicted = (previousTime + gap * previousInterval).toLong()
        if ((now - predicted).toInt() > 180) return
        val observed = (now - previousTime).toDouble() / gap
        val updated = (0.9 * previousInterval + (1.0 - 0.9) * observed).toRawBits()
        for (i in 0 until 4) words[8 + i] = (updated ushr (16 * i)).toShort()
        words[15] = 2
    }

    fun apply(words: ShortArray) {
        if (words.size != 14) return
        val id = dword(words, 0)
        val quality = dword(words, 2)
        val glucose = dword(words, 4)
        val currentId = dword(words, 6)
        val interval = words[8].toInt()
        val end = words[9].toInt() and 0xffff
        val limit = words[10].toInt() and 0xffff
        val now = dword(words, 11)
        val initializeStart = words[13].toInt() != 0
        words[0] = 0
        if (interval <= 0 || id % 15 != 0 || quality != 0 || glucose !in 39..501) return
        val position = id / interval
        if (position < end || position >= limit || id % interval >= interval / 2 + interval % 2) return

        val timestamp = now - (currentId - id) * 60
        words[0] = 1
        words[1] = position.toShort()
        words[2] = (10 * glucose).toShort()
        words[3] = timestamp.toShort()
        words[4] = (timestamp ushr 16).toShort()
        words[5] = (position + 1).toShort()
        // On-disk history slot: timestamp, minute, raw glucose, calibrated glucose and flags.
        words[6] = timestamp.toShort()
        words[7] = (timestamp ushr 16).toShort()
        words[8] = id.toShort()
        words[9] = 0
        words[10] = (10 * glucose).toShort()
        words[11] = 0x4000
        words[12] = if (initializeStart) 1 else 0
    }

    private fun dword(words: ShortArray, offset: Int): Int =
        (words[offset].toInt() and 0xffff) or (words[offset + 1].toInt() shl 16)
}
