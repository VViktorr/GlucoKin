package tk.glucodata.drivers.libre2

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Libre2Gen1StorageTests {

    @Test
    fun gen1BluetoothRecordActionHandlesRosterChanges() {
        assertEquals(0, Libre2Gen1Checkpoint.bluetoothRecordAction(exists = false, create = false))
        assertEquals(0, Libre2Gen1Checkpoint.bluetoothRecordAction(exists = true, create = true))
        assertEquals(1, Libre2Gen1Checkpoint.bluetoothRecordAction(exists = false, create = true))
        assertEquals(2, Libre2Gen1Checkpoint.bluetoothRecordAction(exists = true, create = false))
    }

    @Test
    fun nfcRouteConfirmsTheActionIncludingTheZeroCase() {
        val processor = Libre2Gen1Samples.nfcProcessor(null, null)
        for ((state, knownStart, action) in listOf(
            Triple(1, 0, 0), Triple(0, 1, 1), Triple(1, 1, 1), Triple(0, 0, 2),
        )) {
            val plan = shortArrayOf(state.toShort(), knownStart.toShort(), -1, 0)
            processor.accept(plan)
            assertEquals(action, plan[2].toInt())
            assertEquals(1, plan[3].toInt())
        }
    }

    @Test
    fun scanStartRejectsAStalePlan() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val cursor = ByteBuffer.allocateDirect(4).order(ByteOrder.LITTLE_ENDIAN)
        assertTrue(processor.writeRecord(shortArrayOf(0, 0, 10, 0, 20, 0), cursor))
        assertFalse(processor.writeRecord(shortArrayOf(0, 0, 11, 0, 20, 0), cursor))
        assertFalse(processor.writeRecord(shortArrayOf(10, 0, 20, 0, 20, 0), cursor))
        assertEquals(10, cursor.getInt(0))
    }

    @Test
    fun scanEndPreservesAnAlreadyAdvancedCursor() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val cursor = ByteBuffer.allocateDirect(4).order(ByteOrder.LITTLE_ENDIAN)
        cursor.putInt(0, 10)
        assertTrue(processor.writeRecord(shortArrayOf(12, 0, 20, 0), cursor))
        assertEquals(12, cursor.getInt(0))
        assertTrue(processor.writeRecord(shortArrayOf(11, 0, 20, 0), cursor))
        assertEquals(12, cursor.getInt(0))
        assertFalse(processor.writeRecord(shortArrayOf(21, 0, 20, 0), cursor))
        assertEquals(12, cursor.getInt(0))
        cursor.putInt(0, 25)
        assertTrue(processor.writeRecord(shortArrayOf(13, 0, 20, 0), cursor))
        assertEquals(13, cursor.getInt(0))
    }

    @Test
    fun scanEndAcceptsMaximumAndRejectsNonPositiveMaximum() {
        val history = Libre2Gen1ScanHistory
        val cursor = ByteBuffer.allocateDirect(Int.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        cursor.putInt(0, 10)
        val maximum = shortArrayOf(20, 0, 20, 0)
        assertTrue(history.advanceScanEnd(maximum, cursor))
        assertEquals(20, cursor.getInt(0))
        assertTrue(history.advanceScanEnd(maximum, cursor))
        assertEquals(20, cursor.getInt(0))
        assertFalse(history.advanceScanEnd(shortArrayOf(0, 0, 0, 0), cursor))
        assertEquals(20, cursor.getInt(0))
    }

    @Test
    fun directScanCursorWritersRefuseMalformedMessagesAndViews() {
        val data = ByteBuffer.allocateDirect(4).order(ByteOrder.LITTLE_ENDIAN)
        data.putInt(0, 10)
        val start = shortArrayOf(10, 0, 12, 0, 20, 0)
        val end = shortArrayOf(15, 0, 20, 0)
        val history = Libre2Gen1ScanHistory
        for (invalid in listOf(ShortArray(0), start.copyOf(5), start.copyOf(7))) {
            assertFalse(history.commitScanStart(invalid, data))
        }
        for (invalid in listOf(ShortArray(0), end.copyOf(3), end.copyOf(5))) {
            assertFalse(history.advanceScanEnd(invalid, data))
        }
        for (view in listOf(data.asReadOnlyBuffer(), data.duplicate().apply { limit(3) },
            ByteBuffer.allocateDirect(3), ByteBuffer.allocateDirect(8))) {
            val before = ByteArray(view.limit()) { view.get(it) }
            assertFalse(history.commitScanStart(start, view))
            assertFalse(history.advanceScanEnd(end, view))
            assertArrayEquals(before, ByteArray(view.limit()) { view.get(it) })
        }
        assertEquals(10, data.getInt(0))
        assertTrue(history.commitScanStart(start, data))
        assertEquals(12, data.getInt(0))
        assertTrue(history.advanceScanEnd(end, data))
        assertEquals(15, data.getInt(0))
    }

    @Test
    fun historyBaselineUsesTheCurrentMappedCursor() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val cursor = ByteBuffer.allocateDirect(2).order(ByteOrder.LITTLE_ENDIAN)
        assertTrue(processor.writeRecord(shortArrayOf(0, 0, 0), cursor))
        assertEquals(1, cursor.getShort(0).toInt())
        assertTrue(processor.writeRecord(shortArrayOf(12, 0, 0), cursor))
        assertEquals(1, cursor.getShort(0).toInt())
        assertTrue(processor.writeRecord(shortArrayOf(12, 0, 1), cursor))
        assertEquals(12, cursor.getShort(0).toInt())
        assertFalse(processor.writeRecord(shortArrayOf(13, 0, 2), cursor))
        assertEquals(12, cursor.getShort(0).toInt())
    }

    @Test
    fun historyBaselineRejectsOverflowAndMalformedViewsWithoutChangingCursor() {
        val history = Libre2Gen1StreamHistory
        val data = ByteBuffer.allocateDirect(2).order(ByteOrder.LITTLE_ENDIAN)
        data.putShort(0, 42)
        val valid = shortArrayOf(-1, 0, 1)
        for (invalid in listOf(ShortArray(0), valid.copyOf(2), valid.copyOf(4),
            shortArrayOf(0, 1, 1), shortArrayOf(-1, -1, 1), shortArrayOf(12, 0, 2))) {
            assertFalse(history.initializeHistoryBaseline(invalid, data))
            assertEquals(42.toShort(), data.getShort(0))
        }
        for (view in listOf(data.asReadOnlyBuffer(), data.duplicate().apply { limit(1) },
            ByteBuffer.allocateDirect(1), ByteBuffer.allocateDirect(4))) {
            val before = ByteArray(view.limit()) { view.get(it) }
            assertFalse(history.initializeHistoryBaseline(valid, view))
            assertArrayEquals(before, ByteArray(view.limit()) { view.get(it) })
        }
        assertTrue(history.initializeHistoryBaseline(valid, data))
        assertEquals(65535, data.getShort(0).toInt() and 0xffff)
        assertTrue(history.initializeHistoryBaseline(shortArrayOf(12, 0, 0), data))
        assertEquals(65535, data.getShort(0).toInt() and 0xffff)
    }

    @Test
    fun malformedBlePlannerMessagesAreIgnoredWithoutIndexErrors() {
        val history = Libre2Gen1StreamHistory
        val planners = listOf(
            history.BLE_STATE_MESSAGE_WORDS to history::planBleState,
            history.FRAME_SAVE_MESSAGE_WORDS to history::planFrameSave,
            history.FRAME_COMPLETION_WORDS to history::planFrameCompletion,
            history.POLL_RECORD_MESSAGE_WORDS to history::planPollRecord,
            history.POLL_SAVE_MESSAGE_WORDS to history::planPollSave,
            14 to history::apply,
        )
        for ((size, planner) in planners) {
            for (length in listOf(0, 1, size - 1, size + 1)) {
                val words = ShortArray(length) { 0x55.toShort() }
                val before = words.copyOf()
                planner(words)
                assertArrayEquals(before, words)
            }
        }
    }

    @Test
    fun invalidBleCompletionClearsPreviouslyPreparedEffects() {
        val history = Libre2Gen1StreamHistory
        val words = ShortArray(history.FRAME_COMPLETION_WORDS)
        words[0] = 3
        words[1] = 1
        history.planFrameCompletion(words)
        assertEquals(13, words[2].toInt())
        assertEquals(0, words[3].toInt())
        assertEquals(1, words[4].toInt())
        words[0] = 4
        history.planFrameCompletion(words)
        assertArrayEquals(ShortArray(3), words.copyOfRange(2, 5))
        words[0] = 1
        history.planFrameCompletion(words)
        assertEquals(0, words[2].toInt())
        assertEquals(1, words[3].toInt())
        assertEquals(1, words[4].toInt())
    }

    @Test
    fun sensorLifecyclePlannersRejectIncorrectMessageLengths() {
        val lifecycle = Libre2Gen1RecordLifecycle
        val planners: List<Pair<Int, (ShortArray) -> Unit>> = listOf(
            lifecycle.PATCH_TIMING_MESSAGE_WORDS to lifecycle::planPatchTiming,
            lifecycle.SCAN_IDENTITY_MESSAGE_WORDS to lifecycle::planScanIdentity,
            lifecycle.ROSTER_METADATA_WORDS to lifecycle::planRosterMetadata,
            lifecycle.REGISTRATION_MESSAGE_WORDS to lifecycle::planRegistration,
            4 to lifecycle::selectScanAction,
            lifecycle.RECOVERY_MESSAGE_WORDS to lifecycle::selectNfcStateRecovery,
            lifecycle.NFC_OPEN_MESSAGE_WORDS to lifecycle::planNfcOpen,
            lifecycle.SCAN_CLOCK_MESSAGE_WORDS to lifecycle::planScanClock,
            lifecycle.ERROR_EPISODE_MESSAGE_WORDS to lifecycle::planErrorEpisode,
            lifecycle.SCAN_RECORD_WORDS to lifecycle::planScanRecord,
            lifecycle.SCAN_LIFECYCLE_WORDS to lifecycle::planScanLifecycle,
            lifecycle.REBUILT_STATE_WORDS to lifecycle::planRebuiltState,
            5 to lifecycle::selectFinishedScan,
        )
        for ((size, planner) in planners) {
            for (length in listOf(0, 1, size - 1, size + 1)) {
                val words = ShortArray(length) { 0x55.toShort() }
                val before = words.copyOf()
                planner(words)
                assertArrayEquals(before, words)
            }
        }
    }

    @Test
    fun invalidSensorIdentityAndTimingClearPreviouslyPreparedOutputs() {
        val lifecycle = Libre2Gen1RecordLifecycle
        val timing = ShortArray(lifecycle.PATCH_TIMING_MESSAGE_WORDS) { 0x55.toShort() }
        timing[0] = 0x33
        lifecycle.planPatchTiming(timing)
        assertEquals(60, timing[1].toInt())
        assertEquals(43200, timing[2].toInt() and 0xffff)
        assertEquals(1, timing[3].toInt())
        timing[0] = 0x39
        lifecycle.planPatchTiming(timing)
        assertArrayEquals(ShortArray(4), timing.copyOfRange(1, 5))
        assertEquals(0x55, timing[5].toInt())

        val identity = ShortArray(lifecycle.SCAN_IDENTITY_MESSAGE_WORDS) { 0x55.toShort() }
        identity[8] = 0x33
        lifecycle.planScanIdentity(identity)
        assertEquals(1, identity[25].toInt())
        identity[0] = 256
        lifecycle.planScanIdentity(identity)
        assertArrayEquals(ShortArray(17), identity.copyOfRange(9, 26))
        assertEquals(0x55, identity[26].toInt())

        val open = ShortArray(lifecycle.NFC_OPEN_MESSAGE_WORDS) { 0x55.toShort() }
        open[624] = 0x39
        lifecycle.planNfcOpen(open)
        assertArrayEquals(ShortArray(6), open.copyOfRange(633, 639))
        assertEquals(0, open[641].toInt())
        assertEquals(0x55, open[639].toInt())
        assertEquals(0x55, open[640].toInt())
    }

    @Test
    fun malformedScanCommitClearsPreviousSyncPlan() {
        val words = ShortArray(Libre2Gen1ScanHistory.SCAN_COMMIT_MESSAGE_WORDS)
        words[2] = 1
        words[5] = 1
        words[6] = 42
        Libre2Gen1ScanHistory.planScanCommit(words)
        assertEquals(1, words[42].toInt())
        assertEquals(42, words[41].toInt())
        words[5] = 33
        Libre2Gen1ScanHistory.planScanCommit(words)
        assertArrayEquals(ShortArray(5), words.copyOfRange(38, 43))
        Libre2Gen1ScanHistory.planScanCommit(ShortArray(1))
    }

    @Test
    fun patchGenerationMatchesNativeRanges() {
        val patch = ByteArray(6)
        for (type in 0..255) {
            patch[2] = type.toByte()
            val expected = when (type ushr 4) {
                3 -> if ((type and 15) < 9) 1 else 2
                7 -> if ((type and 15) < 4) 1 else 2
                else -> 0
            }
            assertEquals("patch type $type", expected, Libre2Gen1RecordLifecycle.securityGeneration(patch))
        }
        assertEquals(0, Libre2Gen1RecordLifecycle.securityGeneration(ByteArray(2)))
    }

    @Test
    fun publicGen1ProfileMatchesActivationAndIdentityForEveryPatchType() {
        val uid = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        val profile = Libre2Gen1RecordLifecycle
        val expectedPayload = checkNotNull(Libre2Gen1Crypto.activationPayload(uid))
        for (type in 0..255) {
            val patch = ByteArray(6).also { it[2] = type.toByte() }
            val managed = type in 0x30..0x38 || type in 0x70..0x73
            assertEquals(managed, profile.supportsBluetooth(patch))
            assertEquals(if (managed) 0xa1.toByte() else 0.toByte(), profile.activationCommand(patch))
            if (managed) {
                assertArrayEquals(expectedPayload, profile.activationPayload(uid, patch))
                val serial = checkNotNull(profile.sensorSerial(uid, patch))
                assertEquals(serial.substring(5), profile.shortSensorSerial(uid, patch))
                assertEquals(11, profile.shortSensorSerial(uid, patch)?.length)
            } else {
                assertEquals(null, profile.activationPayload(uid, patch))
                assertEquals(null, profile.shortSensorSerial(uid, patch))
            }
        }
        val gen1 = byteArrayOf(0, 0, 0x30, 0, 0, 0)
        assertFalse(profile.supportsBluetooth(gen1.copyOf(3)))
        assertEquals(0.toByte(), profile.activationCommand(gen1.copyOf(3)))
        assertEquals(null, profile.activationPayload(uid.copyOf(7), gen1))
        assertEquals(null, profile.activationPayload(uid, gen1.copyOf(3)))
        assertEquals(null, profile.shortSensorSerial(uid.copyOf(7), gen1))
    }

    @Test
    fun scanBatchRangeIncludesOnlyWritableHistorySlots() {
        val words = ShortArray(Libre2Gen1ScanHistory.MESSAGE_WORDS)
        words[0] = 5
        words[1] = 1
        words[2] = 7
        words[3] = 16
        words[4] = 180
        words[6] = 0xf100.toShort()
        words[7] = 0x6553
        for ((row, position) in listOf(8, 3, 6, 12, 15).withIndex()) {
            val slot = 10 + 8 * row
            words[slot] = (15 * position).toShort()
            words[slot + 1] = position.toShort()
            words[slot + 3] = 100
        }
        words[10 + 8 * 2 + 4] = 2 // Existing BLE point
        words[10 + 8 * 3 + 3] = 0 // Rejected value still advances the scan end
        words[10 + 8 * 4 + 2] = 1 // Invalid quality does not advance the scan end

        Libre2Gen1ScanHistory.apply(words)

        assertEquals(3, words[Libre2Gen1ScanHistory.BATCH_FIRST_WORD].toInt())
        assertEquals(8, words[Libre2Gen1ScanHistory.BATCH_LAST_WORD].toInt())
        assertEquals(2, words[Libre2Gen1ScanHistory.BATCH_COUNT_WORD].toInt())
        assertEquals(13, words[8].toInt())
    }

    @Test
    fun scanHistoryTimestampMatchesNativeReferenceAtFutureAndValidityEdges() {
        data class Case(
            val now: Int,
            val currentId: Int,
            val id: Int,
            val expectedTimestamp: Long,
            val expectedWrittenRows: Int,
        )
        val cases = listOf(
            Case(1_700_000_000, 5_000, 5_002, 1_700_000_120L, 1),
            Case(1_598_911_201, 5_000, 5_000, 1_598_911_201L, 1),
            Case(1_598_911_200, 5_000, 5_000, 1_598_911_200L, 2),
            Case(2_145_909_599, 5_000, 5_000, 2_145_909_599L, 1),
            Case(2_145_909_600, 5_000, 5_000, 2_145_909_600L, 2),
            Case(1_700_000_000, 65_534, 65_535, 1_700_000_060L, 1),
            Case(1_700_000_000, 65_535, 0, 1_696_067_900L, 1),
        )
        for (case in cases) {
            val words = ShortArray(Libre2Gen1ScanHistory.MESSAGE_WORDS)
            words[0] = 2
            words[1] = 0
            words[2] = 2
            words[3] = 4
            fun storeDword(offset: Int, value: Int) {
                words[offset] = value.toShort()
                words[offset + 1] = (value ushr 16).toShort()
            }
            storeDword(4, case.currentId)
            storeDword(6, case.now)
            repeat(2) { index ->
                val row = 10 + 8 * index
                words[row] = case.id.toShort()
                words[row + 1] = 1
                words[row + 2] = 0
                words[row + 3] = 100
                words[row + 4] = 0
                words[row + 5] = 0
                words[row + 6] = 0
            }

            Libre2Gen1ScanHistory.apply(words)

            val actualTimestamp = (words[12].toInt() and 0xffff).toLong() or
                ((words[13].toInt() and 0xffff).toLong() shl 16)
            assertEquals(
                "now=${case.now} currentId=${case.currentId} id=${case.id}",
                case.expectedTimestamp,
                actualTimestamp,
            )
            assertEquals(case.expectedWrittenRows, words[Libre2Gen1ScanHistory.BATCH_COUNT_WORD].toInt())
            assertEquals(1, words[10].toInt())
            assertEquals(if (case.expectedWrittenRows == 2) 1 else 0, words[18].toInt())
        }
    }

    @Test
    fun nfcHistoryPositionPlannerUsesHalfUpRoundingAndRejectsInvalidInputs() {
        val history = Libre2Gen1ScanHistory
        val words = ShortArray(history.POSITION_MESSAGE_WORDS)
        words[0] = 4
        words[1] = 15
        listOf(7, 8, 22, 23).forEachIndexed { index, id ->
            words[4 + 2 * index] = id.toShort()
        }
        history.planPositions(words)
        assertEquals(1, words[3].toInt())
        assertEquals(listOf(0, 1, 1, 2),
            (0 until 4).map { words[4 + 2 * it].toInt() and 0xffff })
        assertEquals(listOf(0, 0, 0, 0),
            (0 until 4).map { words[5 + 2 * it].toInt() and 0xffff })

        val invalid = ShortArray(history.POSITION_MESSAGE_WORDS)
        invalid[0] = 1
        invalid[4] = 15
        history.planPositions(invalid)
        assertEquals(0, invalid[3].toInt())
        assertEquals(15, invalid[4].toInt())
        invalid[0] = 33
        invalid[1] = 15
        history.planPositions(invalid)
        assertEquals(0, invalid[3].toInt())
        assertEquals(15, invalid[4].toInt())
    }

    @Test
    fun nfcHistoryPositionPlannerHandlesEvenIntervalAndUnsignedMaximumId() {
        val history = Libre2Gen1ScanHistory
        val words = ShortArray(history.POSITION_MESSAGE_WORDS)
        words[0] = 4
        words[1] = 2
        listOf(0, 1, 2, 3).forEachIndexed { index, id ->
            words[4 + 2 * index] = id.toShort()
        }

        history.planPositions(words)

        assertEquals(1, words[3].toInt())
        assertEquals(listOf(0, 1, 1, 2),
            (0 until 4).map { words[4 + 2 * it].toInt() and 0xffff })

        words.fill(0)
        words[0] = 1
        words[1] = 1
        words[4] = 65535.toShort()
        history.planPositions(words)
        assertEquals(1, words[3].toInt())
        assertEquals(65535, words[4].toInt() and 0xffff)
        assertEquals(0, words[5].toInt() and 0xffff)
    }

    @Test
    fun rosterHistoryUsesExistingCursorUntilGlobalEnable() {
        val planner = Libre2Gen1Checkpoint.reader()
        fun plan(end: Int, mode: Int, cursor: Int): Pair<Int, Boolean> {
            val words = ShortArray(Libre2Gen1RecordLifecycle.ROSTER_METADATA_WORDS)
            words[1] = end.toShort()
            words[2] = (end ushr 16).toShort()
            words[6] = mode.toShort()
            words[7] = cursor.toShort()
            planner.accept(words)
            assertEquals(1, words[5].toInt())
            return (words[4].toInt() and 0xffff) to (words[8].toInt() == 1)
        }
        assertEquals(1 to true, plan(0, 1, 0))
        assertEquals(40000 to true, plan(40000, 1, 0))
        assertEquals(40 to false, plan(40, 1, 12))
        assertEquals(40 to true, plan(40, 2, 12))
        assertEquals(40 to false, plan(40, 0, 0))
    }

    @Test
    fun syncCursorRewindNeverAdvancesPeersOrTouchesTheirOtherFields() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val record = ByteBuffer.allocateDirect(40).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until record.capacity()) record.put(i, 0x55)
        val offsets = listOf(4, 16, 28)
        listOf(10, 50, -1).forEachIndexed { index, value -> record.putInt(offsets[index], value) }
        val before = ByteArray(record.capacity()) { record.get(it) }
        val window = record.duplicate()
        window.position(4)
        window.limit(32)
        val cursors = window.slice()
        val words = shortArrayOf(3, 12, 4, 20, 0)
        assertFalse(processor.writeRecord(words, cursors.asReadOnlyBuffer()))
        assertFalse(processor.writeRecord(shortArrayOf(4, 12, 4, 20, 0), cursors))
        assertEquals(before.toList(), List(record.capacity()) { record.get(it) })
        assertTrue(processor.writeRecord(words, cursors))
        assertEquals(listOf(10, 20, 20), offsets.map { record.getInt(it) })
        for (i in before.indices) {
            if (offsets.none { i in it until it + 4 }) assertEquals(before[i], record.get(i))
        }

        val pending = ByteBuffer.allocateDirect(2).order(ByteOrder.LITTLE_ENDIAN)
        pending.putShort(0, 0xffff.toShort())
        assertFalse(processor.writeRecord(shortArrayOf(1, 2, 2, 0, 1), pending))
        assertTrue(processor.writeRecord(shortArrayOf(1, 2, 2, 123, 0), pending))
        assertEquals(123.toShort(), pending.getShort(0))
        assertTrue(processor.writeRecord(shortArrayOf(1, 2, 2, 200, 0), pending))
        assertEquals(123.toShort(), pending.getShort(0))
    }

    @Test
    fun scanSynchronizationCommitsEndAndRewindsOnlyAffectedCursors() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val data = ByteBuffer.allocateDirect(64).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until data.capacity()) data.put(i, 0x55)
        data.putInt(0, 170)
        data.putShort(4, 160)
        data.putShort(6, 120)
        data.putShort(8, 200)
        data.putInt(16, 50)
        data.putInt(28, 180)
        data.putInt(40, -1)
        val words = ShortArray(Libre2Gen1ScanHistory.SYNC_COMMIT_WORDS)
        shortArrayOf(0, 4, 6, 8, 16, 3, 12, 2, 180, 0, 250, 0, 140, 100).copyInto(words)
        val before = ByteArray(data.capacity()) { data.get(it) }
        val invalid = words.copyOf().also { it[13] = 250 }
        assertFalse(processor.writeRecord(invalid, data))
        val overlap = words.copyOf().also { it[3] = 2 }
        assertFalse(processor.writeRecord(overlap, data))
        assertFalse(processor.writeRecord(words, data.asReadOnlyBuffer()))
        assertArrayEquals(before, ByteArray(data.capacity()) { data.get(it) })
        assertTrue(processor.writeRecord(words, data))
        assertEquals(180, data.getInt(0))
        assertEquals(50, data.getInt(16))
        assertEquals(100, data.getInt(28))
        assertEquals(100, data.getInt(40))
        assertEquals(120.toShort(), data.getShort(8))
        for (i in before.indices) {
            if (i !in 0..3 && i !in 8..9 && i !in 28..31 && i !in 40..43)
                assertEquals(before[i], data.get(i))
        }
        // A subsequent scan with no BLE history must not rewind any peer.
        data.putShort(4, 0)
        data.putInt(28, 200)
        words[8] = 150
        assertTrue(processor.writeRecord(words, data))
        assertEquals(180, data.getInt(0))
        assertEquals(200, data.getInt(28))
    }

    @Test
    fun scanSynchronizationCommitsWithoutPeerCursorFields() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val data = ByteBuffer.allocateDirect(12).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until data.capacity()) data.put(i, 0x55)
        data.putInt(0, 0)
        data.putShort(4, 1)
        data.putShort(6, 80)
        data.putShort(8, 120)
        val words = ShortArray(Libre2Gen1ScanHistory.SYNC_COMMIT_WORDS)
        shortArrayOf(0, 4, 6, 8, 32767, 0, 0, 1, 150, 0, 200, 0, 100).copyInto(words)
        val before = ByteArray(data.capacity()) { data.get(it) }

        assertTrue(processor.writeRecord(words, data))

        assertEquals(150, data.getInt(0))
        assertEquals(1.toShort(), data.getShort(4))
        assertEquals(80.toShort(), data.getShort(6))
        assertEquals(100.toShort(), data.getShort(8))
        for (i in before.indices) {
            if (i !in 0..3 && i !in 8..9) assertEquals(before[i], data.get(i))
        }
    }

    @Test
    fun boundedAppendMetadataRefusesFullOrStaleStoreBeforePublication() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val data = ByteBuffer.allocateDirect(8).order(ByteOrder.LITTLE_ENDIAN)
        data.putInt(0, 7)
        data.putInt(4, 100)
        val words = shortArrayOf(0,4,4,7,0,200,0,0,0,7,0)
        val before = ByteArray(8) { data.get(it) }
        assertFalse(processor.writeRecord(words, data))
        assertArrayEquals(before, ByteArray(8) { data.get(it) })
        words[9] = 8
        assertFalse(processor.writeRecord(words, data.asReadOnlyBuffer()))
        assertTrue(processor.writeRecord(words, data))
        assertEquals(8, data.getInt(0))
        assertEquals(200, data.getInt(4))
        assertFalse(processor.writeRecord(words, data))
        val full = shortArrayOf(0,4,4,-1,-1,0,0,0,0,-1,-1)
        data.putInt(0,-1)
        assertFalse(processor.writeRecord(full,data))
        assertEquals(200,data.getInt(4))
    }

    @Test
    fun boundedAppendTreatsCountAndCapacityAsUnsignedAcrossSignedBoundary() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val data = ByteBuffer.allocateDirect(12).order(ByteOrder.LITTLE_ENDIAN)
        data.putInt(4, Int.MAX_VALUE)
        data.putInt(0, 0x11223344)
        data.putInt(8, 0x55667788)
        val words = shortArrayOf(4, 0, 0, -1, 0x7fff, 0, 0, 0, 0, 1, 0x8000.toShort())
        assertTrue(processor.writeRecord(words, data))
        assertEquals(Int.MIN_VALUE, data.getInt(4))
        words[3] = 0
        words[4] = 0x8000.toShort()
        assertTrue(processor.writeRecord(words, data))
        assertEquals(Int.MIN_VALUE + 1, data.getInt(4))
        words[3] = 1
        val before = ByteArray(data.capacity()) { data.get(it) }
        assertFalse(processor.writeRecord(words, data))
        assertArrayEquals(before, ByteArray(data.capacity()) { data.get(it) })
        assertEquals(0x11223344, data.getInt(0))
        assertEquals(0x55667788, data.getInt(8))
    }

    @Test
    fun boundedAppendRejectsInvalidViewsAndStaleCountWithoutMutatingBytes() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val data = ByteBuffer.allocateDirect(12).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until data.capacity()) data.put(i, 0xAA.toByte())
        data.putInt(0, 6)
        val words = shortArrayOf(0, 8, 4, 6, 0, 123, 0, 0, 0, 7, 0)
        val before = ByteArray(data.capacity()) { data.get(it) }
        val reduced = data.duplicate().apply { limit(11) }
        assertFalse(processor.writeRecord(words, reduced))
        assertFalse(processor.writeRecord(words, data.asReadOnlyBuffer()))
        assertFalse(processor.writeRecord(words.copyOf().also { it[1] = 2 }, data))
        assertFalse(processor.writeRecord(words.copyOf().also { it[3] = 5 }, data))
        assertFalse(processor.writeRecord(words.copyOf().also { it[9] = 0 }, data))
        assertArrayEquals(before, ByteArray(data.capacity()) { data.get(it) })
        assertTrue(processor.writeRecord(words, data))
        assertEquals(7, data.getInt(0))
        assertEquals(123, data.getInt(8))
        for (i in 4..7) assertEquals(0xAA.toByte(), data.get(i))
    }

    @Test
    fun boundedAppendRejectsBeyondCapacityAndAcceptsLastUnsignedSlot() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val data = ByteBuffer.allocateDirect(8).order(ByteOrder.LITTLE_ENDIAN)
        data.putInt(0, 10)
        data.putInt(4, 7)
        val words = shortArrayOf(0, 4, 4, 10, 0, 200, 0, 0, 0, 7, 0)
        val before = ByteArray(8) { data.get(it) }
        assertFalse(processor.writeRecord(words, data))
        assertArrayEquals(before, ByteArray(8) { data.get(it) })
        data.putInt(0, -2)
        words[3] = (-2).toShort()
        words[4] = (-1).toShort()
        words[9] = (-1).toShort()
        words[10] = (-1).toShort()
        assertTrue(processor.writeRecord(words, data))
        assertEquals(-1, data.getInt(0))
        assertEquals(200, data.getInt(4))
        words[3] = (-1).toShort()
        val full = ByteArray(8) { data.get(it) }
        assertFalse(processor.writeRecord(words, data))
        assertArrayEquals(full, ByteArray(8) { data.get(it) })
    }

    @Test
    fun appendMetadataValidatesExpectedCountAndPreservesPadding() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val record = ByteBuffer.allocateDirect(16).order(ByteOrder.LITTLE_ENDIAN)
        record.putInt(0, 100)
        record.putInt(4, 0x11223344)
        record.putDouble(8, 60.0)
        val words = shortArrayOf(0, 8, 8, 100, 0, 0, 0, 0, 0)
        val updated = 59.95.toRawBits()
        for (i in 0 until 4) words[5 + i] = (updated ushr (16 * i)).toShort()
        val before = List(16) { record.get(it) }
        assertFalse(processor.writeRecord(words, record.asReadOnlyBuffer()))
        assertFalse(processor.writeRecord(words.copyOf().also { it[1] = 2 }, record))
        assertFalse(processor.writeRecord(words.copyOf().also { it[3] = 99 }, record))
        assertEquals(before, List(16) { record.get(it) })
        assertTrue(processor.writeRecord(words, record))
        assertEquals(101, record.getInt(0))
        assertEquals(0x11223344, record.getInt(4))
        assertEquals(updated, record.getDouble(8).toRawBits())
        assertFalse(processor.writeRecord(words, record))

        val countOnly = shortArrayOf(0, 0, 0, 101, 0, 0, 0, 0, 0)
        assertTrue(processor.writeRecord(countOnly, record))
        assertFalse(processor.writeRecord(countOnly, record))
        assertEquals(102, record.getInt(0))
        assertEquals(0x11223344, record.getInt(4))
        assertEquals(updated, record.getDouble(8).toRawBits())

        val scan = ByteBuffer.allocateDirect(16).order(ByteOrder.LITTLE_ENDIAN)
        scan.putInt(4, 15)
        scan.putInt(8, 40)
        scan.putInt(12, 3)
        val time = 1700000000
        assertTrue(processor.writeRecord(shortArrayOf(12, 0, 4, 3, 0,
            time.toShort(), (time ushr 16).toShort(), 0, 0), scan))
        assertEquals(time, scan.getInt(0))
        assertEquals(15, scan.getInt(4))
        assertEquals(40, scan.getInt(8))
        assertEquals(4, scan.getInt(12))
    }

    @Test
    fun scanSynchronizationReturnsRewindCeilingsIndependentOfPeerProgress() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val data = ByteBuffer.allocateDirect(18).order(ByteOrder.LITTLE_ENDIAN)
        val words = ShortArray(Libre2Gen1ScanHistory.SYNC_COMMIT_WORDS)
        shortArrayOf(0, 4, 6, 8, 10, 2, 4, 2, 180, 0, 250, 0, 140, 100).copyInto(words)
        fun reset(streamEnd: Short) {
            data.putInt(0, 170)
            data.putShort(4, streamEnd)
            data.putShort(6, 120)
            data.putShort(8, (-1).toShort())
            data.putInt(10, -1)
            data.putInt(14, -1)
        }
        reset(160)
        assertTrue(processor.writeRecord(words, data))
        assertEquals(180, data.getInt(0))
        assertEquals(100, data.getInt(10))
        assertEquals(100, data.getInt(14))
        assertEquals(120.toShort(), data.getShort(8))
        reset(0)
        assertTrue(processor.writeRecord(words, data))
        assertEquals(-1, data.getInt(10))
        assertEquals(-1, data.getInt(14))
        assertEquals((-1).toShort(), data.getShort(8))
        reset(160)
        words[7] = 0
        assertTrue(processor.writeRecord(words, data))
        assertEquals(-1, data.getInt(10))
        assertEquals((-1).toShort(), data.getShort(8))
    }

    @Test
    fun compactAppendAndSynchronizationViewsRequireNoNativeLayout() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val append = ByteBuffer.allocateDirect(12).order(ByteOrder.LITTLE_ENDIAN)
        append.putInt(0, 3)
        append.putDouble(4, 60.0)
        val interval = 59.95.toRawBits()
        val words = shortArrayOf(0, 4, 8, 3, 0, 0, 0, 0, 0)
        for (i in 0 until 4) words[5 + i] = (interval ushr (16 * i)).toShort()
        assertTrue(processor.writeRecord(words, append))
        assertEquals(4, append.getInt(0))
        assertEquals(interval, append.getLong(4))
        val before = ByteArray(12) { append.get(it) }
        assertFalse(processor.writeRecord(words, append))
        assertArrayEquals(before, ByteArray(12) { append.get(it) })
        val countOnly = ByteBuffer.allocateDirect(4).order(ByteOrder.LITTLE_ENDIAN)
        countOnly.putInt(0, 4)
        assertTrue(processor.writeRecord(shortArrayOf(0, 4, 0, 4, 0, 0, 0, 0, 0), countOnly))
        assertEquals(5, countOnly.getInt(0))

        val sync = ByteBuffer.allocateDirect(18).order(ByteOrder.LITTLE_ENDIAN)
        sync.putInt(0, 170)
        sync.putShort(4, 160)
        sync.putShort(6, 120)
        sync.putShort(8, 200)
        sync.putInt(10, 50)
        sync.putInt(14, 180)
        val plan = ShortArray(Libre2Gen1ScanHistory.SYNC_COMMIT_WORDS)
        shortArrayOf(0, 4, 6, 8, 10, 2, 4, 2, 180, 0, 250, 0, 140, 100).copyInto(plan)
        assertTrue(processor.writeRecord(plan, sync))
        assertEquals(180, sync.getInt(0))
        assertEquals(160.toShort(), sync.getShort(4))
        assertEquals(120.toShort(), sync.getShort(6))
        assertEquals(120.toShort(), sync.getShort(8))
        assertEquals(50, sync.getInt(10))
        assertEquals(100, sync.getInt(14))
    }

    @Test
    fun patchTimingRecordWritesBothFieldsWithoutChangingNeighbors() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val record = ByteBuffer.allocateDirect(8).order(ByteOrder.LITTLE_ENDIAN)
        record.putShort(0, 0x1234)
        record.putShort(6, 0x5678)
        val view = record.duplicate()
        view.position(2)
        view.limit(6)
        assertTrue(processor.writeRecord(shortArrayOf(60, 21600), view.slice()))
        assertEquals(0x1234.toShort(), record.getShort(0))
        assertEquals(60.toShort(), record.getShort(2))
        assertEquals(21600.toShort(), record.getShort(4))
        assertEquals(0x5678.toShort(), record.getShort(6))
    }

    @Test
    fun gen1RosterLinkInsertionPreservesChronologyAndRejectsBrokenLinks() {
        val data = ByteBuffer.allocateDirect(4 * 32).order(ByteOrder.LITTLE_ENDIAN)
        val sentinel = 0xffff.toShort()
        fun view(count: Int) = data.duplicate().apply { limit(count * 32) }.slice()
        fun links(index: Int, tail: Int) = Libre2Gen1RecordLifecycle.linkRosterRecord(
            ShortArray(Libre2Gen1RecordLifecycle.ROSTER_LINK_WORDS).apply {
                this[0] = index.toShort()
                this[1] = tail.toShort()
            }, view(index + 1))
        fun next(i: Int) = data.getShort(i * 32 + 28).toInt() and 0xffff
        fun previous(i: Int) = data.getShort(i * 32 + 30).toInt() and 0xffff
        data.putInt(0, 100)
        data.putInt(32, 300)
        data.putInt(64, 200)
        data.putInt(96, 50)
        assertTrue(links(0, 0xffff))
        assertEquals(0xffff, next(0))
        assertTrue(links(1, 0))
        assertTrue(links(2, 1))
        assertEquals(2, next(0))
        assertEquals(1, next(2))
        assertEquals(2, previous(1))
        data.putShort(2 * 32 + 28, sentinel)
        val before = ByteArray(data.capacity()) { data.get(it) }
        assertFalse(links(3, 1))
        assertArrayEquals(before, ByteArray(data.capacity()) { data.get(it) })
        data.putShort(2 * 32 + 28, 1)
        assertTrue(links(3, 1))
        assertEquals(0, next(3))
        assertEquals(3, previous(0))
        assertEquals(0xffff, previous(3))
    }

    @Test
    fun gen1RosterRejectsCorruptOlderLinksEvenWhenAppendingAtTail() {
        val data = ByteBuffer.allocateDirect(4 * 32).order(ByteOrder.LITTLE_ENDIAN)
        val sentinel = 0xffff.toShort()
        for (i in 0..3) data.putInt(i * 32, 100 + i * 100)
        data.putShort(28, 1)
        data.putShort(30, sentinel)
        data.putShort(32 + 28, 2)
        data.putShort(32 + 30, 0)
        data.putShort(64 + 28, sentinel)
        data.putShort(64 + 30, 1)
        val words = ShortArray(Libre2Gen1RecordLifecycle.ROSTER_LINK_WORDS)
        words[0] = 3
        words[1] = 2
        fun rejected() {
            val before = ByteArray(data.capacity()) { data.get(it) }
            assertFalse(Libre2Gen1RecordLifecycle.linkRosterRecord(words, data))
            assertArrayEquals(before, ByteArray(data.capacity()) { data.get(it) })
        }
        data.putShort(32 + 30, sentinel) // disconnected first slot
        rejected()
        data.putShort(32 + 30, 0)
        data.putShort(30, 2) // cycle
        rejected()
        data.putShort(30, sentinel)
        data.putInt(0, 250) // old chain out of order
        rejected()
        data.putInt(0, 100)
        assertTrue(Libre2Gen1RecordLifecycle.linkRosterRecord(words, data))
        assertEquals(3, data.getShort(64 + 28).toInt())
        assertEquals(2, data.getShort(96 + 30).toInt())
    }

    @Test
    fun gen1RosterDiscoversTailFromAllocationOrderWithoutChangingLegacyLinks() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val stride = 32
        val sentinel = 0xffff
        val starts = intArrayOf(100, 400, 200, 300, 50, 400)
        val explicit = ByteBuffer.allocateDirect(starts.size * stride).order(ByteOrder.LITTLE_ENDIAN)
        val managed = ByteBuffer.allocateDirect(starts.size * stride).order(ByteOrder.LITTLE_ENDIAN)
        fun bytes(buffer: ByteBuffer) = ByteArray(buffer.capacity()) { buffer.get(it) }
        fun view(buffer: ByteBuffer, index: Int) =
            buffer.duplicate().apply { limit((index + 1) * stride) }.slice()
        fun next(buffer: ByteBuffer, index: Int) = buffer.getShort(index * stride + 28).toInt() and sentinel
        fun oldTail(buffer: ByteBuffer, count: Int): Int {
            if (count == 0) return sentinel
            var tail = count - 1
            var steps = 0
            while (next(buffer, tail) != sentinel) {
                tail = next(buffer, tail)
                check(tail in 0 until count && ++steps < count)
            }
            return tail
        }
        fun words(index: Int, tail: Int, mode: Int) =
            ShortArray(Libre2Gen1RecordLifecycle.ROSTER_LINK_WORDS).apply {
                this[0] = index.toShort()
                this[1] = tail.toShort()
                this[2] = mode.toShort()
            }
        for (index in starts.indices) {
            explicit.putInt(index * stride, starts[index])
            managed.putInt(index * stride, starts[index])
            assertTrue(processor.writeRecord(words(index, oldTail(explicit, index), 0), view(explicit, index)))
            assertTrue(processor.writeRecord(words(index, sentinel, 1), view(managed, index)))
            assertArrayEquals(bytes(explicit), bytes(managed))
        }
        assertEquals(5, oldTail(managed, starts.size))
    }

    @Test
    fun gen1RosterTailDiscoveryRejectsCyclesOutOfRangeAndDisconnectedSlotsAtomically() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val data = ByteBuffer.allocateDirect(4 * 32).order(ByteOrder.LITTLE_ENDIAN)
        val sentinel = 0xffff.toShort()
        for (i in 0..3) data.putInt(i * 32, (i + 1) * 100)
        data.putShort(28, 1)
        data.putShort(30, sentinel)
        data.putShort(32 + 28, 2)
        data.putShort(32 + 30, 0)
        data.putShort(64 + 28, sentinel)
        data.putShort(64 + 30, 1)
        val words = ShortArray(Libre2Gen1RecordLifecycle.ROSTER_LINK_WORDS).apply {
            this[0] = 3
            this[1] = sentinel
            this[2] = 1
        }
        fun rejected() {
            val before = ByteArray(data.capacity()) { data.get(it) }
            assertFalse(processor.writeRecord(words, data))
            assertArrayEquals(before, ByteArray(data.capacity()) { data.get(it) })
        }
        data.putShort(64 + 28, 2) // self-loop from last allocated slot
        rejected()
        data.putShort(64 + 28, 3) // points into unregistered slot
        rejected()
        data.putShort(64 + 28, sentinel)
        data.putShort(64 + 30, sentinel) // disconnected chain
        rejected()
        data.putShort(64 + 30, 1)
        words[2] = 2 // unknown transient request mode
        rejected()
        words[2] = 1
        words[1] = 2 // contradictory explicit tail
        rejected()
        words[1] = sentinel
        assertTrue(processor.writeRecord(words, data))
        assertEquals(3, data.getShort(64 + 28).toInt())
    }

    @Test
    fun gen1RosterWriterInitializesOnlyRecordPrefix() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val store = ByteBuffer.allocateDirect(32).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 32) store.put(i, 0x55)
        val view = store.duplicate()
        view.limit(26)
        val prefix = view.slice()
        val name = "E07A-301U8VHM79W"
        val words = ShortArray(Libre2Gen1RecordLifecycle.ROSTER_RECORD_WORDS)
        val start = 1700000000
        words[0] = start.toShort()
        words[1] = (start ushr 16).toShort()
        name.forEachIndexed { index, char -> words[2 + index] = char.code.toShort() }
        val invalid = words.copyOf().also { it[7] = '0'.code.toShort() }
        assertFalse(processor.writeRecord(invalid, prefix))
        assertFalse(processor.writeRecord(words, store))
        assertFalse(processor.writeRecord(words, prefix.asReadOnlyBuffer()))
        assertEquals(List(32) { 0x55.toByte() }, List(32) { store.get(it) })
        assertTrue(processor.writeRecord(words, prefix))
        assertTrue(Libre2Gen1Checkpoint.writeBluetoothRoster(words, prefix))
        assertEquals(start, store.getInt(0))
        assertEquals(0, store.getInt(4))
        assertEquals(name, ByteArray(16) { store.get(8 + it) }.toString(Charsets.US_ASCII))
        assertEquals(0.toByte(), store.get(24))
        assertEquals(1.toByte(), store.get(25))
        for (i in 26 until 32) assertEquals(0x55.toByte(), store.get(i))
        val flagsView = store.duplicate().apply { limit(27) }.slice()
        assertTrue(processor.writeRecord(words, flagsView))
        assertEquals(0.toByte(), store.get(26))
        for (i in 27 until 32) assertEquals(0x55.toByte(), store.get(i))
    }

    @Test
    fun bluetoothRosterPublishesOnlyBoundedMainSensorIndex() {
        val record = ByteBuffer.allocateDirect(12).order(ByteOrder.LITTLE_ENDIAN)
        record.putInt(0, 0x12345678)
        record.putInt(4, -1)
        record.putInt(8, 0x76543210)
        val index = record.duplicate().apply { position(4); limit(8) }.slice()
        val words = shortArrayOf(7, 0)
        assertFalse(Libre2Gen1Checkpoint.writeBluetoothRoster(words, record))
        assertFalse(Libre2Gen1Checkpoint.writeBluetoothRoster(words, index.asReadOnlyBuffer()))
        assertTrue(Libre2Gen1Checkpoint.writeBluetoothRoster(words, index))
        assertEquals(7, record.getInt(4))
        assertEquals(0x12345678, record.getInt(0))
        assertEquals(0x76543210, record.getInt(8))
    }

    @Test
    fun bluetoothRosterWearAndFilePathsAreValidated() {
        val record = ByteBuffer.allocateDirect(3)
        record.put(0, 0x55)
        record.put(2, 0x55)
        val window = record.duplicate()
        window.position(1)
        window.limit(2)
        val wear = window.slice()
        assertFalse(Libre2Gen1Checkpoint.writeBluetoothRoster(shortArrayOf(256), wear))
        assertFalse(Libre2Gen1Checkpoint.writeBluetoothRoster(shortArrayOf(29), record))
        assertTrue(Libre2Gen1Checkpoint.writeBluetoothRoster(shortArrayOf(29), wear))
        assertEquals(listOf(0x55.toByte(), 29.toByte(), 0x55.toByte()), List(3) { record.get(it) })
        for (invalid in listOf(ByteArray(0), byteArrayOf(0), byteArrayOf(0xff.toByte()))) {
            val patch = ByteArray(6)
            assertFalse(Libre2Gen1Checkpoint.writeBluetoothBackup(invalid, 42, patch))
            assertEquals(-1L, Libre2Gen1Checkpoint.consumeBluetoothBackup(invalid, patch))
            assertFalse(Libre2Gen1Checkpoint.writeInfoRecord(invalid, ByteArray(16), IntArray(0)))
            assertFalse(Libre2Gen1Checkpoint.test(invalid, ByteArray(16)))
        }
    }

    @Test
    fun rawArchiveRejectsInvalidPathsAndOversizedInputs() {
        for (path in listOf(ByteArray(0), byteArrayOf(0), byteArrayOf(0xff.toByte()))) {
            assertArrayEquals(intArrayOf(0, 0, 0), Libre2Gen1RawHistoryFile.apply(path, ByteArray(0)))
        }
        assertArrayEquals(intArrayOf(0, 0, 0),
            Libre2Gen1RawHistoryFile.apply("unused".encodeToByteArray(), ByteArray(12 * 100001)))
    }

    @Test
    fun streamHistoryCursorCommitPublishesEndWithoutOverwritingEstablishedStart() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val data = ByteBuffer.allocateDirect(12).order(ByteOrder.LITTLE_ENDIAN)
        data.putInt(4, 0x11223344)
        data.putShort(8, 2)
        data.putShort(10, 0x5678)
        val words = shortArrayOf(0, 8, 2, 4, 3, 0, 1)
        val original = List(12) { data.get(it) }
        assertFalse(processor.writeRecord(words.copyOf().also { it[2] = 1 }, data))
        assertFalse(processor.writeRecord(words.copyOf().also { it[1] = 2 }, data))
        assertFalse(processor.writeRecord(words, data.asReadOnlyBuffer()))
        assertEquals(original, List(12) { data.get(it) })
        assertTrue(processor.writeRecord(words, data))
        assertEquals(3, data.getInt(0))
        assertEquals(4.toShort(), data.getShort(8))
        assertTrue(processor.writeRecord(shortArrayOf(0, 8, 4, 6, 5, 0, 1), data))
        assertEquals(3, data.getInt(0))
        assertEquals(6.toShort(), data.getShort(8))
        assertEquals(0x11223344, data.getInt(4))
        assertEquals(0x5678.toShort(), data.getShort(10))
    }

    @Test
    fun historyAndPollWritersPreserveNeighbors() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        for (size in listOf(1, 2, 4, 12, 20, 32)) {
            val store = ByteBuffer.allocateDirect(size + 4).order(ByteOrder.LITTLE_ENDIAN)
            store.putShort(0, 123)
            store.putShort(size + 2, 321)
            val window = store.duplicate()
            window.position(2)
            window.limit(size + 2)
            val slot = window.slice()
            val values = ShortArray((size + 1) / 2) { (0xcafe + it).toShort() }
            assertTrue(processor.writeRecord(values, slot))
            repeat(size) { index ->
                assertEquals((values[index / 2].toInt() ushr (8 * (index % 2))).toByte(), store.get(index + 2))
            }
            assertEquals(123.toShort(), store.getShort(0))
            assertEquals(321.toShort(), store.getShort(size + 2))
            assertFalse(processor.writeRecord(values, slot.asReadOnlyBuffer()))
        }
    }

    @Test
    fun newSensorInfoDefaultsMatchLegacyBinaryRecord() {
        val directory = Files.createTempDirectory("gen1-info")
        try {
            val path = directory.resolve("info.dat")
            val encoded = path.toString().encodeToByteArray()
            val offsets = intArrayOf(0, 4, 8, 10, 12, 16, 20, 32, 42)
            val seed = ByteArray(64) { 0x55.toByte() }
            val uid = intArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
            val patch = intArrayOf(9, 10, 0x30, 12, 13, 14)
            val explicit = intArrayOf(21, 22, 23, 24, 25, 26)
            val start = 1700000000
            for (bluetoothStart in listOf(0, 97812, 1700000123)) {
                for (hasExplicit in listOf(false, true)) {
                    val fields = IntArray(35)
                    offsets.copyInto(fields)
                    fields[9] = start
                    fields[10] = 900
                    fields[11] = 60
                    fields[12] = 20160
                    fields[13] = bluetoothStart
                    uid.copyInto(fields, 14)
                    patch.copyInto(fields, 22)
                    if (hasExplicit) explicit.copyInto(fields, 28)
                    fields[34] = if (hasExplicit) 1 else 0
                    val legacy = fields.copyOf(34)
                    legacy[13] = if (bluetoothStart == 0) start else bluetoothStart
                    if (!hasExplicit) {
                        patch.copyInto(legacy, 28, 0, 4)
                        legacy[32] = 0
                        legacy[33] = 0
                    }
                    assertTrue(Libre2Gen1Checkpoint.writeInfoRecord(encoded, seed.copyOf(), legacy))
                    val expected = Files.readAllBytes(path)
                    assertTrue(Libre2Gen1Checkpoint.writeInfoRecord(encoded, seed.copyOf(), fields))
                    val actual = Files.readAllBytes(path)
                    assertArrayEquals(expected, actual)
                    val view = ByteBuffer.wrap(actual).order(ByteOrder.nativeOrder())
                    assertEquals(legacy[13], view.getInt(16))
                    assertEquals(6, view.getInt(42))
                    assertEquals(0x55.toByte(), actual[63])
                }
            }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun checkpointAndInfoPublicationRejectMalformedWritesWithoutReplacingExistingFiles() {
        val directory = Files.createTempDirectory("gen1-bounded-files")
        try {
            val path = directory.resolve("info.dat")
            val encoded = path.toString().encodeToByteArray()
            val seed = ByteArray(64) { 0x55.toByte() }
            val fields = IntArray(35)
            intArrayOf(0,4,8,10,12,16,20,32,42).copyInto(fields)
            fields[9] = 1700000000
            fields[10] = 900
            fields[11] = 60
            fields[12] = 20160
            assertTrue(Libre2Gen1Checkpoint.writeInfoRecord(encoded, seed, fields))
            val saved = Files.readAllBytes(path)
            assertArrayEquals(ByteArray(64) { 0x55.toByte() }, seed)
            for ((index, value) in listOf(1 to 2, 8 to 60, 11 to 65536, 22 to 256)) {
                assertFalse(Libre2Gen1Checkpoint.writeInfoRecord(encoded, seed, fields.copyOf().also { it[index] = value }))
                assertArrayEquals(saved, Files.readAllBytes(path))
            }
            val current = directory.resolve("state20261130140000")
            val next = directory.resolve("state20261130150000")
            assertTrue(Libre2Gen1Checkpoint.test(current.toString().encodeToByteArray(), byteArrayOf(1)))
            assertFalse(Libre2Gen1Checkpoint.test(next.toString().encodeToByteArray(), ByteArray(16385)))
            assertEquals(current.fileName.toString(), Files.readString(directory.resolve("state.lnk")))
            assertFalse(Files.exists(next))
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun resolvedPublicationAndInvalidCalibrationPreserveOriginalGlucose() {
        fun publication(resolved: Boolean, slope: Double): Long {
            val words = ShortArray(Libre2Gen1ReadingResult.PUBLICATION_LIFECYCLE_WORDS)
            words[0] = 100
            words[7] = 5000
            words[44] = 1
            words[45] = 1
            words[46] = 1
            words[51] = if (resolved) 1 else 0
            val bits = slope.toRawBits()
            for (i in 0 until 4) words[30+i] = (bits ushr (16*i)).toShort()
            Libre2Gen1ReadingResult.packPublicationLifecycle(words)
            assertEquals(1, words[43].toInt())
            return (words[21].toLong() and 0xffffL) or ((words[22].toLong() and 0xffffL) shl 16)
        }
        assertEquals(2000L, publication(false, 2.0))
        assertEquals(1000L, publication(true, 2.0))
        assertEquals(1000L, publication(false, -2.0))
        assertEquals(1000L, publication(false, Double.POSITIVE_INFINITY))
    }

    @Test
    fun historyBatchPreservesBleAndRejectsConflictsBeforeAnyWrite() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val storage = ByteBuffer.allocateDirect(4 * 16).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until storage.capacity()) storage.put(i, 0)
        storage.putInt(16, 1700000000)
        storage.putShort(24, 1200)
        storage.putShort(26, 0x4000)
        for (i in 0 until 4) storage.putInt(16 * i + 12, 0x11223344)
        fun bytes() = ByteArray(storage.capacity()) { storage.get(it) }
        fun packet(vararg positions: Int): ShortArray {
            val words = ShortArray(Libre2Gen1ScanHistory.HISTORY_BATCH_WORDS)
            words[0] = positions.size.toShort()
            words[1] = 12
            words[2] = 16
            words[3] = 10
            positions.forEachIndexed { index, position ->
                val row = 4 + 7 * index
                words[row] = position.toShort()
                words[row + 1] = 1700000000.toShort()
                words[row + 2] = (1700000000 ushr 16).toShort()
                words[row + 3] = (position * 15).toShort()
                words[row + 4] = 1100
                words[row + 5] = 1200
            }
            return words
        }
        val original = bytes()
        assertFalse(processor.writeRecord(packet(10, 11), storage))
        assertArrayEquals(original, bytes())
        assertFalse(processor.writeRecord(packet(10, 14), storage))
        assertArrayEquals(original, bytes())
        assertFalse(processor.writeRecord(packet(10, 10), storage))
        assertArrayEquals(original, bytes())
        assertTrue(processor.writeRecord(packet(10, 13), storage))
        assertEquals(1700000000, storage.getInt(0))
        assertEquals(150.toShort(), storage.getShort(4))
        assertEquals(1200.toShort(), storage.getShort(8))
        assertEquals(195.toShort(), storage.getShort(52))
        assertArrayEquals(original.copyOfRange(16, 48), bytes().copyOfRange(16, 48))
        for (i in 0 until 4) assertEquals(0x11223344, storage.getInt(16 * i + 12))
    }

    @Test
    fun historyBatchAllowsDuplicateNewSlotsAndRejectsNonDivisibleCapacityWithoutMutation() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val stride = 12
        val words = ShortArray(Libre2Gen1ScanHistory.HISTORY_BATCH_WORDS)
        words[0] = 2
        words[1] = 12
        words[2] = stride.toShort()
        words[3] = 10
        val timestamp = 1700000000
        for (index in 0 until 2) {
            val row = 4 + 7 * index
            words[row] = 13
            words[row + 1] = timestamp.toShort()
            words[row + 2] = (timestamp ushr 16).toShort()
            words[row + 3] = 195
            words[row + 4] = 1000
            words[row + 5] = (1100 + index).toShort()
            words[row + 6] = 0
        }

        val storage = ByteBuffer.allocateDirect(4 * stride).order(ByteOrder.LITTLE_ENDIAN)
        assertTrue(processor.writeRecord(words, storage))
        val target = 3 * stride
        assertEquals(timestamp, storage.getInt(target))
        assertEquals(1101.toShort(), storage.getShort(target + 8))

        val malformed = ByteBuffer.allocateDirect(stride + 1).order(ByteOrder.LITTLE_ENDIAN)
        val before = ByteArray(malformed.capacity()) { malformed.get(it) }
        assertFalse(processor.writeRecord(words.copyOf().also { it[0] = 1 }, malformed))
        assertArrayEquals(before, ByteArray(malformed.capacity()) { malformed.get(it) })
    }

    @Test
    fun resolvedHistoryBatchKeepsBleAndReportsOnlyActuallyWrittenRows() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val storage = ByteBuffer.allocateDirect(64).order(ByteOrder.LITTLE_ENDIAN)
        storage.putInt(16, 1700000000)
        storage.putShort(24, 1200)
        storage.putShort(26, 0x4000)
        for (i in 0 until 4) storage.putInt(i * 16 + 12, 0x11223344)
        val words = ShortArray(Libre2Gen1ScanHistory.HISTORY_BATCH_WORDS)
        words[0] = 5
        words[1] = 12
        words[2] = 16
        words[3] = 10
        listOf(10, 11, 10, 13, 13).forEachIndexed { index, position ->
            val row = 4 + index * 7
            words[row] = position.toShort()
            words[row + 1] = 1700000000.toShort()
            words[row + 2] = (1700000000 ushr 16).toShort()
            words[row + 3] = (position * 15).toShort()
            words[row + 4] = 1000
            words[row + 5] = (1100 + index).toShort()
        }
        fun bytes() = ByteArray(storage.capacity()) { storage.get(it) }
        val before = bytes()
        assertEquals(-1L, processor.writeHistoryResolved(words.copyOf().also { it[32] = 14 }, storage))
        assertEquals(-1L, processor.writeHistoryResolved(words, storage.asReadOnlyBuffer()))
        assertArrayEquals(before, bytes())
        assertEquals(25L, processor.writeHistoryResolved(words, storage))
        assertEquals(1100.toShort(), storage.getShort(8))
        assertEquals(1200.toShort(), storage.getShort(24))
        assertEquals(0x4000.toShort(), storage.getShort(26))
        assertEquals(1104.toShort(), storage.getShort(56))
        for (i in 0 until 4) assertEquals(0x11223344, storage.getInt(i * 16 + 12))
    }

    @Test
    fun existingHistoryConflictMatchesNativeGlucoseValidityBounds() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val candidateTime = 1700000000
        fun packet() = ShortArray(Libre2Gen1ScanHistory.HISTORY_BATCH_WORDS).also { words ->
            words[0] = 1
            words[1] = 11
            words[2] = 16
            words[3] = 10
            val row = 4
            words[row] = 10
            words[row + 1] = candidateTime.toShort()
            words[row + 2] = (candidateTime ushr 16).toShort()
            words[row + 3] = 150
            words[row + 4] = 0
            words[row + 5] = 1000
            words[row + 6] = 0
        }
        fun storage(time: Long, value: Int) =
            ByteBuffer.allocateDirect(16).order(ByteOrder.LITTLE_ENDIAN).also { data ->
                data.putInt(0, time.toInt())
                data.putShort(4, 0)
                data.putShort(8, value.toShort())
                data.putShort(10, 0)
            }
        fun bytes(data: ByteBuffer) = ByteArray(data.capacity()) { data.get(it) }
        data class ExistingRow(val time: Long, val value: Int, val valid: Boolean)
        val cases = listOf(
            ExistingRow(1598911201L, 381, true),
            ExistingRow(1598911200L, 381, false),
            ExistingRow(2145909599L, 5019, true),
            ExistingRow(2145909600L, 5019, false),
            ExistingRow(1700000000L, 381, true),
            ExistingRow(1700000000L, 380, false),
            ExistingRow(1700000000L, 5019, true),
            ExistingRow(1700000000L, 5020, false),
        )
        for (case in cases) {
            val expectedWrite = !case.valid
            val batch = storage(case.time, case.value)
            val batchBefore = bytes(batch)
            assertEquals(expectedWrite, processor.writeRecord(packet(), batch))
            if (expectedWrite) {
                assertEquals(candidateTime, batch.getInt(0))
                assertEquals(1000.toShort(), batch.getShort(8))
            } else {
                assertArrayEquals(batchBefore, bytes(batch))
            }

            val resolved = storage(case.time, case.value)
            val resolvedBefore = bytes(resolved)
            assertEquals(if (expectedWrite) 1L else 0L,
                processor.writeHistoryResolved(packet(), resolved))
            if (expectedWrite) {
                assertEquals(candidateTime, resolved.getInt(0))
                assertEquals(1000.toShort(), resolved.getShort(8))
            } else {
                assertArrayEquals(resolvedBefore, bytes(resolved))
            }
        }
    }

    @Test
    fun resolvedHistoryBatchSupportsThirtyTwoRowsAndTwelveByteStride() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        val stride = 12
        val storage = ByteBuffer.allocateDirect(32 * stride).order(ByteOrder.LITTLE_ENDIAN)
        val words = ShortArray(Libre2Gen1ScanHistory.HISTORY_BATCH_WORDS)
        words[0] = 32
        words[1] = 0
        words[2] = stride.toShort()
        words[3] = 0
        val timestamp = 1700000000
        for (index in 0 until 32) {
            val row = 4 + 7 * index
            words[row] = index.toShort()
            words[row + 1] = timestamp.toShort()
            words[row + 2] = (timestamp ushr 16).toShort()
            words[row + 3] = index.toShort()
            words[row + 4] = 1000
            words[row + 5] = (1100 + index).toShort()
            words[row + 6] = 0
        }

        assertEquals(0xffff_ffffL, processor.writeHistoryResolved(words, storage))
        for (index in 0 until 32) {
            assertEquals(timestamp, storage.getInt(index * stride))
            assertEquals((1100 + index).toShort(), storage.getShort(index * stride + 8))
        }

        val malformed = ByteBuffer.allocateDirect(stride + 1).order(ByteOrder.LITTLE_ENDIAN)
        val before = ByteArray(malformed.capacity()) { malformed.get(it) }
        assertEquals(-1L,
            processor.writeHistoryResolved(words.copyOf().also { it[0] = 1 }, malformed))
        assertArrayEquals(before, ByteArray(malformed.capacity()) { malformed.get(it) })
    }

    @Test
    fun provisioningRequiresMatchingGen1IdentityAndWear() {
        val uid = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        val patch = byteArrayOf(0, 0, 0x32, 0, 0, 0)
        val serial = checkNotNull(Libre2Gen1RecordLifecycle.sensorSerial(uid, patch))
        val wear = 21 * 24 * 60
        assertEquals(43, Libre2Gen1Checkpoint.bluetoothReservationHalfDays(uid, patch, serial, 0xffffffffL, wear))
        assertEquals(-1, Libre2Gen1Checkpoint.bluetoothReservationHalfDays(uid, patch, serial, 0x100000000L, wear))
        assertEquals(-1, Libre2Gen1Checkpoint.bluetoothReservationHalfDays(uid, patch, serial, 40L, wear - 1))
        val otherUid = uid.copyOf().also { it[0] = 9 }
        assertEquals(-1, Libre2Gen1Checkpoint.bluetoothReservationHalfDays(otherUid, patch, serial, 40L, wear))
        assertEquals(-1, Libre2Gen1Checkpoint.bluetoothReservationHalfDays(uid, byteArrayOf(), serial, 40L, wear))
    }

    @Test
    fun gen1RadioResetWritesOnlyTheStreamingStatusByte() {
        val record = ByteBuffer.allocateDirect(3)
        record.put(0, 42)
        record.put(1, 1)
        record.put(2, 43)
        val window = record.duplicate()
        window.position(1)
        window.limit(2)
        val status = window.slice()
        assertFalse(Libre2Gen1Checkpoint.resetBluetoothRecord(status.asReadOnlyBuffer()))
        assertFalse(Libre2Gen1Checkpoint.resetBluetoothRecord(record))
        assertEquals(1.toByte(), record.get(1))
        assertTrue(Libre2Gen1Checkpoint.resetBluetoothRecord(status))
        assertEquals(0.toByte(), record.get(1))
        assertEquals(42.toByte(), record.get(0))
        assertEquals(43.toByte(), record.get(2))
    }

    @Test
    fun failedOrStaleActivationLeavesSharedRecordUnchanged() {
        val directory = Files.createTempDirectory("gen1-activation")
        try {
            val backup = directory.resolve("bluetooth.bak")
            val path = backup.toString().encodeToByteArray()
            val clock = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).putInt(0, 40)
            val fields = ByteBuffer.allocateDirect(10).order(ByteOrder.nativeOrder()).putInt(0, 6)
            val original = byteArrayOf(1, 2, 3, 4, 5, 6)
            val patch = byteArrayOf(9, 8, 7, 6, 5, 4)
            original.forEachIndexed { i, byte -> fields.put(4 + i, byte) }

            assertFalse(Libre2Gen1Checkpoint.updateBluetoothRecord(
                directory.resolve("missing/bluetooth.bak").toString().encodeToByteArray(), clock, fields, 41, patch,
            ))
            assertEquals(40, clock.getInt(0))
            assertFalse(Libre2Gen1Checkpoint.updateBluetoothRecord(path, clock.asReadOnlyBuffer(), fields, 41, patch))
            assertFalse(Files.exists(backup))
            assertTrue(Libre2Gen1Checkpoint.updateBluetoothRecord(path, clock, fields, 41, patch))
            assertFalse(Libre2Gen1Checkpoint.restoreBluetoothRecord(path, clock, fields.asReadOnlyBuffer(), 41))
            assertFalse(Libre2Gen1Checkpoint.restoreBluetoothRecord(path, clock, fields, 42))
            assertEquals(41, clock.getInt(0))
            assertArrayEquals(patch, ByteArray(6) { fields.get(4 + it) })

            assertTrue(Libre2Gen1Checkpoint.restoreBluetoothRecord(path, clock, fields, 41))
            assertEquals(40, clock.getInt(0))
            assertArrayEquals(original, ByteArray(6) { fields.get(4 + it) })
            assertFalse(Files.exists(backup))
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun checkpointReaderRejectsMalformedRequestsWithoutStaleSuccess() {
        Libre2Gen1Checkpoint.readState(ShortArray(0))
        val short = shortArrayOf(1024, 1)
        Libre2Gen1Checkpoint.readState(short)
        assertEquals(listOf(0.toShort(), 0.toShort()), short.toList())
        for (invalidLength in listOf(0, -1, 1025)) {
            val words = ShortArray(Libre2Gen1Checkpoint.READ_MESSAGE_WORDS)
            words[0] = invalidLength.toShort()
            words[words.lastIndex] = 1
            Libre2Gen1Checkpoint.readState(words)
            assertEquals(0, words[0].toInt())
            assertEquals(0, words.last().toInt())
        }
        for (invalidByte in listOf(0, 255)) {
            val words = ShortArray(Libre2Gen1Checkpoint.READ_MESSAGE_WORDS)
            words[0] = 1
            words[1] = invalidByte.toShort()
            words[words.lastIndex] = 1
            Libre2Gen1Checkpoint.readState(words)
            assertEquals(0, words[0].toInt())
            assertEquals(0, words.last().toInt())
        }
    }

    @Test
    fun checkpointReaderRestoresCurrentAndCompactsLegacyFiles() {
        val directory = Files.createTempDirectory("gen1-read-state")
        try {
            val state = directory.resolve("state2026-11-29-09:00:00")
            val link = directory.resolve("state.lnk")
            val path = directory.toString().encodeToByteArray()
            fun read(): ShortArray {
                val words = ShortArray(Libre2Gen1Checkpoint.READ_MESSAGE_WORDS)
                words[0] = path.size.toShort()
                path.forEachIndexed { index, value -> words[1 + index] = value.toShort() }
                Libre2Gen1Checkpoint.reader().accept(words)
                return words
            }
            fun unpack(words: ShortArray): ByteBuffer {
                val data = ByteBuffer.allocate(16384).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until 8192) data.putShort(i * 2, words[1025 + i])
                return data
            }
            fun file(size: Int, messageAt: Int, messageSize: Int): ByteArray =
                ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply {
                    putInt(0, messageAt)
                    putInt(12, 1)
                    putInt(messageAt, messageSize)
                    for (i in 0 until minOf(messageSize, size - messageAt - 4))
                        put(messageAt + 4 + i, (i and 255).toByte())
                }.array()
            Files.writeString(link, state.fileName.toString())
            Files.write(state, file(16384, 16, 1248))
            val current = read()
            assertEquals(state.fileName.toString().length, current[0].toInt())
            assertEquals(1, current.last().toInt())
            assertArrayEquals(Files.readAllBytes(state), unpack(current).array())
            Files.write(state, file(32768, 20000, 1248))
            val legacy = read()
            assertEquals(1, legacy.last().toInt())
            val compact = unpack(legacy)
            assertEquals(16, compact.getInt(0))
            assertEquals(1, compact.getInt(12))
            assertEquals(1248, compact.getInt(16))
            assertArrayEquals(ByteArray(1248) { it.toByte() }, ByteArray(1248) { compact.get(20 + it) })
            Files.write(state, file(32768, 16, 17000))
            val oversized = read()
            assertEquals(0, oversized[0].toInt())
            assertEquals(0, oversized.last().toInt())
            Files.write(state, file(128, 16, 200))
            assertEquals(0, read()[0].toInt())
            Files.writeString(link, "info.dat")
            Files.write(directory.resolve("info.dat"), file(128, 16, 20))
            assertEquals(0, read()[0].toInt())
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun nfcRecoverySelectsAllActionsAndDefersFutureIncompatibleState() {
        val lifecycle = Libre2Gen1RecordLifecycle
        fun verify(empty: Int, compatible: Int, legacy: Int, saved: Long, now: Long, action: Int) {
            val words = ShortArray(lifecycle.RECOVERY_MESSAGE_WORDS)
            words[0] = empty.toShort()
            words[1] = compatible.toShort()
            words[2] = legacy.toShort()
            words[3] = saved.toShort()
            words[4] = (saved ushr 16).toShort()
            words[5] = now.toShort()
            words[6] = (now ushr 16).toShort()
            words[7] = -1
            words[8] = -1
            val inputs = words.copyOfRange(0, 7)
            lifecycle.selectNfcStateRecovery(words)
            assertEquals(action, words[7].toInt())
            assertEquals(1, words[8].toInt())
            assertArrayEquals(inputs, words.copyOfRange(0, 7))
        }
        verify(1, 0, 0, 0, 0, 1)
        verify(0, 0, 0, 1000, 999, 0)
        verify(0, 0, 0, 1000, 1000, 2)
        verify(0, 0, 0, 0x80000000L, 0x7fffffffL, 0)
        verify(0, 0, 0, 0x80000000L, 0x80000000L, 2)
        verify(0, 1, 1, 1000, 0, 3)
        verify(0, 1, 0, 0, 0, 4)
        verify(0, 1, 1, 0, 1000, 0)
    }

    @Test
    fun bluetoothBackupRejectsWrongLengthsWithoutConsumingOrChangingPatch() {
        val directory = Files.createTempDirectory("gen1-backup-boundary")
        try {
            val file = directory.resolve("bluetooth.bak")
            val path = file.toString().encodeToByteArray()
            val original = ByteArray(6) { 0xAA.toByte() }
            val patch = original.copyOf()
            for (size in listOf(0, 9, 11, 64)) {
                val malformed = ByteArray(size) { 0x55 }
                Files.write(file, malformed)
                assertEquals(-1L, Libre2Gen1Checkpoint.consumeBluetoothBackup(path, patch))
                assertArrayEquals(original, patch)
                assertArrayEquals(malformed, Files.readAllBytes(file))
            }
            val savedPatch = byteArrayOf(1, 2, 0x30, 4, 5, 6)
            assertTrue(Libre2Gen1Checkpoint.writeBluetoothBackup(path, 0xffffffffL, savedPatch))
            assertEquals(-1L, Libre2Gen1Checkpoint.consumeBluetoothBackup(path, ByteArray(5)))
            assertTrue(Files.exists(file))
            assertEquals(0xffffffffL, Libre2Gen1Checkpoint.consumeBluetoothBackup(path, patch))
            assertArrayEquals(savedPatch, patch)
            assertFalse(Files.exists(file))
            assertEquals(-1L, Libre2Gen1Checkpoint.consumeBluetoothBackup(path, patch))
            assertArrayEquals(savedPatch, patch)
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun checkpointReaderAcceptsExactCompactLimitAndRejectsOneExtraByte() {
        val directory = Files.createTempDirectory("gen1-compact-boundary")
        try {
            val state = directory.resolve("state20261201120000")
            val link = directory.resolve("state.lnk")
            val path = directory.toString().encodeToByteArray()
            val limit = 16384 - 20
            Files.writeString(link, state.fileName.toString())
            fun read(): ShortArray {
                val words = ShortArray(Libre2Gen1Checkpoint.READ_MESSAGE_WORDS)
                words[0] = path.size.toShort()
                path.forEachIndexed { index, value -> words[1 + index] = value.toShort() }
                Libre2Gen1Checkpoint.readState(words)
                return words
            }
            fun write(size: Int) {
                val offset = 20000
                val data = ByteBuffer.allocate(offset + 4 + size).order(ByteOrder.LITTLE_ENDIAN)
                data.putInt(0, offset)
                data.putInt(12, 1)
                data.putInt(offset, size)
                repeat(size) { data.put(offset + 4 + it, it.toByte()) }
                Files.write(state, data.array())
            }
            write(limit)
            val ok = read()
            assertEquals(1, ok.last().toInt())
            assertEquals(state.fileName.toString().length, ok[0].toInt())
            val compact = ByteBuffer.allocate(16384).order(ByteOrder.LITTLE_ENDIAN)
            repeat(8192) { compact.putShort(it * 2, ok[1025 + it]) }
            assertEquals(16, compact.getInt(0))
            assertEquals(1, compact.getInt(12))
            assertEquals(limit, compact.getInt(16))
            assertArrayEquals(ByteArray(limit) { it.toByte() },
                ByteArray(limit) { compact.get(20 + it) })
            write(limit + 1)
            val rejected = read()
            assertEquals(0, rejected[0].toInt())
            assertEquals(0, rejected.last().toInt())
            assertTrue(Files.exists(state))
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun checkpointInvalidationDoesNotDeleteNewerStateOrUnrelatedFiles() {
        val directory = Files.createTempDirectory("gen1-invalidation")
        try {
            val old = directory.resolve("state2026-11-29-09:00:00")
            val newer = directory.resolve("state2026-11-29-10:00:00")
            val link = directory.resolve("state.lnk")
            val info = directory.resolve("info.dat")
            Files.write(info, byteArrayOf(42))
            assertTrue(Libre2Gen1Checkpoint.test(old.toString().encodeToByteArray(), byteArrayOf(1)))
            assertTrue(Libre2Gen1Checkpoint.test(newer.toString().encodeToByteArray(), byteArrayOf(2)))
            fun request(name: String): ShortArray {
                val words = ShortArray(Libre2Gen1Checkpoint.INVALIDATE_MESSAGE_WORDS)
                val path = directory.toString().encodeToByteArray()
                val encoded = name.encodeToByteArray()
                words[0] = path.size.toShort()
                words[1] = encoded.size.toShort()
                path.forEachIndexed { index, value -> words[2 + index] = value.toShort() }
                encoded.forEachIndexed { index, value -> words[1026 + index] = value.toShort() }
                words[words.lastIndex] = 1
                return words
            }
            val processor = Libre2Gen1Samples.nfcProcessor(null, null)
            fun invalidate(name: String): Int = request(name).also(processor::accept).last().toInt()
            assertEquals(2, invalidate(old.fileName.toString()))
            assertEquals(2, invalidate(""))
            assertEquals(0, invalidate("info.dat"))
            assertEquals(0, invalidate("state/../info.dat"))
            assertTrue(Files.exists(newer))
            assertEquals(newer.fileName.toString(), Files.readString(link))
            assertEquals(1, invalidate(newer.fileName.toString()))
            assertFalse(Files.exists(link))
            assertFalse(Files.exists(newer))
            assertEquals(1, invalidate(newer.fileName.toString()))
            assertArrayEquals(byteArrayOf(42), Files.readAllBytes(info))
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun checkpointPublicationRejectsReservedAndUnrelatedNames() {
        val directory = Files.createTempDirectory("gen1-invalid-publication")
        try {
            val state = directory.resolve("state20261130140000")
            val link = directory.resolve("state.lnk")
            assertTrue(Libre2Gen1Checkpoint.test(state.toString().encodeToByteArray(), byteArrayOf(1)))
            for (name in listOf("state.lnk", "info.dat", "unrelated")) {
                assertFalse(Libre2Gen1Checkpoint.test(directory.resolve(name).toString().encodeToByteArray(), byteArrayOf(2)))
            }
            assertEquals(state.fileName.toString(), Files.readString(link))
            assertArrayEquals(byteArrayOf(1), Files.readAllBytes(state))
            assertFalse(Files.exists(directory.resolve("info.dat")))
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun checkpointPublicationRetiresOldStateOnlyAfterSuccess() {
        val directory = Files.createTempDirectory("gen1-checkpoint")
        try {
            val old = directory.resolve("state20261129090000")
            val next = directory.resolve("state20261129100000")
            val link = directory.resolve("state.lnk")
            val first = byteArrayOf(1, 2, 3)
            val second = byteArrayOf(4, 5, 6)
            fun save(path: java.nio.file.Path, bytes: ByteArray) =
                Libre2Gen1Checkpoint.test(path.toString().encodeToByteArray(), bytes)

            assertTrue(save(old, first))
            assertFalse(save(next, ByteArray(0)))
            assertTrue(Files.exists(old))
            assertEquals(old.fileName.toString(), Files.readString(link))
            assertTrue(save(next, second))
            assertFalse(Files.exists(old))
            assertArrayEquals(second, Files.readAllBytes(next))
            assertEquals(next.fileName.toString(), Files.readString(link))
            assertTrue(save(next, first))
            assertArrayEquals(first, Files.readAllBytes(next))

            val unrelated = directory.resolve("info.dat")
            Files.write(unrelated, second)
            Files.writeString(link, unrelated.fileName.toString())
            assertTrue(save(next, first))
            assertArrayEquals(second, Files.readAllBytes(unrelated))
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun loginReservationMatchesLegacyPayloadAndOnlyAdvancesOnSuccess() {
        fun hex(value: String) = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val counter = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).putInt(0, 5000)
        val uid = hex("eacc040200a407e0")
        val patch = hex("9d083001b531")
        val activatedAt = 1617028422L
        assertEquals(null, Libre2Gen1Login.reserve(uid, patch, -1, counter))
        assertEquals(null, Libre2Gen1Login.reserve(uid, patch.copyOf(5), activatedAt, counter))
        assertEquals(null, Libre2Gen1Login.reserve(uid, patch, activatedAt, counter.asReadOnlyBuffer()))
        assertEquals(5000, counter.getInt(0))
        assertArrayEquals(hex("cebd241507cda9dfca0c314a"), Libre2Gen1Login.reserve(uid, patch, activatedAt, counter))
        assertEquals(5001, counter.getInt(0))
        counter.putInt(0, -1)
        assertTrue(Libre2Gen1Login.reserve(uid, patch, activatedAt, counter) != null)
        assertEquals(0, counter.getInt(0))
    }

    @Test
    fun scanRewindUsesCommittedRowsAndBleBoundary() {
        val words = ShortArray(Libre2Gen1ScanHistory.SCAN_COMMIT_MESSAGE_WORDS)
        words[2] = 1
        words[3] = 120
        words[4] = 75 // A previous cursor snapshot must not limit the rewind target.
        words[5] = 2
        words[6] = 140
        words[7] = 100
        Libre2Gen1ScanHistory.planScanCommit(words)
        assertEquals(100, words[38].toInt())
        assertEquals(1, words[40].toInt())
        assertEquals(120, words[41].toInt())
        assertEquals(1, words[42].toInt())

        words[5] = 0
        Libre2Gen1ScanHistory.planScanCommit(words)
        assertEquals(0, words[40].toInt())
    }
    @Test
    fun prepareStreamingRetriesOnlyChangedRecordsAndStopsAfterThreeChanges() {
        val uid = lifecycleTestUid()
        val patch = lifecycleTestPatch()
        val createFlags = mutableListOf<Boolean>()
        val outcomes = listOf(1, 1, 0)
        var calls = 0

        val saved = Libre2Gen1RecordLifecycle.prepareStreaming(uid, patch, 1617028422L) { serial, wear, create ->
            assertTrue(serial.matches(Regex("[0-9A-F]{4}-[37][0-9ACDEFGHJKLMNPQRTUVWXYZ]{10}")))
            assertEquals(20160, wear)
            createFlags += create
            outcomes[calls++]
        }

        assertTrue(saved)
        assertEquals(listOf(false, true, false), createFlags)
        assertEquals(3, calls)

        val stuckFlags = mutableListOf<Boolean>()
        var stuckCalls = 0
        val stuck = Libre2Gen1RecordLifecycle.prepareStreaming(uid, patch, 1617028422L) { _, _, create ->
            stuckFlags += create
            stuckCalls++
            1
        }
        assertFalse(stuck)
        assertEquals(listOf(false, true, false), stuckFlags)
        assertEquals(3, stuckCalls)
    }

    @Test
    fun prepareStreamingUsesSingleAndTwoStepRecoveryWithoutExtraRetries() {
        val uid = lifecycleTestUid()
        val patch = lifecycleTestPatch()
        val expectedSerial = Libre2Gen1RecordLifecycle.sensorSerial(uid, patch)
        val cases = listOf(
            Triple(listOf(0), listOf(false), true),
            Triple(listOf(1, 0), listOf(false, true), true),
            Triple(listOf(-1), listOf(false), false),
            Triple(listOf(2), listOf(false), false),
        )

        for ((outcomes, expectedCreate, expectedResult) in cases) {
            var calls = 0
            val createFlags = mutableListOf<Boolean>()
            val result = Libre2Gen1RecordLifecycle.prepareStreaming(uid, patch, 1617028422L) { serial, wear, create ->
                assertEquals(expectedSerial, serial)
                assertEquals(20160, wear)
                createFlags += create
                outcomes[calls++]
            }

            assertEquals(expectedResult, result)
            assertEquals(expectedCreate, createFlags)
            assertEquals(outcomes.size, calls)
        }
    }

    @Test
    fun prepareStreamingRejectsInvalidTimeAndIdentityBeforeReservation() {
        val uid = lifecycleTestUid()
        val patch = lifecycleTestPatch()
        val invalidGen2 = patch.copyOf().apply { this[2] = 0x39.toByte() }
        val invalid = listOf(
            Triple(uid, patch, -1L),
            Triple(uid, patch, 0x1_0000_0000L),
            Triple(uid.copyOf(7), patch, 1L),
            Triple(uid, patch.copyOf(5), 1L),
            Triple(uid, invalidGen2, 1L),
        )
        var calls = 0
        for ((candidateUid, candidatePatch, enabledAt) in invalid) {
            assertFalse(Libre2Gen1RecordLifecycle.prepareStreaming(candidateUid, candidatePatch, enabledAt) { _, _, _ ->
                calls++
                0
            })
        }
        assertEquals(0, calls)

        for (enabledAt in listOf(0L, 0xffffffffL)) {
            assertTrue(Libre2Gen1RecordLifecycle.prepareStreaming(uid, patch, enabledAt) { _, wear, create ->
                assertEquals(20160, wear)
                assertFalse(create)
                0
            })
        }
    }

    @Test
    fun enableStreamingUsesOneTimestampAndStoresTheValidatedAddress() {
        val uid = lifecycleTestUid()
        val patch = lifecycleTestPatch()
        val enabledAt = 1617028422L
        var timestampCalls = 0
        var prepareCalls = 0
        var exchangeCalls = 0
        var finishCalls = 0
        var rollbackCalls = 0
        var storeAddressCalls = 0
        var preparedSerial: String? = null

        val result = Libre2Gen1RecordLifecycle.enableStreaming(
            uid = uid,
            patch = patch,
            timestamp = {
                timestampCalls++
                enabledAt
            },
            prepare = { serial, at, wear, create ->
                prepareCalls++
                preparedSerial = serial
                assertEquals(enabledAt, at)
                assertEquals(20160, wear)
                assertFalse(create)
                0
            },
            exchange = { payload ->
                exchangeCalls++
                assertTrue(payload.isNotEmpty())
                byteArrayOf(1, 2, 3, 4, 5, 6)
            },
            finish = { serial, at, enabled, address ->
                finishCalls++
                assertEquals(preparedSerial, serial)
                assertEquals(enabledAt, at)
                assertTrue(enabled)
                assertEquals("06:05:04:03:02:01", address)
                true
            },
            rollback = { _, _ ->
                rollbackCalls++
            },
            storeAddress = {
                storeAddressCalls++
                true
            },
        )

        assertEquals(Libre2Gen1RecordLifecycle.StreamingResult.ENABLED, result)
        assertEquals(1, timestampCalls)
        assertEquals(1, prepareCalls)
        assertEquals(1, exchangeCalls)
        assertEquals(1, finishCalls)
        assertEquals(0, rollbackCalls)
        assertEquals(1, storeAddressCalls)
    }

    @Test
    fun enableStreamingFailurePathsKeepCleanupAndRollbackSeparate() {
        val uid = lifecycleTestUid()
        val patch = lifecycleTestPatch()
        val enabledAt = 1617028422L

        var cleanupCalls = 0
        var exchangeCalls = 0
        var rollbackCalls = 0
        var storeAddressCalls = 0
        val unavailable = Libre2Gen1RecordLifecycle.enableStreaming(
            uid, patch,
            timestamp = { enabledAt },
            prepare = { _, _, _, _ -> 2 },
            exchange = {
                exchangeCalls++
                null
            },
            finish = { _, _, enabled, address ->
                cleanupCalls++
                assertFalse(enabled)
                assertEquals(null, address)
                false
            },
            rollback = { _, _ ->
                rollbackCalls++
            },
            storeAddress = {
                storeAddressCalls++
                true
            },
        )
        assertEquals(Libre2Gen1RecordLifecycle.StreamingResult.RECORD_UNAVAILABLE, unavailable)
        assertEquals(1, cleanupCalls)
        assertEquals(0, exchangeCalls)
        assertEquals(0, rollbackCalls)
        assertEquals(0, storeAddressCalls)

        var commandFinishCalls = 0
        var commandRollbackCalls = 0
        val commandFailed = Libre2Gen1RecordLifecycle.enableStreaming(
            uid, patch,
            timestamp = { enabledAt },
            prepare = { _, _, _, _ -> 0 },
            exchange = { byteArrayOf(1, 2, 3, 4, 5) },
            finish = { _, _, _, _ ->
                commandFinishCalls++
                false
            },
            rollback = { _, _ ->
                commandRollbackCalls++
            },
            storeAddress = { true },
        )
        assertEquals(Libre2Gen1RecordLifecycle.StreamingResult.COMMAND_FAILED, commandFailed)
        assertEquals(0, commandFinishCalls)
        assertEquals(1, commandRollbackCalls)

        var saveRollbackCalls = 0
        val recordNotSaved = Libre2Gen1RecordLifecycle.enableStreaming(
            uid, patch,
            timestamp = { enabledAt },
            prepare = { _, _, _, _ -> 0 },
            exchange = { byteArrayOf(1, 2, 3, 4, 5, 6) },
            finish = { _, _, enabled, address ->
                assertTrue(enabled)
                assertEquals("06:05:04:03:02:01", address)
                false
            },
            rollback = { _, _ ->
                saveRollbackCalls++
            },
            storeAddress = { true },
        )
        assertEquals(Libre2Gen1RecordLifecycle.StreamingResult.RECORD_NOT_SAVED, recordNotSaved)
        assertEquals(0, saveRollbackCalls)
    }

    @Test
    fun enableStreamingCanFinishWithoutPersistingTheBluetoothAddress() {
        val uid = lifecycleTestUid()
        val patch = lifecycleTestPatch()
        val result = Libre2Gen1RecordLifecycle.enableStreaming(
            uid, patch,
            timestamp = { 1617028422L },
            prepare = { _, _, _, _ -> 0 },
            exchange = { byteArrayOf(1, 2, 3, 4, 5, 6) },
            finish = { _, _, enabled, address ->
                assertTrue(enabled)
                assertEquals(null, address)
                true
            },
            rollback = { _, _ -> },
            storeAddress = { false },
        )
        assertEquals(Libre2Gen1RecordLifecycle.StreamingResult.ENABLED, result)
    }

    @Test
    fun finishBluetoothRecordRejectsOutOfRangeReservationEvenWhenDisabling() {
        val status = ByteBuffer.allocate(1)
        val address = ByteBuffer.allocate(18)
        for (invalid in listOf(-1L, 0x100000000L)) {
            assertFalse(Libre2Gen1Checkpoint.finishBluetoothRecord(20L, invalid, false, null, status, address))
            assertEquals(0, status.get(0).toInt())
        }
        assertTrue(Libre2Gen1Checkpoint.finishBluetoothRecord(20L, 0xffffffffL, false, null, status, address))
        assertEquals(2, status.get(0).toInt())
    }

    @Test
    fun finishBluetoothRecordRejectsStaleAndMalformedInputsWithoutPartialWrites() {
        val status = ByteBuffer.allocate(1)
        status.put(0, 7)
        val address = ByteBuffer.allocate(18)
        for (index in 0 until address.capacity()) address.put(index, 0x55.toByte())
        val before = ByteArray(address.capacity()) { address.get(it) }

        assertFalse(Libre2Gen1Checkpoint.finishBluetoothRecord(
            100L, 99L, true, "AA:BB:CC:DD:EE:FF", status, address))
        assertFalse(Libre2Gen1Checkpoint.finishBluetoothRecord(
            100L, 100L, true, "aa:BB:CC:DD:EE:FF", status, address))
        assertFalse(Libre2Gen1Checkpoint.finishBluetoothRecord(
            100L, 100L, true, "AA:BB:CC:DD:EE:F", status, address))
        assertFalse(Libre2Gen1Checkpoint.finishBluetoothRecord(
            100L, 100L, true, "AA:BB:CC:DD:EE:FG", status, address))

        assertEquals(7, status.get(0).toInt())
        assertArrayEquals(before, ByteArray(address.capacity()) { address.get(it) })

        assertTrue(Libre2Gen1Checkpoint.finishBluetoothRecord(
            100L, 100L, true, "AA:BB:CC:DD:EE:FF", status, address))
        assertEquals(1, status.get(0).toInt())
        assertEquals("AA:BB:CC:DD:EE:FF",
            String(ByteArray(17) { address.get(it) }, Charsets.US_ASCII))
        assertEquals(0, address.get(17).toInt())
    }

    @Test
    fun finishBluetoothRecordAllowsDisabledAndAddresslessCompletionButChecksBufferViews() {
        val status = ByteBuffer.allocate(1)
        status.put(0, 7)
        val address = ByteBuffer.allocate(18)
        for (index in 0 until address.capacity()) address.put(index, 0x55.toByte())
        val before = ByteArray(address.capacity()) { address.get(it) }

        assertTrue(Libre2Gen1Checkpoint.finishBluetoothRecord(
            10L, 99L, false, "not-an-address", status, address))
        assertEquals(2, status.get(0).toInt())
        assertArrayEquals(before, ByteArray(address.capacity()) { address.get(it) })

        status.put(0, 7)
        assertTrue(Libre2Gen1Checkpoint.finishBluetoothRecord(
            100L, 100L, true, null, status, address))
        assertEquals(1, status.get(0).toInt())
        assertArrayEquals(before, ByteArray(address.capacity()) { address.get(it) })

        val wrongStatus = ByteBuffer.allocate(2)
        val readOnlyStatus = ByteBuffer.allocate(1).asReadOnlyBuffer()
        val shortAddress = ByteBuffer.allocate(17)
        assertFalse(Libre2Gen1Checkpoint.finishBluetoothRecord(
            100L, 100L, true, null, wrongStatus, address))
        assertFalse(Libre2Gen1Checkpoint.finishBluetoothRecord(
            100L, 100L, true, null, readOnlyStatus, address))
        assertFalse(Libre2Gen1Checkpoint.finishBluetoothRecord(
            100L, 100L, true, null, status, shortAddress))
    }

    @Test
    fun finishBluetoothRecordRejectsReadOnlyAddressBufferWithoutPartialStatusWrite() {
        val status = ByteBuffer.allocate(1)
        status.put(0, 7)
        val address = ByteBuffer.allocate(18).asReadOnlyBuffer()

        assertFalse(Libre2Gen1Checkpoint.finishBluetoothRecord(
            100L, 100L, true, "AA:BB:CC:DD:EE:FF", status, address))
        assertEquals(7, status.get(0).toInt())
    }

    private fun lifecycleTestUid() = byteArrayOf(
        0xea.toByte(), 0xcc.toByte(), 0x04, 0x02, 0x00, 0xa4.toByte(), 0x07, 0xe0.toByte()
    )

    private fun lifecycleTestPatch() = byteArrayOf(
        0x9d.toByte(), 0x08, 0x30, 0x01, 0xb5.toByte(), 0x31
    )

    @Test
    fun enableStreamingNullExchangeReplyRollsBackExactlyOnceWithoutFinishing() {
        val uid = lifecycleTestUid()
        val patch = lifecycleTestPatch()
        var rollbackCalls = 0
        var finishCalls = 0
        var storeAddressCalls = 0

        val result = Libre2Gen1RecordLifecycle.enableStreaming(
            uid, patch,
            timestamp = { 1617028422L },
            prepare = { _, _, _, _ -> 0 },
            exchange = { null },
            finish = { _, _, _, _ ->
                finishCalls++
                false
            },
            rollback = { _, _ ->
                rollbackCalls++
            },
            storeAddress = {
                storeAddressCalls++
                true
            },
        )

        assertEquals(Libre2Gen1RecordLifecycle.StreamingResult.COMMAND_FAILED, result)
        assertEquals(1, rollbackCalls)
        assertEquals(0, finishCalls)
        assertEquals(0, storeAddressCalls)
    }

    @Test
    fun enableStreamingRejectsUnsupportedPatchBeforeTimestampAndNativeCallbacks() {
        val uid = lifecycleTestUid()
        val patch = lifecycleTestPatch().apply { this[2] = 0x39.toByte() }
        var timestampCalls = 0
        var prepareCalls = 0
        var exchangeCalls = 0
        var finishCalls = 0
        var rollbackCalls = 0
        var storeAddressCalls = 0

        val result = Libre2Gen1RecordLifecycle.enableStreaming(
            uid, patch,
            timestamp = {
                timestampCalls++
                1617028422L
            },
            prepare = { _, _, _, _ ->
                prepareCalls++
                0
            },
            exchange = {
                exchangeCalls++
                null
            },
            finish = { _, _, _, _ ->
                finishCalls++
                true
            },
            rollback = { _, _ ->
                rollbackCalls++
            },
            storeAddress = {
                storeAddressCalls++
                true
            },
        )

        assertEquals(Libre2Gen1RecordLifecycle.StreamingResult.UNSUPPORTED, result)
        assertEquals(0, timestampCalls)
        assertEquals(0, prepareCalls)
        assertEquals(0, exchangeCalls)
        assertEquals(0, finishCalls)
        assertEquals(0, rollbackCalls)
        assertEquals(0, storeAddressCalls)
    }


    @Test
    fun rawArchiveWritesNativeNfr1HeaderAndMergesSortedUniqueRows() {
        val directory = Files.createTempDirectory("gen1-nfr1-")
        val path = directory.resolve("nfc-raw-history.dat")
        try {
            val samples = rawArchiveSamples(
                Triple(1700000010, 10, 410),
                Triple(1700000000, 2, 400),
                Triple(1700000020, 10, 420),
                Triple(1700000030, 3, 500),
            )
            assertArrayEquals(
                intArrayOf(3, 1, 1),
                Libre2Gen1RawHistoryFile.apply(path.toString().encodeToByteArray(), samples),
            )

            val file = ByteBuffer.wrap(Files.readAllBytes(path)).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(0x3152464e, file.int)
            assertEquals(1, file.int)
            assertEquals(3, file.int)
            assertEquals(1700000000, file.int)
            assertEquals(2, file.int)
            assertEquals(400, file.int)
            assertEquals(1700000030, file.int)
            assertEquals(3, file.int)
            assertEquals(500, file.int)
            assertEquals(1700000010, file.int)
            assertEquals(10, file.int)
            assertEquals(410, file.int)
            assertEquals(0, file.remaining())
        } finally {
            Files.deleteIfExists(path)
            Files.deleteIfExists(directory)
        }
    }

    @Test
    fun rawArchiveUsesNativeExclusiveValidityBoundaries() {
        val directory = Files.createTempDirectory("gen1-nfr1-bounds-")
        val path = directory.resolve("nfc-raw-history.dat")
        try {
            val samples = rawArchiveSamples(
                Triple(1598911201, 0, 381),
                Triple(2145909599, 99999, 5019),
                Triple(1598911200, 1, 400),
                Triple(2145909600, 2, 400),
                Triple(1700000000, -1, 400),
                Triple(1700000000, 100000, 400),
                Triple(1700000000, 3, 380),
                Triple(1700000000, 4, 5020),
            )
            assertArrayEquals(
                intArrayOf(2, 0, 1),
                Libre2Gen1RawHistoryFile.apply(path.toString().encodeToByteArray(), samples),
            )
            val file = ByteBuffer.wrap(Files.readAllBytes(path)).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(0x3152464e, file.int)
            assertEquals(1, file.int)
            assertEquals(2, file.int)
            assertEquals(1598911201, file.int)
            assertEquals(0, file.int)
            assertEquals(381, file.int)
            assertEquals(2145909599, file.int)
            assertEquals(99999, file.int)
            assertEquals(5019, file.int)
            assertEquals(0, file.remaining())
        } finally {
            Files.deleteIfExists(path)
            Files.deleteIfExists(directory)
        }
    }

    @Test
    fun rawArchiveRejectsMalformedExistingFilesWithoutOverwritingThem() {
        val directory = Files.createTempDirectory("gen1-nfr1-corrupt-")
        val path = directory.resolve("nfc-raw-history.dat")
        try {
            val malformed = listOf(
                rawArchiveFile(listOf(Triple(1700000000, 1, 400)), magic = 0),
                rawArchiveFile(listOf(Triple(1700000000, 1, 400)), version = 2),
                rawArchiveFile(listOf(Triple(1700000000, 1, 400)), declaredCount = 2),
                rawArchiveFile(listOf(
                    Triple(1700000000, 2, 400),
                    Triple(1700000001, 1, 401),
                )),
                rawArchiveFile(listOf(Triple(1700000000, 1, 380))),
                rawArchiveFile(emptyList(), declaredCount = 100001),
            )
            val incoming = rawArchiveSamples(Triple(1700000100, 10, 410))
            for (bytes in malformed) {
                Files.write(path, bytes)
                assertArrayEquals(
                    intArrayOf(0, 0, 0),
                    Libre2Gen1RawHistoryFile.apply(path.toString().encodeToByteArray(), incoming),
                )
                assertArrayEquals(bytes, Files.readAllBytes(path))
            }
        } finally {
            Files.deleteIfExists(path)
            Files.deleteIfExists(directory)
        }
    }

    @Test
    fun rawArchiveKeepsExistingRowsAndDoesNotRewriteWhenEveryIdIsKnown() {
        val directory = Files.createTempDirectory("gen1-nfr1-known-")
        val path = directory.resolve("nfc-raw-history.dat")
        try {
            val existing = rawArchiveFile(listOf(Triple(1700000000, 7, 410)))
            Files.write(path, existing)
            val incoming = rawArchiveSamples(
                Triple(1700000100, 7, 420),
                Triple(1700000200, 7, 430),
            )
            assertArrayEquals(
                intArrayOf(0, 2, 1),
                Libre2Gen1RawHistoryFile.apply(path.toString().encodeToByteArray(), incoming),
            )
            assertArrayEquals(existing, Files.readAllBytes(path))
        } finally {
            Files.deleteIfExists(path)
            Files.deleteIfExists(directory)
        }
    }

    @Test
    fun rawArchiveReportsAtomicWriteFailureWithoutCreatingMissingParents() {
        val directory = Files.createTempDirectory("gen1-nfr1-write-failure-")
        val parent = directory.resolve("missing")
        val path = parent.resolve("nfc-raw-history.dat")
        try {
            assertArrayEquals(
                intArrayOf(0, 0, 0),
                Libre2Gen1RawHistoryFile.apply(
                    path.toString().encodeToByteArray(),
                    rawArchiveSamples(Triple(1700000000, 1, 400)),
                ),
            )
            assertFalse(Files.exists(parent))
            assertFalse(Files.exists(path))
        } finally {
            Files.deleteIfExists(directory)
        }
    }

    private fun rawArchiveSamples(vararg rows: Triple<Int, Int, Int>): ByteArray {
        val buffer = ByteBuffer.allocate(rows.size * 12).order(ByteOrder.LITTLE_ENDIAN)
        rows.forEach { (time, id, raw) ->
            buffer.putInt(time)
            buffer.putInt(id)
            buffer.putInt(raw)
        }
        return buffer.array()
    }

    private fun rawArchiveFile(
        rows: List<Triple<Int, Int, Int>>,
        magic: Int = 0x3152464e,
        version: Int = 1,
        declaredCount: Int = rows.size,
    ): ByteArray {
        val buffer = ByteBuffer.allocate(12 + rows.size * 12).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(magic)
        buffer.putInt(version)
        buffer.putInt(declaredCount)
        rows.forEach { (time, id, raw) ->
            buffer.putInt(time)
            buffer.putInt(id)
            buffer.putInt(raw)
        }
        return buffer.array()
    }

}
