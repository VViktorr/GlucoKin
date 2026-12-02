package tk.glucodata.drivers.libre2

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Chooses when Gen1 should use, create or rebuild its sensor record. */
internal object Libre2Gen1RecordLifecycle {
    private const val SAVED = 0
    private const val RECORD_CHANGED = 1

    enum class StreamingResult { UNSUPPORTED, RECORD_UNAVAILABLE, COMMAND_FAILED, RECORD_NOT_SAVED, ENABLED }

    // The on-air activation stamp is only precise to one second. Serialize the complete
    // reservation, NFC command and completion so two scans cannot share a rollback slot.
    @Synchronized
    fun enableStreaming(
        uid: ByteArray,
        patch: ByteArray,
        timestamp: () -> Long,
        prepare: (serial: String, enabledAt: Long, wearMinutes: Int, create: Boolean) -> Int,
        exchange: (ByteArray) -> ByteArray?,
        finish: (serial: String, enabledAt: Long, enabled: Boolean, address: String?) -> Boolean,
        rollback: (serial: String, enabledAt: Long) -> Unit,
        storeAddress: () -> Boolean,
    ): StreamingResult {
        val serial = sensorSerial(uid, patch) ?: return StreamingResult.UNSUPPORTED
        val enabledAt = timestamp()
        if (!prepareStreaming(uid, patch, enabledAt) { _, wear, create ->
                prepare(serial, enabledAt, wear, create)
            }) {
            // Best-effort cleanup; the prepare failure remains authoritative.
            @Suppress("UNUSED_VARIABLE")
            val cleanupSucceeded = finish(serial, enabledAt, false, null)
            return StreamingResult.RECORD_UNAVAILABLE
        }

        val payload = Libre2Gen1Crypto.enableStreamingPayload(uid, patch, Libre2Gen1Crypto.protocolSeconds(enabledAt))
        val reply = payload?.let(exchange)
        val address = reply?.let(::bluetoothAddress)
        if (address == null) {
            rollback(serial, enabledAt)
            return StreamingResult.COMMAND_FAILED
        }
        return if (finish(serial, enabledAt, true, if (storeAddress()) address else null)) {
            StreamingResult.ENABLED
        } else {
            StreamingResult.RECORD_NOT_SAVED
        }
    }

    fun prepareStreaming(
        uid: ByteArray,
        patch: ByteArray,
        enabledAt: Long,
        prepare: (serial: String, wearMinutes: Int, create: Boolean) -> Int,
    ): Boolean {
        if (enabledAt !in 0L..0xffffffffL) return false
        val serial = sensorSerial(uid, patch) ?: return false
        val wearMinutes = nominalWearMinutes(patch[2].toInt() and 0xff) ?: return false

        return when (prepare(serial, wearMinutes, false)) {
            SAVED -> true
            RECORD_CHANGED -> when (prepare(serial, wearMinutes, true)) {
                SAVED -> true
                RECORD_CHANGED -> prepare(serial, wearMinutes, false) == SAVED
                else -> false
            }
            else -> false
        }
    }

    /** Public compatibility API: only complete Gen1 patch records may request
     * an activation command. Keep this policy alongside the managed profile.
     */
    @JvmStatic
    fun activationCommand(patch: ByteArray): Byte =
        if (patch.size == 6 && securityGeneration(patch) == 1) 0xa1.toByte() else 0

    @JvmStatic
    fun activationPayload(uid: ByteArray, patch: ByteArray): ByteArray? =
        if (uid.size == 8 && patch.size == 6 && securityGeneration(patch) == 1)
            Libre2Gen1Crypto.activationPayload(uid) else null

    @JvmStatic
    fun supportsBluetooth(patch: ByteArray): Boolean =
        patch.size == 6 && securityGeneration(patch) == 1

    @JvmStatic
    fun securityGeneration(patch: ByteArray): Int {
        val type = patch.getOrNull(2)?.toInt()?.and(0xff) ?: return 0
        return when {
            isGen1Type(type) -> 1
            type in 0x39..0x3f || type in 0x74..0x7f -> 2
            else -> 0
        }
    }

    private fun isGen1Type(type: Int): Boolean = type in 0x30..0x38 || type in 0x70..0x73

    fun nominalWearMinutes(type: Int): Int? {
        if (!isGen1Type(type)) return null
        val days = when (type) {
            0x31, 0x36, 0x71 -> 15
            0x32, 0x37, 0x72 -> 21
            0x33 -> 30
            0x34, 0x38 -> 10
            else -> 14
        }
        return days * 24 * 60
    }

    const val PATCH_TIMING_MESSAGE_WORDS = 32

    /** Supplies the same Gen1 timing profile to NFC registration and BLE metadata repair. */
    fun planPatchTiming(words: ShortArray) {
        if (words.size != PATCH_TIMING_MESSAGE_WORDS) return
        words.fill(0, 1, 5)
        val wear = nominalWearMinutes(words[0].toInt() and 0xffff) ?: return
        words[1] = 60
        words[2] = wear.toShort()
        words[4] = 1 // Every supported Gen1 patch has a BLE streaming capability.
        words[3] = 1
    }

    const val SCAN_IDENTITY_MESSAGE_WORDS = 34

    /** NFC and BLE must use exactly the same persistent sensor directory name. */
    fun planScanIdentity(words: ShortArray) {
        if (words.size != SCAN_IDENTITY_MESSAGE_WORDS) return
        words.fill(0, 9, 26)
        if ((0..7).any { (words[it].toInt() and 0xffff) > 255 }) return
        val type = words[8].toInt() and 0xffff
        if (!isGen1Type(type)) return
        val uid = ByteArray(8) { words[it].toByte() }
        val name = serial(uid, type ushr 4)
        for (i in name.indices) words[9 + i] = name[i].code.toShort()
        words[25] = 1
    }

    fun sensorSerial(uid: ByteArray, patch: ByteArray): String? {
        if (uid.size != 8 || patch.size != 6) return null
        val type = patch[2].toInt() and 0xff
        if (!isGen1Type(type)) return null
        return serial(uid, type ushr 4)
    }

    // Wear estimates and diagnostics use the public serial without the database prefix.
    @JvmStatic
    fun shortSensorSerial(uid: ByteArray, patch: ByteArray): String? = sensorSerial(uid, patch)?.substring(5)

    fun bluetoothAddress(bytes: ByteArray): String? {
        if (bytes.size != 6) return null
        val hex = "0123456789ABCDEF"
        return buildString(17) {
            for (index in bytes.lastIndex downTo 0) {
                if (index != bytes.lastIndex) append(':')
                val byte = bytes[index].toInt() and 0xff
                append(hex[byte ushr 4])
                append(hex[byte and 15])
            }
        }
    }

    private fun serial(uid: ByteArray, family: Int): String {
        val hex = "0123456789ABCDEF"
        val alphabet = "0123456789ACDEFGHJKLMNPQRTUVWXYZ"
        var bits = 0L
        for (i in 5 downTo 0) bits = (bits shl 8) or (uid[i].toLong() and 0xff)
        bits = bits shl 2
        return buildString(16) {
            for (i in 7 downTo 6) {
                val byte = uid[i].toInt() and 0xff
                append(hex[byte ushr 4])
                append(hex[byte and 15])
            }
            append('-')
            append(alphabet[family])
            for (shift in 45 downTo 0 step 5) append(alphabet[((bits ushr shift) and 31).toInt()])
        }
    }

    const val ROSTER_RECORD_WORDS = 18

    /** Initialize the fixed prefix of a Gen1 sensors.dat record. The native
     * store supplies its bounded view and owns the linked-list fields and flags.
     */
    fun writeRosterRecord(words: ShortArray, destination: ByteBuffer): Boolean {
        if (words.size != ROSTER_RECORD_WORDS || destination.isReadOnly ||
            destination.capacity() !in 26..27 || destination.limit() != destination.capacity()) return false
        val name = words.copyOfRange(2, 18)
        if (name.any { it.toInt() !in 0..127 }) return false
        val serial = name.map { it.toInt().toChar() }.joinToString("")
        if (!serial.matches(Regex("[0-9A-F]{4}-[37][0-9ACDEFGHJKLMNPQRTUVWXYZ]{10}"))) return false
        val data = destination.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        data.putInt(0, timestamp(words, 0).toInt())
        data.putInt(4, 0)
        name.forEachIndexed { index, char -> data.put(8 + index, char.toByte()) }
        data.put(24, 0)
        data.put(25, 1)
        if (data.capacity() == 27) data.put(26, 0) // finished and initialized flags
        return true
    }

    const val ROSTER_LINK_WORDS = 12

    /** Insert the new Gen1 slot in the shared chronological roster.
     * The native store supplies a bounded array of 32-byte sensor records.
     * Validate the entire insertion path before changing any link.
     */
    fun linkRosterRecord(words: ShortArray, destination: ByteBuffer): Boolean {
        if (words.size != ROSTER_LINK_WORDS || destination.isReadOnly ||
            destination.limit() != destination.capacity()) return false
        val index = words[0].toInt() and 0xffff
        val suppliedTail = words[1].toInt() and 0xffff
        val discoverTail = when (words[2].toInt()) {
            0 -> false // Explicit tail retained for reference fixtures.
            1 -> true
            else -> return false
        }
        val stride = 32
        val sentinel = 0xffff
        if (index == sentinel || destination.capacity() != (index + 1) * stride) return false
        val data = destination.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        fun start(i: Int) = data.getInt(i * stride).toUInt()
        fun next(i: Int) = data.getShort(i * stride + 28).toInt() and 0xffff
        fun previous(i: Int) = data.getShort(i * stride + 30).toInt() and 0xffff
        fun putNext(i: Int, v: Int) = data.putShort(i * stride + 28, v.toShort())
        fun putPrevious(i: Int, v: Int) = data.putShort(i * stride + 30, v.toShort())
        // The native Gen1 caller supplies the staged roster and the insertion
        // index only. Follow the old bounded forward traversal from the last
        // allocated slot, which need not be the chronological tail.
        if (discoverTail && suppliedTail != sentinel) return false
        val tail = if (discoverTail && index > 0) {
            var current = index - 1
            var visited = 0
            while (next(current) != sentinel) {
                val following = next(current)
                if (following !in 0 until index || ++visited >= index) return false
                current = following
            }
            current
        } else suppliedTail
        if (index == 0) {
            if (tail != sentinel) return false
            putNext(index, sentinel)
            putPrevious(index, sentinel)
            return true
        }
        if (tail !in 0 until index || next(tail) != sentinel) return false
        var before = sentinel
        var after = tail
        var current = tail
        var expectedNext = sentinel
        var visited = 0
        // Check the entire old chain, not just the suffix needed for insertion.
        // This rejects cycles, disconnected slots and nonchronological links.
        while (current != sentinel) {
            if (current !in 0 until index || ++visited > index || next(current) != expectedNext ||
                (expectedNext != sentinel && start(current) > start(expectedNext))) return false
            if (before == sentinel && start(current) <= start(index)) {
                before = current
                after = expectedNext
            }
            expectedNext = current
            current = previous(current)
        }
        if (visited != index) return false
        if (before == sentinel) after = expectedNext
        if (before != sentinel) putNext(before, index)
        if (after != sentinel) putPrevious(after, index)
        putPrevious(index, before)
        putNext(index, after)
        return true
    }

    const val ROSTER_METADATA_WORDS = 11

    fun planRosterMetadata(words: ShortArray) {
        if (words.size != ROSTER_METADATA_WORDS) return
        val wearMinutes = words[0].toInt() and 0xffff
        val historyEnd = (words[1].toInt() and 0xffff) or (words[2].toInt() shl 16)
        words[3] = Libre2Gen1Checkpoint.rosterHalfDays(wearMinutes).toShort()
        words[4] = maxOf(historyEnd, 1).toShort()
        words[5] = 1
        // Initial startup and the current record only initialize an unset cursor.
        // Enabling history globally re-baselines the active records.
        words[8] = when (words[6].toInt()) {
            1 -> if (words[7].toInt() == 0) 1 else 0
            2 -> 1
            else -> 0
        }
    }

    const val REGISTRATION_MESSAGE_WORDS = 22

    /** Policy for publishing a registered Gen1 sensor into the shared native roster. */
    fun planRegistration(words: ShortArray) {
        if (words.size != REGISTRATION_MESSAGE_WORDS) return
        val existing = words[0].toInt() != 0
        val streamingStatus = words[1].toInt()
        val historyEnabled = words[2].toInt() != 0
        val wear = words[3].toInt() and 0xffff
        val historyEnd = (words[4].toInt() and 0xffff) or (words[5].toInt() shl 16)
        words[6] = if (existing && streamingStatus == 1) 1 else 0
        words[7] = if (!existing && historyEnabled) 1 else 0
        words[8] = Libre2Gen1Checkpoint.rosterHalfDays(wear).toShort()
        words[9] = maxOf(historyEnd, 1).toShort()
        // The native activation API takes signed seconds from its algorithm epoch.
        val start = timestamp(words, 11).toInt()
        val day = activationDay(start.toLong())
        words[13] = day.toShort()
        words[14] = (day ushr 16).toShort()
        words[10] = 1
    }

    fun selectScanAction(words: ShortArray) {
        if (words.size != 4) return
        val hadState = words[0].toInt() != 0
        val knownStart = words[1].toInt() != 0
        words[2] = when {
            knownStart -> 1 // Use the saved record, rebuilding algorithm state if needed.
            !hadState -> 2 // Initialize the sensor from NFC.
            else -> 0 // Continue with the loaded state.
        }
        words[3] = 1
    }

    const val RECOVERY_MESSAGE_WORDS = 9

    fun selectNfcStateRecovery(words: ShortArray) {
        if (words.size != RECOVERY_MESSAGE_WORDS) return
        val empty = words[0].toInt() != 0
        val compatible = words[1].toInt() != 0
        val legacyStart = words[2].toInt() != 0
        val savedStart = timestamp(words, 3)
        val now = timestamp(words, 5)
        words[7] = when {
            empty && savedStart == 0L -> 1 // Initialize from the first scan.
            !compatible && savedStart != 0L && now >= savedStart -> 2 // Rebuild from NFC.
            compatible && legacyStart && savedStart != 0L -> 3 // Restore the database start.
            compatible && !legacyStart -> 4 // Use the current state.
            else -> 0
        }
        words[8] = 1
    }

    const val NFC_OPEN_MESSAGE_WORDS = 642

    /** Validate saved Gen1 state, select the recovery path, and derive its scan clock.
     * The caller supplies only the configuration bytes from a recognized native header.
     */
    fun planNfcOpen(words: ShortArray) {
        if (words.size != NFC_OPEN_MESSAGE_WORDS) return
        words.fill(0, 633, 639)
        words[641] = 0
        val wear = nominalWearMinutes(words[624].toInt() and 0xffff) ?: return
        val compatible = words[626].toInt() != 0 &&
            Libre2Gen1ActivationState.savedConfigurationMatches(
                words, words[0x14 / 2].toInt() and 0xffff, wear)
        val recovery = ShortArray(RECOVERY_MESSAGE_WORDS)
        recovery[0] = words[625] // absent state
        recovery[1] = if (compatible) 1 else 0
        recovery[2] = words[627] // legacy activation timestamp
        words.copyInto(recovery, 3, 628, 632) // saved start and current time
        selectNfcStateRecovery(recovery)
        val clock = ShortArray(SCAN_CLOCK_MESSAGE_WORDS)
        words.copyInto(clock, 0, 630, 632)
        words.copyInto(clock, 2, 628, 630)
        clock[4] = words[632]
        planScanClock(clock)
        words[633] = wear.toShort()
        words[634] = recovery[7]
        clock.copyInto(words, 635, 5, 9)
        words[641] = 1
    }

    const val SCAN_CLOCK_MESSAGE_WORDS = 12

    /** NFC reading timestamp and activation-day conversion, in algorithm seconds. */
    fun planScanClock(words: ShortArray) {
        if (words.size != SCAN_CLOCK_MESSAGE_WORDS) return
        val now = timestamp(words, 0)
        val start = timestamp(words, 2)
        val delayMinutes = words[4].toInt() and 0xffff
        val readingTime = now - minOf(now, delayMinutes * 60L)
        val activationDay = activationDay(start)
        words[5] = readingTime.toShort()
        words[6] = (readingTime ushr 16).toShort()
        words[7] = activationDay.toShort()
        words[8] = (activationDay ushr 16).toShort()
        words[9] = 1
    }

    const val ERROR_EPISODE_MESSAGE_WORDS = 20

    /** Plan error entry and recovery, preserving native episode semantics. */
    fun planErrorEpisode(words: ShortArray) {
        if (words.size != ERROR_EPISODE_MESSAGE_WORDS) return
        words[14] = 0
        words[17] = 0
        words[18] = 0
        if (words[16].toInt() == 1) {
            words.fill(0, 4, 14)
            words[18] = 1 // Clear the shared warming-up flag on recovery as before.
            words[14] = 1
            return
        }
        if (words[16].toInt() != 0) return
        val now = timestamp(words, 0)
        val code = timestamp(words, 2)
        val previousTime = timestamp(words, 4)
        var start = timestamp(words, 6)
        var storedCode = timestamp(words, 8)
        var frames = timestamp(words, 10)
        val active = words[12].toInt() != 0
        var replace = words[13].toInt() != 0
        if (!active || now < previousTime || now - previousTime >= 600L) {
            start = now
            storedCode = code
            frames = 0L
            replace = false
        } else if (code != 0L) {
            storedCode = code
        }
        frames = (frames + 1L) and 0xffffffffL
        if (start != 0L && now >= start && now - start >= 600L) replace = true
        // End of wear is conclusive even before the missing-value episode matures.
        if (words[15].toInt() != 0) replace = true
        fun store(offset: Int, value: Long) {
            words[offset] = value.toShort()
            words[offset + 1] = (value ushr 16).toShort()
        }
        store(4, now)
        store(6, start)
        store(8, storedCode)
        store(10, frames)
        words[12] = 1
        words[13] = if (replace) 1 else 0
        words[17] = 1 // Persistent episode.
        words[14] = 1
    }

    // Decode the packed JNI status before the Android NFC caller applies effects.
    // Keep this Gen1 policy independent from the shared ScanNfcV facade.
    private const val RESTART_BLE_FLAG = 0x40

    data class ScanFollowUp(val status: Int, val restartBle: Boolean, val syncHistory: Boolean)

    fun planScanFollowUp(status: Int, glucose: Int): ScanFollowUp {
        val scanStatus = status and RESTART_BLE_FLAG.inv()
        return ScanFollowUp(scanStatus, status and RESTART_BLE_FLAG != 0,
            glucose > 0 || (scanStatus and 0x7f) <= 9)
    }

    fun shouldResetAfterActivation(pending: ByteArray?, uid: ByteArray, status: Int,
                                  glucose: Int, bluetoothAllowed: Boolean): Boolean {
        val code = status and 0xff
        return pending?.contentEquals(uid) == true && bluetoothAllowed &&
            (glucose != 0 || code == 5 || code == 7)
    }

    enum class StreamingAction { NONE, ENABLE, RESET_BLE }

    data class StreamingFollowUp(val status: Int, val action: StreamingAction)

    fun planStreamingFollowUp(status: Int): StreamingFollowUp = when (status and 0xff) {
        8 -> StreamingFollowUp(0, StreamingAction.ENABLE)
        9 -> StreamingFollowUp(0, StreamingAction.RESET_BLE)
        0x85, 0x87 -> StreamingFollowUp(status and 0x80.inv(), StreamingAction.ENABLE)
        else -> StreamingFollowUp(status, StreamingAction.NONE)
    }

    const val SCAN_RECORD_WORDS = 48

    /** Plan NFC status and prepare the existing scan record in one managed exchange. */
    fun planScanRecord(words: ShortArray) {
        if (words.size != SCAN_RECORD_WORDS) return
        words[27] = 0
        words[4] = if (words[10].toInt() != 0 || words[11].toInt() != 0) 1 else 0
        planScanLifecycle(words)
        if (words[6].toInt() == 0) {
            words.copyInto(words, 16, 0, 2)
            words.copyInto(words, 18, 8, 16)
        }
        words[27] = 1
    }

    const val SCAN_LIFECYCLE_WORDS = 26

    /** Plan scan status without owning the shared native sensor record. */
    fun planScanLifecycle(words: ShortArray) {
        if (words.size != SCAN_LIFECYCLE_WORDS && words.size != SCAN_RECORD_WORDS) return
        val measuredAt = timestamp(words, 0)
        val scannedAt = timestamp(words, 2)
        val hasGlucose = words[4].toInt() != 0
        words[5] = if (!hasGlucose) 1 else 0
        words[6] = if (measuredAt < scannedAt - 180L) 1 else 0
        words[7] = 1
    }

    const val REBUILT_STATE_WORDS = 40

    fun planRebuiltState(words: ShortArray) {
        if (words.size != REBUILT_STATE_WORDS) return
        val hadState = words[0].toInt() != 0
        val hasState = words[1].toInt() != 0
        words[2] = if (!hadState && hasState) 1 else 0
        words[3] = 1
    }

    fun selectFinishedScan(words: ShortArray) {
        if (words.size != 5) return
        val measuredAt = timestamp(words, 0)
        val scannedAt = timestamp(words, 2)
        words[4] = if (measuredAt < scannedAt - 180L) 1 else 0
    }

    private fun activationDay(start: Long): Long =
        if (start > 94694400L) (start - 94694400L) / 86400L else 0L

    private fun timestamp(words: ShortArray, offset: Int): Long =
        (words[offset].toLong() and 0xffff) or ((words[offset + 1].toLong() and 0xffff) shl 16)

}
