package tk.glucodata.drivers.libre2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Libre2Gen1PipelineTests {
    @Test
    fun nfcActivationRequiresAnUnstartedFramWithValidRingsAndChecksums() {
        val processor = Libre2Gen1Samples.nfcProcessor(ShortArray(258), FloatArray(1))
        fun checksummed(vararg input: Pair<Int, Int>): ByteArray {
            val fram = ByteArray(Libre2Gen1Crypto.FRAM_SIZE)
            fram[4] = 1
            for ((index, value) in input) fram[index] = value.toByte()
            for ((start, end) in listOf(0 to 24, 24 to 320, 320 to 344)) {
                val crc = Libre2Gen2Crypto.crc16(fram, start + 2, end - start - 2)
                fram[start] = crc.toByte()
                fram[start + 1] = (crc ushr 8).toByte()
            }
            return fram
        }
        fun status(fram: ByteArray): Int {
            val offset = Libre2Gen1ReadingResult.NFC_STATUS_MESSAGE_WORDS
            val words = ShortArray(offset + fram.size / 2)
            for (index in 0 until fram.size / 2) {
                words[offset + index] = ((fram[2 * index].toInt() and 0xff) or
                    (fram[2 * index + 1].toInt() shl 8)).toShort()
            }
            processor.accept(words)
            assertEquals(1, words[15].toInt())
            return words[13].toInt()
        }
        assertEquals(3, status(checksummed()))
        assertEquals(2, status(checksummed(4 to 2)))
        assertEquals(2, status(checksummed(316 to 1)))
        assertEquals(2, status(checksummed(26 to 1)))
        assertEquals(2, status(checksummed(26 to 16)))
        assertEquals(2, status(checksummed(27 to 32)))
        for (index in listOf(5, 50, 330)) {
            assertEquals(2, status(checksummed().apply { this[index] = 1 }))
        }
        val uid = byteArrayOf(0x90.toByte(), 0xf1.toByte(), 0xa4.toByte(), 5, 0, 0, 7, 0xe0.toByte())
        val patch = byteArrayOf(0x9d.toByte(), 8, 0x30, 1, 0x55, 0xaa.toByte())
        val encrypted = requireNotNull(Libre2Gen1Crypto.decryptFram(uid, patch, checksummed()))
        assertEquals(2, status(encrypted))
        assertEquals(3, status(requireNotNull(Libre2Gen1Crypto.decryptFram(uid, patch, encrypted))))
        assertEquals(2, status(byteArrayOf()))
        assertFalse(Libre2Gen1Samples.needsActivation(checksummed().copyOf(343)))
    }

    @Test
    fun bleStatePreflightReloadsOnceAndRepairsOnlyUnusableTiming() {
        val processor = Libre2Gen1Samples.windowMerger(IntArray(45))
        fun plan(usable: Boolean, reloaded: Boolean, wearMinutes: Int): Pair<Int, Int> {
            val words = ShortArray(Libre2Gen1StreamHistory.BLE_STATE_MESSAGE_WORDS)
            words[0] = if (usable) 1 else 0
            words[1] = if (reloaded) 1 else 0
            words[2] = wearMinutes.toShort()
            processor.accept(words)
            assertEquals(1, words[5].toInt())
            return words[3].toInt() to words[4].toInt()
        }

        val sevenDays = 7 * 24 * 60
        assertEquals(1 to 0, plan(false, false, 0))
        assertEquals(2 to 0, plan(false, true, sevenDays))
        assertEquals(0 to 1, plan(true, true, sevenDays - 1))
        assertEquals(0 to 0, plan(true, false, sevenDays))
        assertEquals(0 to 0, plan(true, false, 65535))
    }

    @Test
    fun bleCompletionSeparatesRefusalDuplicateHistoryAndCurrent() {
        val processor = Libre2Gen1Samples.windowMerger(IntArray(45))
        val results = listOf(0 to 0, 0 to 1, 3 to 0, 9 to 0)
        for ((outcome, expected) in results.withIndex()) {
            val words = ShortArray(Libre2Gen1StreamHistory.FRAME_COMPLETION_WORDS)
            words[0] = outcome.toShort()
            processor.accept(words)
            assertEquals(1, words[4].toInt())
            assertEquals(expected, words[2].toInt() to words[3].toInt())

            words[1] = 1
            processor.accept(words)
            assertEquals(if (outcome == 3) 13 else expected.first, words[2].toInt())
        }
    }

    @Test
    fun bleUpdatesTimestampAgeAndFlagsWithCache() {
        val samples = IntArray(45)
        samples[30] = 17
        samples[31] = 2
        samples[32] = 16
        samples[35] = 15
        samples[0] = 1234
        samples[1] = 510
        samples[2] = -5
        val configuration = ShortArray(631)
        configuration[0x186 / 2] = 1000
        configuration[0x192 / 2] = 0x0209
        configuration[624] = 0x1234
        configuration[625] = 0x5678

        Libre2Gen1Samples.windowMerger(samples).accept(configuration)

        assertEquals(0x1234, configuration[2].toInt())
        assertEquals(0x5678, configuration[3].toInt())
        assertEquals(17, configuration[7].toInt())
        assertEquals(17, configuration[8].toInt())
        assertEquals(0x0609, configuration[0x192 / 2].toInt())
        val current = 0x194 / 2 + 15 * 5
        assertEquals(1234, configuration[current].toInt())
        assertEquals(510, configuration[current + 1].toInt())
        assertEquals(995, configuration[current + 3].toInt())
        assertEquals(1, configuration[626].toInt())
    }

    @Test
    fun activeConfigurationChecksumRejectsCorruptStateOnBleAndNfc() {
        val initial = ShortArray(626)
        Libre2Gen1ActivationState.initialize(initial)
        val processors = listOf(
            Libre2Gen1Samples.windowMerger(IntArray(45)),
            Libre2Gen1Samples.nfcProcessor(ShortArray(258), FloatArray(1)),
        )
        for (processor in processors) {
            val words = initial.copyOf(Libre2Gen1ActivationState.CHECKSUM_MESSAGE_WORDS)
            processor.accept(words)
            assertEquals(1, words[624].toInt())
            assertEquals(1, words[625].toInt())
            words[40] = (words[40].toInt() xor 1).toShort()
            processor.accept(words)
            assertEquals(0, words[624].toInt())
            assertEquals(1, words[625].toInt())
        }
    }

    @Test
    fun nfcClockPreservesUnsignedTimeAndClampsReadingDelay() {
        val words = ShortArray(Libre2Gen1RecordLifecycle.SCAN_CLOCK_MESSAGE_WORDS)
        fun put(slot: Int, value: Long) {
            words[slot] = value.toShort()
            words[slot + 1] = (value ushr 16).toShort()
        }
        fun get(slot: Int): Long =
            (words[slot].toLong() and 0xffff) or ((words[slot + 1].toLong() and 0xffff) shl 16)

        val processor = Libre2Gen1Samples.nfcProcessor(ShortArray(258), FloatArray(1))
        put(0, 0xf0000010L)
        put(2, 94694400L + 86400L * 3)
        words[4] = 7
        processor.accept(words)
        assertEquals(0xf0000010L - 420L, get(5))
        assertEquals(3L, get(7))
        assertEquals(1, words[9].toInt())

        put(0, 30)
        put(2, 1)
        processor.accept(words)
        assertEquals(0L, get(5))
        assertEquals(0L, get(7))
    }

    @Test
    fun bleFramePolicyPreservesHistoryWithoutCurrentAndQualifiesErrorsAfterWarmup() {
        val processor = Libre2Gen1Samples.windowMerger(IntArray(45))
        fun plan(glucose: Int, quality: Int, now: Int, minute: Int, history: Boolean = true): List<Int> {
            val words = ShortArray(Libre2Gen1StreamHistory.FRAME_SAVE_MESSAGE_WORDS)
            words[0] = glucose.toShort()
            words[1] = quality.toShort()
            words[2] = now.toShort()
            words[4] = 100
            words[6] = 3600
            words[8] = minute.toShort()
            words[9] = 60
            words[10] = 20160
            words[11] = if (history) 1 else 0
            processor.accept(words)
            return words.slice(12..16).map(Short::toInt)
        }

        assertEquals(listOf(0, 0, 2, 0, 1), plan(0, 0, 3699, 59))
        assertEquals(listOf(0, 1, 2, 1, 1), plan(0, 0, 3700, 60))
        assertEquals(listOf(0, 1, 2, 1, 1), plan(100, 0x8000, 3700, 60))
        assertEquals(listOf(1, 0, 1, 1, 1), plan(100, 0, 3701, 20160))
        assertEquals(listOf(1, 0, 0, 2, 1), plan(100, 0, 3701, 20161, history = false))
    }

    @Test
    fun gen1ErrorEpisodeCountsFramesAndResetsAfterSilence() {
        val words = ShortArray(Libre2Gen1RecordLifecycle.ERROR_EPISODE_MESSAGE_WORDS)
        val processor = Libre2Gen1Samples.windowMerger(IntArray(45))
        fun frame(now: Int, code: Int) {
            words[0] = now.toShort()
            words[1] = (now ushr 16).toShort()
            words[2] = code.toShort()
            words[3] = 0
            words[14] = 0
            processor.accept(words)
            assertEquals(1, words[14].toInt())
        }
        frame(1000, 0x20)
        assertEquals(1, words[10].toInt())
        assertEquals(1000, words[6].toInt())
        frame(1300, 0)
        assertEquals(2, words[10].toInt())
        assertEquals(0x20, words[8].toInt())
        frame(1600, 0x40)
        assertEquals(3, words[10].toInt())
        assertEquals(1, words[13].toInt())
        frame(2200, 0)
        assertEquals(1, words[10].toInt())
        assertEquals(2200, words[6].toInt())
        assertEquals(0, words[13].toInt())
        frame(2100, 1)
        assertEquals(1, words[10].toInt())
        assertEquals(2100, words[6].toInt())
    }

    @Test
    fun gen1ErrorRecoveryClearsEpisodeAndRejectsUnknownTransition() {
        val processor = Libre2Gen1Samples.windowMerger(IntArray(45))
        val words = ShortArray(Libre2Gen1RecordLifecycle.ERROR_EPISODE_MESSAGE_WORDS)
        words[0] = 1000
        words[2] = 7
        processor.accept(words)
        assertEquals(1, words[12].toInt())
        assertEquals(1, words[17].toInt())
        words[16] = 1
        processor.accept(words)
        assertEquals(List(10) { 0.toShort() }, words.slice(4..13))
        assertEquals(1, words[14].toInt())
        assertEquals(0, words[17].toInt())
        assertEquals(1, words[18].toInt())
        words[16] = 2
        processor.accept(words)
        assertEquals(0, words[14].toInt())
        words[16] = 0
        words[0] = 1200
        processor.accept(words)
        assertEquals(1200, words[6].toInt())
        assertEquals(1, words[10].toInt())
        assertEquals(1, words[17].toInt())
    }

    @Test
    fun gen1NfcRoundsHistorySlotsAndBleRejectsMisalignedSlots() {
        val words = ShortArray(Libre2Gen1ScanHistory.POSITION_MESSAGE_WORDS)
        words[0] = 4
        words[1] = 15
        words[4] = 7
        words[6] = 8
        words[8] = 15
        words[10] = 65535.toShort()
        Libre2Gen1Samples.nfcProcessor(ShortArray(258), FloatArray(1)).accept(words)
        assertEquals(1, words[3].toInt())
        assertEquals(0, words[4].toInt())
        assertEquals(1, words[6].toInt())
        assertEquals(1, words[8].toInt())
        assertEquals(4369, words[10].toInt())

        val stream = ShortArray(14)
        stream[0] = 15
        stream[4] = 100
        stream[6] = 30
        stream[8] = 10
        stream[10] = 10
        Libre2Gen1StreamHistory.apply(stream)
        assertEquals(0, stream[0].toInt())
    }

    @Test
    fun registrationDistinguishesNewAndExistingGen1Records() {
        val words = ShortArray(Libre2Gen1RecordLifecycle.REGISTRATION_MESSAGE_WORDS)
        words[2] = 1
        words[3] = 20160
        words[4] = 0
        val processor = Libre2Gen1Samples.nfcProcessor(ShortArray(258), FloatArray(1))
        processor.accept(words)
        assertEquals(1, words[10].toInt())
        assertEquals(0, words[6].toInt())
        assertEquals(1, words[7].toInt())
        assertEquals(29, words[8].toInt())
        assertEquals(1, words[9].toInt())

        words[0] = 1
        words[1] = 1
        words[4] = 42
        processor.accept(words)
        assertEquals(1, words[6].toInt())
        assertEquals(0, words[7].toInt())
        assertEquals(42, words[9].toInt())

        words[1] = 2
        processor.accept(words)
        assertEquals(0, words[6].toInt())
        assertEquals(0, words[7].toInt())
    }

    @Test
    fun gen1HistoryStartAndSyncKeepLegacyNotificationRules() {
        val processor = Libre2Gen1Samples.nfcProcessor(ShortArray(258), FloatArray(1))
        val words = ShortArray(Libre2Gen1ScanHistory.HISTORY_START_MESSAGE_WORDS)
        fun check(first: Int, end: Int, start: Int, next: Int, notify: Int) {
            words.fill(0)
            words[0] = first.toShort()
            words[2] = end.toShort()
            words[4] = start.toShort()
            processor.accept(words)
            assertEquals(next, words[6].toInt())
            assertEquals(notify, words[8].toInt())
            assertEquals(1, words[9].toInt())
        }
        check(10, 0, 0, 10, 1)
        check(10, 30, 20, 10, 0)
        check(30, 40, 20, 20, 0)
        check(0, 0, 0, 0, 0)

        val sync = ShortArray(Libre2Gen1ScanHistory.SYNC_MESSAGE_WORDS)
        sync[0] = 10
        sync[2] = 15
        sync[3] = 25
        processor.accept(sync)
        assertEquals(0, sync[4].toInt())
        assertEquals(25, sync[5].toInt())
        sync[1] = 1
        processor.accept(sync)
        assertEquals(1, sync[4].toInt())
        assertEquals(15, sync[5].toInt())
    }

    @Test
    fun nfcCompletionPreservesStatusAndSharedRecordEffects() {
        val processor = Libre2Gen1Samples.nfcProcessor(ShortArray(258), FloatArray(1))
        fun plan(
            initialized: Boolean = false, hasAlgorithm: Boolean = true, hasScanRecord: Boolean = true,
            age: Int = 60, glucose: Int = 0, enableRequested: Boolean = false,
            streamingDisabled: Boolean = false, rebuilt: Boolean = false, finished: Boolean = false,
            removed: Boolean = false, terminated: Boolean = false, activationRequired: Boolean = false,
        ): Pair<Int, Int> {
            val words = ShortArray(Libre2Gen1ReadingResult.NFC_STATUS_MESSAGE_WORDS)
            for ((index, present) in listOf(
                0 to initialized, 1 to hasAlgorithm, 2 to hasScanRecord, 5 to enableRequested,
                6 to streamingDisabled, 7 to rebuilt, 8 to finished, 9 to removed,
                10 to terminated, 11 to activationRequired,
            )) {
                if (present) words[index] = 1
            }
            words[3] = age.toShort()
            words[4] = glucose.toShort()
            processor.accept(words)
            assertEquals(1, words[15].toInt())
            return ((words[12].toInt() and 0xffff) or (words[13].toInt() shl 16)) to words[14].toInt()
        }
        assertEquals(0x0f850000 to 1, plan(initialized = true, age = 45, enableRequested = true))
        assertEquals(0x00070000 to 1, plan(initialized = true))
        assertEquals(0x00020000 to 0, plan(hasAlgorithm = false))
        assertEquals(0x00030000 to 0, plan(hasAlgorithm = false, activationRequired = true))
        assertEquals(0x00040000 to 0, plan(hasScanRecord = false))
        assertEquals(0x01450000 to 1, plan(age = 59, rebuilt = true))
        assertEquals(0x01850000 to 1, plan(age = 59, streamingDisabled = true, rebuilt = true))
        assertEquals(0x01850000 to 9, plan(age = 59, finished = true))
        assertEquals(0x00460000 to 0, plan(rebuilt = true))
        assertEquals(0x00060000 to 4, plan(finished = true))
        assertEquals(0x000d0000 to 4, plan(removed = true, terminated = true, finished = true))
        assertEquals(0x000e0000 to 48, plan(removed = true))
        assertEquals(0x000e0000 to 16, plan(removed = true, finished = true))
        assertEquals(0x00080064 to 6, plan(glucose = 100, finished = true, rebuilt = true))
        assertEquals(0x00080064 to 2, plan(glucose = 100, finished = true, enableRequested = true))
        assertEquals(0x00090064 to 2, plan(glucose = 100, rebuilt = true))
        assertEquals(100 to 2, plan(glucose = 100))
    }

    @Test
    fun gen1PatchTimingUsesExistingProfilesAndRejectsOtherGenerations() {
        val processor = Libre2Gen1Samples.windowMerger(IntArray(45))
        val expected = mapOf(
            0x30 to 14, 0x31 to 15, 0x32 to 21, 0x33 to 30,
            0x34 to 10, 0x35 to 14, 0x36 to 15, 0x37 to 21, 0x38 to 10,
            0x70 to 14, 0x71 to 15, 0x72 to 21, 0x73 to 14,
        )
        val words = ShortArray(Libre2Gen1RecordLifecycle.PATCH_TIMING_MESSAGE_WORDS)
        for ((type, days) in expected) {
            words[0] = type.toShort()
            processor.accept(words)
            assertEquals(1, words[3].toInt())
            assertEquals(60, words[1].toInt())
            assertEquals(days * 1440, words[2].toInt() and 0xffff)
        }
        for (type in listOf(0x39, 0x3a, 0x74, 0x7b, 0x01)) {
            words[0] = type.toShort()
            processor.accept(words)
            assertEquals(0, words[3].toInt())
        }
    }

    @Test
    fun patchProfileDeclaresBluetoothOnlyForSupportedGen1Types() {
        val processor = Libre2Gen1Samples.nfcProcessor(null, null)
        val words = ShortArray(Libre2Gen1RecordLifecycle.PATCH_TIMING_MESSAGE_WORDS)
        for (type in 0..255) {
            words[0] = type.toShort()
            words[3] = 1
            words[4] = 1
            processor.accept(words)
            val wear = Libre2Gen1RecordLifecycle.nominalWearMinutes(type)
            assertEquals(if (wear != null) 1 else 0, words[3].toInt())
            assertEquals(if (wear != null) 1 else 0, words[4].toInt())
            if (wear != null) {
                assertEquals(60, words[1].toInt())
                assertEquals(wear, words[2].toInt() and 0xffff)
            }
        }
    }

    @Test
    fun nfcIdentityMatchesNativeSerialAndBleRegistration() {
        val uid = byteArrayOf(0x4f, 0x87.toByte(), 0xc2.toByte(), 0x8d.toByte(), 0x74, 0, 0x7a, 0xe0.toByte())
        val patch = ByteArray(6)
        val processor = Libre2Gen1Samples.nfcProcessor(ShortArray(258), FloatArray(1))
        val words = ShortArray(Libre2Gen1RecordLifecycle.SCAN_IDENTITY_MESSAGE_WORDS)
        uid.forEachIndexed { index, value -> words[index] = (value.toInt() and 0xff).toShort() }
        fun serial() = (9..24).map { words[it].toInt().toChar() }.joinToString("")
        for (type in listOf(0x30, 0x38, 0x70, 0x73)) {
            patch[2] = type.toByte()
            words[8] = type.toShort()
            processor.accept(words)
            assertEquals(1, words[25].toInt())
            assertEquals(Libre2Gen1RecordLifecycle.sensorSerial(uid, patch), serial())
            val expected = "E07A-301U8VHM79W".replaceRange(5, 6, (type ushr 4).toString())
            assertEquals(expected, serial())
        }
        words[8] = 0x39
        processor.accept(words)
        assertEquals(0, words[25].toInt())
        words[8] = 0x30
        words[0] = 256
        processor.accept(words)
        assertEquals(0, words[25].toInt())
    }

    @Test
    fun checkedGen1ActivationMatchesExistingCompletionAndRejectsBadChecksum() {
        val initial = ShortArray(626)
        initial[1] = 60
        initial[2] = 20160
        initial[3] = 70
        initial[4] = 240
        initial[10] = 1
        Libre2Gen1ActivationState.initialize(initial)
        val expected = initial.copyOf(628)
        expected[624] = 100
        expected[626] = 12345
        Libre2Gen1ActivationState.complete(expected)
        val processor = Libre2Gen1Samples.nfcProcessor(ShortArray(258), FloatArray(1))
        val checked = initial.copyOf(Libre2Gen1ActivationState.CHECKED_COMPLETION_WORDS)
        checked[624] = 100
        checked[626] = 12345
        processor.accept(checked)
        assertEquals(1, checked[628].toInt())
        assertEquals(1, checked[629].toInt())
        assertEquals(expected.take(624), checked.take(624))

        val corrupt = initial.copyOf(Libre2Gen1ActivationState.CHECKED_COMPLETION_WORDS)
        corrupt[40] = (corrupt[40].toInt() xor 1).toShort()
        val before = corrupt.take(624)
        processor.accept(corrupt)
        assertEquals(0, corrupt[628].toInt())
        assertEquals(1, corrupt[629].toInt())
        assertEquals(before, corrupt.take(624))
    }

    @Test
    fun factoryClockActivationStartPreservesUnsignedArithmeticAndUnchangedProfiles() {
        val processor = Libre2Gen1Samples.nfcProcessor(ShortArray(258), FloatArray(1))
        val profiles = mapOf(0x30 to 20160, 0x31 to 21600, 0x32 to 30240,
            0x33 to 43200, 0x34 to 14400, 4 to 21600, 6 to 30240, 5 to 14400,
            0x3a to 21600, 0x74 to 14400, 0xff to 20160)
        fun read(words: ShortArray, slot: Int) =
            (words[slot].toInt() and 0xffff) or (words[slot + 1].toInt() shl 16)
        for ((type, wear) in profiles) {
            for (now in listOf(100, 1000000, 0xf0000010.toInt())) {
                for (clock in listOf(0, 20880, 65535)) {
                    val elapsed = shortArrayOf(1234, clock.toShort(), wear.toShort())
                    Libre2Gen1ActivationState.elapsedSeconds(elapsed)
                    val words = ShortArray(Libre2Gen1ActivationState.ACTIVATION_START_WORDS)
                    words[0] = 1234
                    words[1] = clock.toShort()
                    words[2] = type.toShort()
                    words[3] = now.toShort()
                    words[4] = (now ushr 16).toShort()
                    processor.accept(words)
                    assertEquals(1, words[7].toInt())
                    val expectedElapsed = if (type == 0x30 && clock == 20880) 1234 * 60
                        else read(elapsed, 0)
                    assertEquals(now - expectedElapsed, read(words, 5))
                }
            }
        }
    }

    @Test
    fun standardGen1InitialStartRemainsStableAsSensorAges() {
        val processor = Libre2Gen1Samples.nfcProcessor(ShortArray(258), FloatArray(1))
        val syntheticStart = 900_000_000
        val expectedWear = 14 * 86400 + 12 * 3600
        fun read(words: ShortArray, slot: Int) =
            (words[slot].toInt() and 0xffff) or (words[slot + 1].toInt() shl 16)
        for (age in listOf(0, 1, 60, 1440, 10000, 19700, 20160, 20880)) {
            val now = syntheticStart + age * 60
            val words = ShortArray(Libre2Gen1ActivationState.ACTIVATION_START_WORDS)
            words[0] = age.toShort()
            words[1] = 20880
            words[2] = 0x30
            words[3] = now.toShort()
            words[4] = (now ushr 16).toShort()
            processor.accept(words)
            assertEquals(1, words[7].toInt())
            assertEquals(syntheticStart, read(words, 5))
            assertEquals(syntheticStart + expectedWear, read(words, 5) + expectedWear)
        }
    }

    @Test
    fun standardGen1InitialStartCorrectionDoesNotChangeOtherClockProfilesOrLegacyElapsed() {
        val processor = Libre2Gen1Samples.nfcProcessor(ShortArray(258), FloatArray(1))
        val now = 900_000_000
        val age = 19700
        fun read(words: ShortArray, slot: Int) =
            (words[slot].toInt() and 0xffff) or (words[slot + 1].toInt() shl 16)
        fun start(type: Int, clock: Int): Int {
            val words = ShortArray(Libre2Gen1ActivationState.ACTIVATION_START_WORDS)
            words[0] = age.toShort()
            words[1] = clock.toShort()
            words[2] = type.toShort()
            words[3] = now.toShort()
            words[4] = (now ushr 16).toShort()
            processor.accept(words)
            assertEquals(1, words[7].toInt())
            return read(words, 5)
        }
        val legacy = shortArrayOf(age.toShort(), 20880, 20160)
        processor.accept(legacy)
        // Independently computed from the original unit-scale formula.
        assertEquals(1_190_865, read(legacy, 0))
        assertEquals(now - 1_182_000, start(0x30, 20880))
        assertEquals(now - 1_190_865, start(0x35, 20880))
        val otherClock = shortArrayOf(age.toShort(), 20881, 20160)
        processor.accept(otherClock)
        assertEquals(now - read(otherClock, 0), start(0x30, 20881))
        assertEquals(now, start(0x30, 0))
    }

    @Test
    fun scanLifecyclePreservesWaitingFinishedAndRebuiltState() {
        val processor = Libre2Gen1Samples.nfcProcessor(ShortArray(258), FloatArray(1))
        fun scan(measured: Int, scanned: Int, glucose: Boolean, waiting: Int, finished: Int) {
            val words = ShortArray(Libre2Gen1RecordLifecycle.SCAN_LIFECYCLE_WORDS)
            words[0] = measured.toShort()
            words[1] = (measured ushr 16).toShort()
            words[2] = scanned.toShort()
            words[3] = (scanned ushr 16).toShort()
            words[4] = if (glucose) 1 else 0
            processor.accept(words)
            assertEquals(1, words[7].toInt())
            assertEquals(waiting, words[5].toInt())
            assertEquals(finished, words[6].toInt())
        }
        scan(820, 1000, true, 0, 0)
        scan(819, 1000, false, 1, 1)
        scan(1000, 1000, false, 1, 0)
        scan(100, 100, true, 0, 0)
        scan(0xf0000010.toInt(), 0xf0000010.toInt(), true, 0, 0)
        for (had in 0..1) for (has in 0..1) {
            val words = ShortArray(Libre2Gen1RecordLifecycle.REBUILT_STATE_WORDS)
            words[0] = had.toShort()
            words[1] = has.toShort()
            processor.accept(words)
            assertEquals(1, words[3].toInt())
            assertEquals(if (had == 0 && has == 1) 1 else 0, words[2].toInt())
        }
    }

    @Test
    fun savedGen1PatchValidationMatchesLegacyProfileAndChecksumChecks() {
        val processor = Libre2Gen1Samples.windowMerger(IntArray(45))
        val initial = ShortArray(626)
        initial[1] = 60
        initial[2] = 20160
        Libre2Gen1ActivationState.initialize(initial)
        val active = initial.copyOf(629)
        active[624] = 12345
        Libre2Gen1ActivationState.restoreStart(active)
        for ((type, expected) in listOf(0x30 to 1, 0x31 to 0, 0x70 to 1)) {
            val words = active.copyOf(Libre2Gen1ActivationState.VALIDATE_PATCH_MESSAGE_WORDS)
            words[624] = type.toShort()
            processor.accept(words)
            assertEquals(1, words[626].toInt())
            assertEquals(expected, words[625].toInt())
        }
        val legacy = active.copyOf(Libre2Gen1ActivationState.VALIDATE_PATCH_MESSAGE_WORDS)
        legacy[624] = 0x30
        legacy[627] = 1
        legacy[628] = 0
        processor.accept(legacy)
        assertEquals(3, legacy[625].toInt())
        legacy[628] = 1
        processor.accept(legacy)
        assertEquals(2, legacy[625].toInt())
        legacy[624] = 0x31
        processor.accept(legacy)
        assertEquals(0, legacy[625].toInt())
        val invalid = active.copyOf(Libre2Gen1ActivationState.VALIDATE_PATCH_MESSAGE_WORDS)
        invalid[624] = 0x30
        invalid[40] = (invalid[40].toInt() xor 1).toShort()
        processor.accept(invalid)
        assertEquals(1, invalid[626].toInt())
        assertEquals(0, invalid[625].toInt())
        invalid[624] = 0x39
        processor.accept(invalid)
        assertEquals(0, invalid[626].toInt())
        val unactivated = initial.copyOf(Libre2Gen1ActivationState.VALIDATE_PATCH_MESSAGE_WORDS)
        unactivated[624] = 0x30
        processor.accept(unactivated)
        assertEquals(1, unactivated[626].toInt())
        assertEquals(0, unactivated[625].toInt())
    }

    @Test
    fun checkedConfigurationUpdatesMatchLegacyAndLeaveCorruptInputUnchanged() {
        val initial = ShortArray(626)
        Libre2Gen1ActivationState.initialize(initial)
        val payload = ByteArray(44)
        payload[40] = 90
        val samples = Libre2Gen1Samples.decode(payload)
        val records = ShortArray(258)
        records[240] = 90
        records[254] = 90
        val divisors = floatArrayOf(1f)
        val cases = listOf(
            Triple(Libre2Gen1Samples.windowMerger(samples), 631,
                Libre2Gen1Samples.CHECKED_BLE_CONFIGURATION_WORDS),
            Triple(Libre2Gen1Samples.nfcProcessor(records, divisors),
                Libre2Gen1NfcConfiguration.MESSAGE_WORDS,
                Libre2Gen1NfcConfiguration.CHECKED_MESSAGE_WORDS),
        )
        for ((processor, legacySize, checkedSize) in cases) {
            val legacy = initial.copyOf(legacySize)
            legacy[624] = 12345
            processor.accept(legacy)
            assertEquals(1, legacy[626].toInt())

            val checked = initial.copyOf(checkedSize)
            checked[624] = 12345
            processor.accept(checked)
            assertEquals(1, checked[626].toInt())
            assertEquals(1, checked[627].toInt())
            assertEquals(legacy.take(624), checked.take(624))

            val corrupt = initial.copyOf(checkedSize)
            corrupt[40] = (corrupt[40].toInt() xor 1).toShort()
            val before = corrupt.take(624)
            processor.accept(corrupt)
            assertEquals(0, corrupt[626].toInt())
            assertEquals(1, corrupt[627].toInt())
            assertEquals(before, corrupt.take(624))
        }
    }

    @Test
    fun combinedNumericConfigurationRejectsOlderStateWithoutWritingAndSerializesAcceptedState() {
        val processor = Libre2Gen1Samples.windowMerger(IntArray(45))
        val initial = ShortArray(626)
        initial[1] = 60
        initial[2] = 20160
        initial[3] = 70
        initial[4] = 240
        Libre2Gen1ActivationState.initialize(initial)
        val words = initial.copyOf(Libre2Gen1NumericPipeline.CONFIGURATION_PIPELINE_WORDS)
        words[0] = 1000
        words[2] = 1600
        words[0x10 / 2] = 10
        words[0x374 / 2] = 11
        val rejected = words.take(624)
        processor.accept(words)
        assertEquals(1, words[1824].toInt())
        assertEquals(1, words[1825].toInt())
        assertEquals(rejected, words.take(624))

        words[0x374 / 2] = 0
        processor.accept(words)
        assertEquals(0, words[1824].toInt())
        assertEquals(1, words[1825].toInt())
        assertEquals(10, words[1826].toInt())
        assertEquals(10, words[0x374 / 2].toInt())
        assertTrue(Libre2Gen1ActivationState.configurationChecksumValid(words))
        assertEquals(words[624 + 1031], words[0x376 / 2])
        assertEquals(words[624 + 1028], words[0x378 / 2])
    }

    @Test
    fun fullFramePipelineMatchesSeparateCacheAndNumericStages() {
        val initial = ShortArray(626)
        initial[1] = 60
        initial[2] = 20160
        initial[3] = 70
        initial[4] = 240
        initial[10] = 1
        Libre2Gen1ActivationState.initialize(initial)
        val active = initial.copyOf(629)
        active[624] = 1000
        Libre2Gen1ActivationState.restoreStart(active)
        val payload = ByteArray(44)
        payload[40] = 90
        val records = ShortArray(258)
        records[240] = 90
        records[254] = 90
        val cases = listOf(
            Triple(Libre2Gen1Samples.windowMerger(Libre2Gen1Samples.decode(payload)),
                Libre2Gen1Samples.CHECKED_BLE_CONFIGURATION_WORDS, 0),
            Triple(Libre2Gen1Samples.nfcProcessor(records, floatArrayOf(1f)),
                Libre2Gen1NfcConfiguration.CHECKED_MESSAGE_WORDS, 1),
        )
        for ((processor, cacheSize, flags) in cases) {
            val cache = active.copyOf(cacheSize)
            cache[624] = 6400
            processor.accept(cache)
            assertEquals(1, cache[626].toInt())
            val sequential = cache.copyOf(Libre2Gen1NumericPipeline.CONFIGURATION_PIPELINE_WORDS)
            sequential[624] = flags.toShort()
            processor.accept(sequential)
            assertEquals(0, sequential[1824].toInt())
            assertEquals(1, sequential[1825].toInt())

            val frame = active.copyOf(Libre2Gen1NumericPipeline.FRAME_PIPELINE_WORDS)
            frame[624] = 6400
            frame[626] = flags.toShort()
            processor.accept(frame)
            assertEquals(sequential.take(1827), frame.take(1827))
            assertTrue(Libre2Gen1ActivationState.configurationChecksumValid(frame))

            val projected = active.copyOf(Libre2Gen1NumericPipeline.PROJECTED_FRAME_WORDS)
            projected[624] = 6400
            projected[626] = flags.toShort()
            processor.accept(projected)
            assertEquals(frame.take(1827), projected.take(1827))
            val expectedProjection = ShortArray(Libre2Gen1ReadingResult.PERSISTED_RESULT_MESSAGE_WORDS)
            frame.copyInto(expectedProjection, 0, 0x374 / 2, 0x374 / 2 + 180)
            expectedProjection[180] = if (flags and 1 != 0) 0 else 1
            processor.accept(expectedProjection)
            assertEquals(1, projected[Libre2Gen1NumericPipeline.FRAME_PROJECTION_MARKER].toInt())
            assertEquals(expectedProjection.take(138), projected.slice(1840..1977))

            val corrupt = active.copyOf(Libre2Gen1NumericPipeline.PROJECTED_FRAME_WORDS)
            corrupt[40] = (corrupt[40].toInt() xor 1).toShort()
            val original = corrupt.take(624)
            processor.accept(corrupt)
            assertEquals(4, corrupt[1824].toInt())
            assertEquals(1, corrupt[1825].toInt())
            assertEquals(original, corrupt.take(624))
            assertEquals(0, corrupt[Libre2Gen1NumericPipeline.FRAME_PROJECTION_MARKER].toInt())

            val old = active.copyOf(629)
            old[0x374 / 2] = 91
            old[624] = 1000
            Libre2Gen1ActivationState.restoreStart(old)
            val rejected = old.copyOf(Libre2Gen1NumericPipeline.FRAME_PIPELINE_WORDS)
            rejected[624] = 6400
            rejected[626] = flags.toShort()
            val previous = rejected.take(624)
            processor.accept(rejected)
            assertEquals(1, rejected[1824].toInt())
            assertEquals(1, rejected[1825].toInt())
            assertEquals(previous, rejected.take(624))
        }
    }

    @Test
    fun combinedScanLayoutMatchesSeparatePositionAndCursorPlans() {
        val processor = Libre2Gen1Samples.nfcProcessor(ShortArray(258), FloatArray(1))
        fun put(words: ShortArray, at: Int, value: Int) {
            words[at] = value.toShort()
            words[at + 1] = (value ushr 16).toShort()
        }
        for ((end, start) in listOf(0 to 0, 40 to 30, 40 to 0, 2 to 10)) {
            val combined = ShortArray(Libre2Gen1ScanHistory.SCAN_LAYOUT_MESSAGE_WORDS)
            combined[0] = 4
            put(combined, 1, 15)
            listOf(150, 158, 165, 180).forEachIndexed { index, id ->
                put(combined, 4 + 2 * index, id)
            }
            put(combined, 68, end)
            put(combined, 70, start)
            val positions = combined.copyOf(Libre2Gen1ScanHistory.POSITION_MESSAGE_WORDS)
            processor.accept(positions)
            val cursor = ShortArray(Libre2Gen1ScanHistory.HISTORY_START_MESSAGE_WORDS)
            positions.copyInto(cursor, 0, 4, 6)
            put(cursor, 2, end)
            put(cursor, 4, start)
            processor.accept(cursor)
            processor.accept(combined)
            assertEquals(1, combined[79].toInt())
            assertEquals(positions.toList(), combined.take(68))
            assertEquals(cursor.slice(6..8), combined.slice(72..74))
        }
        val invalid = ShortArray(Libre2Gen1ScanHistory.SCAN_LAYOUT_MESSAGE_WORDS)
        invalid[0] = 33
        put(invalid, 1, 15)
        processor.accept(invalid)
        assertEquals(0, invalid[79].toInt())
    }

    @Test
    fun scanCommitUsesOnlyCommittedRowsForCloneAndLibreviewRewinds() {
        val processor = Libre2Gen1Samples.nfcProcessor(ShortArray(258), FloatArray(1))
        fun plan(positions: List<Int>, stream: Boolean, streamStart: Int, pending: Int): ShortArray {
            val words = ShortArray(Libre2Gen1ScanHistory.SCAN_COMMIT_MESSAGE_WORDS)
            words[2] = if (stream) 1 else 0
            words[3] = streamStart.toShort()
            words[4] = pending.toShort()
            words[5] = positions.size.toShort()
            positions.forEachIndexed { index, position -> words[6 + index] = position.toShort() }
            processor.accept(words)
            assertEquals(1, words[42].toInt())
            return words
        }
        fun first(words: ShortArray) = (words[38].toInt() and 0xffff) or (words[39].toInt() shl 16)
        val changed = plan(listOf(42, 12, 31, 12), true, 20, 50)
        assertEquals(12, first(changed))
        assertEquals(1, changed[40].toInt())
        assertEquals(20, changed[41].toInt())
        assertEquals(20, plan(listOf(12), true, 20, 5)[41].toInt())
        assertEquals(0, plan(listOf(12), false, 20, 50)[40].toInt())
        val empty = plan(emptyList(), true, 20, 50)
        assertEquals(-1, first(empty))
        assertEquals(0, empty[40].toInt())
        assertEquals(0, empty[41].toInt())
        val wide = plan(listOf(65000, 40000), true, 30000, 65535)
        assertEquals(40000, first(wide))
        assertEquals(40000, wide[41].toInt() and 0xffff)
        val invalid = ShortArray(Libre2Gen1ScanHistory.SCAN_COMMIT_MESSAGE_WORDS)
        invalid[5] = 33
        processor.accept(invalid)
        assertEquals(0, invalid[42].toInt())
    }

    @Test
    fun pollRecordCombinesTimingDecisionAndExistingBinaryLayout() {
        val processor = Libre2Gen1Samples.windowMerger(IntArray(45))
        fun put(words: ShortArray, at: Int, value: Int) {
            words[at] = value.toShort()
            words[at + 1] = (value ushr 16).toShort()
        }
        fun plan(id: Int, previous: Int?, now: Int): ShortArray {
            val words = ShortArray(Libre2Gen1StreamHistory.POLL_RECORD_MESSAGE_WORDS)
            put(words, 0, id)
            put(words, 4, now)
            put(words, 16, 123)
            put(words, 18, -2)
            put(words, 20, 0x7fc01234)
            if (previous != null) {
                words[22] = 1
                put(words, 2, previous)
                put(words, 6, 1000)
                val interval = 60.0.toRawBits()
                for (i in 0 until 4) words[8 + i] = (interval ushr (16 * i)).toShort()
            }
            val legacy = words.copyOf(16)
            if (previous != null) processor.accept(legacy)
            processor.accept(words)
            assertEquals(1, words[34].toInt())
            if (previous != null) {
                assertEquals(legacy[15], words[15])
                assertEquals(legacy.slice(8..11), words.slice(8..11))
            }
            if (words[15].toInt() != 0) {
                val expected = ShortArray(10)
                put(expected, 0, now)
                put(expected, 2, id)
                put(expected, 4, 123)
                put(expected, 6, -2)
                put(expected, 8, 0x7fc01234)
                assertEquals(expected.toList(), words.slice(24..33))
            }
            return words
        }
        assertEquals(1, plan(100, null, 1000)[15].toInt())
        assertEquals(0, plan(100, 100, 1060)[15].toInt())
        assertEquals(0, plan(99, 100, 1060)[15].toInt())
        assertEquals(2, plan(101, 100, 1065)[15].toInt())
        assertEquals(1, plan(101, 100, 1300)[15].toInt())
    }

    @Test
    fun streamHistoryAdmissionKeepsExactGlucoseQualityAndWritableSlotBoundaries() {
        fun plan(glucose: Int, quality: Int = 0, id: Int = 30,
                 end: Int = 2, limit: Int = 3): ShortArray {
            val words = ShortArray(14)
            words[0] = id.toShort()
            words[2] = quality.toShort()
            words[4] = glucose.toShort()
            words[6] = 45
            words[8] = 15
            words[9] = end.toShort()
            words[10] = limit.toShort()
            words[11] = 100000.toShort()
            words[12] = (100000 ushr 16).toShort()
            words[13] = 1
            Libre2Gen1StreamHistory.apply(words)
            return words
        }
        for (glucose in listOf(39, 501)) {
            val result = plan(glucose)
            assertEquals(1, result[0].toInt())
            assertEquals(2, result[1].toInt())
            assertEquals(glucose * 10, result[2].toInt())
            assertEquals(99100, (result[3].toInt() and 0xffff) or (result[4].toInt() shl 16))
            assertEquals(3, result[5].toInt())
            assertEquals(0x4000, result[11].toInt())
            assertEquals(1, result[12].toInt())
        }
        for (result in listOf(plan(38), plan(502), plan(100, quality = 1),
            plan(100, quality = -1), plan(100, id = 31),
            plan(100, end = 3, limit = 4), plan(100, limit = 2))) {
            assertEquals(0, result[0].toInt())
        }
    }

    @Test
    fun pollIntervalUpdateIncludesExactThreeMinuteDeviation() {
        fun plan(now: Int): ShortArray {
            val words = ShortArray(Libre2Gen1StreamHistory.POLL_RECORD_MESSAGE_WORDS)
            words[0] = 101
            words[2] = 100
            words[4] = now.toShort()
            words[6] = 1000
            val bits = 60.0.toRawBits()
            for (i in 0 until 4) words[8 + i] = (bits ushr (16 * i)).toShort()
            words[22] = 1
            Libre2Gen1StreamHistory.planPollRecord(words)
            return words
        }
        fun interval(words: ShortArray): Double {
            var bits = 0L
            for (i in 0 until 4) bits = bits or
                ((words[8 + i].toLong() and 0xffffL) shl (16 * i))
            return Double.fromBits(bits)
        }
        val inclusive = plan(1240)
        val outside = plan(1241)
        assertEquals(2, inclusive[15].toInt())
        assertEquals(78.0, interval(inclusive), 1e-10)
        assertEquals(1, outside[15].toInt())
        assertEquals(60.0, interval(outside), 0.0)
        assertEquals(1, inclusive[34].toInt())
        assertEquals(1, outside[34].toInt())
    }

    @Test
    fun scanRecordCombinesLifecycleAndExistingRecordLayout() {
        val processor = Libre2Gen1Samples.nfcProcessor(ShortArray(258), FloatArray(1))
        fun put(words: ShortArray, at: Int, value: Int) {
            words[at] = value.toShort()
            words[at + 1] = (value ushr 16).toShort()
        }
        for (elapsed in listOf(0, 180, 181)) for (glucose in listOf(0, 123)) {
            val words = ShortArray(Libre2Gen1RecordLifecycle.SCAN_RECORD_WORDS)
            put(words, 0, 1000)
            put(words, 2, 1000 + elapsed)
            put(words, 8, 99)
            put(words, 10, glucose)
            put(words, 12, -2)
            put(words, 14, 0x7fc01234)
            processor.accept(words)
            assertEquals(1, words[27].toInt())
            assertEquals(if (glucose == 0) 1 else 0, words[5].toInt())
            assertEquals(if (elapsed > 180) 1 else 0, words[6].toInt())
            if (elapsed <= 180) {
                val expected = ShortArray(10)
                put(expected, 0, 1000)
                put(expected, 2, 99)
                put(expected, 4, glucose)
                put(expected, 6, -2)
                put(expected, 8, 0x7fc01234)
                assertEquals(expected.toList(), words.slice(16..25))
            }
        }
    }

    @Test
    fun publicationLifecycleDoesNotRestoreExplicitlyRemovedSensor() {
        val processor = Libre2Gen1Samples.windowMerger(IntArray(45))
        fun plan(glucose: Int, finished: Boolean, removed: Boolean): ShortArray {
            val words = ShortArray(Libre2Gen1ReadingResult.PUBLICATION_LIFECYCLE_WORDS)
            words[0] = glucose.toShort()
            words[5] = 400
            words[7] = 5000
            words[38] = if (finished) 1 else 0
            words[39] = if (removed) 1 else 0
            words[48] = 1 // Live stream; the query path must not apply the effects.
            val legacy = words.copyOf(Libre2Gen1ReadingResult.PUBLICATION_MESSAGE_WORDS)
            if (glucose != 0) processor.accept(legacy)
            processor.accept(words)
            assertEquals(1, words[43].toInt())
            assertEquals(legacy.slice(21..24), words.slice(21..24))
            return words
        }
        val active = plan(123, false, false)
        assertEquals(listOf<Short>(1, 0, 1), active.slice(40..42))
        assertEquals(1, active[49].toInt())
        assertEquals(1, active[50].toInt())
        val recovered = plan(123, true, false)
        assertEquals(listOf<Short>(1, 1, 1), recovered.slice(40..42))
        val removed = plan(123, true, true)
        assertEquals(listOf<Short>(1, 0, 1), removed.slice(40..42))
        val empty = plan(0, true, false)
        assertEquals(listOf<Short>(0, 0, 0), empty.slice(40..42))
        assertEquals(0, empty[49].toInt())
        assertEquals(0, empty[50].toInt())
    }

    @Test
    fun liveReadingClearsWaitingAndUsesRawWhenCalibrationIsInvalid() {
        val words = ShortArray(Libre2Gen1ReadingResult.PUBLICATION_LIFECYCLE_WORDS)
        words[0] = 100
        words[7] = 5000
        words[27] = 1 // A zero slope and offset give a zero calibrated reading.
        words[48] = 1
        Libre2Gen1ReadingResult.packPublicationLifecycle(words)
        // A zero/nonpositive calibration is not a valid glucose value. The
        // live publication deliberately retains the original 100 mg/dL.
        assertEquals(listOf<Short>(1000, 0, 0, 0), words.slice(21..24))
        assertEquals(listOf<Short>(1, 0, 1), words.slice(40..42))
        assertEquals(1, words[49].toInt())
        assertEquals(1, words[50].toInt())
    }

    @Test
    fun publicationOwnsCalibrationAndAvailableAlarmSelection() {
        val processor = Libre2Gen1Samples.windowMerger(IntArray(45))
        fun put(words: ShortArray, index: Int, value: Long, size: Int) {
            for (i in 0 until size) words[index + i] = (value ushr (16 * i)).toShort()
        }
        for (count in listOf(0, 1, 50, 51)) for (enabled in listOf(false, true)) for (waiting in listOf(false, true)) {
            val words = ShortArray(Libre2Gen1ReadingResult.PUBLICATION_LIFECYCLE_WORDS)
            words[0] = 100
            words[4] = (1 shl 6).toShort()
            words[5] = 400
            words[7] = 5000
            put(words, 25, 1000, 2)
            put(words, 28, 1000, 2)
            put(words, 30, 1.2.toRawBits(), 4)
            put(words, 34, 5.0.toRawBits(), 4)
            words[44] = count.toShort()
            words[45] = if (enabled) 1 else 0
            words[46] = 1
            words[47] = if (waiting) 1 else 0
            val legacy = words.copyOf(Libre2Gen1ReadingResult.PUBLICATION_MESSAGE_WORDS)
            val useCalibration = enabled && count in 1..50
            legacy[27] = if (useCalibration) 1 else 0
            if (!waiting) legacy[4] = 0
            processor.accept(legacy)
            processor.accept(words)
            assertEquals(legacy.slice(21..24), words.slice(21..24))
            assertEquals(if (useCalibration) 1250 else 1000, words[21].toInt())
            assertEquals(if (waiting) 3 else 0, words[24].toInt())
        }
    }

    @Test
    fun registrationActivationDayAndPastWearErrorMatchNativeRules() {
        val processor = Libre2Gen1Samples.windowMerger(IntArray(45))
        for (start in listOf(-1, 0, 94694400, 94694400 + 86399, 94694400 + 86400, Int.MAX_VALUE)) {
            val words = ShortArray(Libre2Gen1RecordLifecycle.REGISTRATION_MESSAGE_WORDS)
            words[3] = 20160
            words[11] = start.toShort()
            words[12] = (start ushr 16).toShort()
            processor.accept(words)
            val expected = if (start > 94694400) (start - 94694400) / 86400 else 0
            assertEquals(expected, (words[13].toInt() and 0xffff) or (words[14].toInt() shl 16))
        }
        val error = ShortArray(Libre2Gen1RecordLifecycle.ERROR_EPISODE_MESSAGE_WORDS)
        error[0] = 1000
        error[15] = 1
        processor.accept(error)
        assertEquals(1, error[10].toInt())
        assertEquals(1, error[13].toInt())
        assertEquals(1, error[14].toInt())
    }

    @Test
    fun combinedNfcOpenMatchesSeparateCompatibilityRecoveryAndClock() {
        val processor = Libre2Gen1Samples.nfcProcessor(ShortArray(258), FloatArray(1))
        val initial = ShortArray(626)
        initial[1] = 60
        initial[2] = 20160
        initial[3] = 70
        initial[4] = 240
        initial[10] = 1
        Libre2Gen1ActivationState.initialize(initial)
        val active = initial.copyOf(629)
        active[624] = 1000
        Libre2Gen1ActivationState.restoreStart(active)
        fun put(words: ShortArray, at: Int, value: Int) {
            words[at] = value.toShort()
            words[at + 1] = (value ushr 16).toShort()
        }
        for (type in listOf(0x30, 0x31)) for (header in listOf(false, true))
            for (legacy in listOf(false, true)) for (start in listOf(0, 1000, 90000000))
                for (corrupt in listOf(false, true)) {
                    val words = active.copyOf(Libre2Gen1RecordLifecycle.NFC_OPEN_MESSAGE_WORDS)
                    if (corrupt) words[40] = (words[40].toInt() xor 1).toShort()
                    words[624] = type.toShort()
                    words[625] = if (header) 0 else 1
                    words[626] = if (header) 1 else 0
                    words[627] = if (legacy) 1 else 0
                    put(words, 628, start)
                    put(words, 630, 5000)
                    words[632] = 3
                    val validation = words.copyOf(Libre2Gen1ActivationState.VALIDATE_PATCH_MESSAGE_WORDS)
                    processor.accept(validation)
                    val recovery = ShortArray(Libre2Gen1RecordLifecycle.RECOVERY_MESSAGE_WORDS)
                    recovery[0] = words[625]
                    recovery[1] = if (header) validation[625] else 0
                    recovery[2] = words[627]
                    words.copyInto(recovery, 3, 628, 632)
                    processor.accept(recovery)
                    val clock = ShortArray(Libre2Gen1RecordLifecycle.SCAN_CLOCK_MESSAGE_WORDS)
                    words.copyInto(clock, 0, 630, 632)
                    words.copyInto(clock, 2, 628, 630)
                    clock[4] = words[632]
                    processor.accept(clock)
                    val original = words.take(624)
                    processor.accept(words)
                    assertEquals(1, words[641].toInt())
                    assertEquals(Libre2Gen1RecordLifecycle.nominalWearMinutes(type), words[633].toInt() and 0xffff)
                    assertEquals(recovery[7], words[634])
                    assertEquals(clock.slice(5..8), words.slice(635..638))
                    assertEquals(original, words.take(624))
                }
    }

    @Test
    fun unknownTrendAndPendingQuarterHourSurviveResultProjection() {
        val result = ShortArray(Libre2Gen1ReadingResult.PERSISTED_RESULT_MESSAGE_WORDS)
        result[0] = 130
        result[1] = 100
        result[5] = 1
        result[7] = 0x8000.toShort()
        result[16] = 3
        result[24] = 102
        result[26] = 120
        result[180] = 1

        Libre2Gen1ReadingResult.projectPersisted(result)

        assertEquals(2, result[0].toInt())
        assertEquals(130, result[1].toInt())
        assertEquals(100, result[3].toInt())
        assertEquals(0, result[4].toInt())
        val rate = Float.fromBits((result[6].toInt() and 0xffff) or (result[7].toInt() shl 16))
        assertTrue(rate.isNaN())
        assertEquals(120, result[10].toInt())
        assertEquals(102, result[13].toInt())
        assertEquals(135, result[14].toInt())
        assertEquals(0x8000, result[16].toInt() and 0xffff)
        assertEquals(0, result[17].toInt())
    }
    @Test
    fun latestPublicationUsesTheSameAlarmAndRateEncoding() {
        val words = ShortArray(Libre2Gen1ReadingResult.PUBLICATION_LIFECYCLE_WORDS)
        words[0] = 120
        words[3] = 0x7fc0 // Unknown rate.
        words[4] = (1 shl 6).toShort() // Data-available alarm.
        words[7] = 5000
        words[46] = 1
        words[47] = 1
        val expected = words.copyOf()
        Libre2Gen1ReadingResult.packPublicationLifecycle(expected)
        Libre2Gen1ReadingResult.publicationProcessor().accept(words)
        org.junit.Assert.assertArrayEquals(expected, words)
        assertEquals(1200, words[21].toInt())
        assertEquals(3, words[24].toInt())
        assertEquals(listOf<Short>(0, 0, 0), words.slice(40..42))
        assertEquals(0, words[49].toInt())
        assertEquals(0, words[50].toInt())
    }

    @Test
    fun nfcFollowUpSeparatesRestartHistoryAndActivation() {
        for (status in 0..255) for (glucose in listOf(0, 100)) {
            val plan = Libre2Gen1RecordLifecycle.planScanFollowUp(status, glucose)
            assertEquals(status and 0x40.inv(), plan.status)
            assertEquals(status and 0x40 != 0, plan.restartBle)
            assertEquals(glucose > 0 || (plan.status and 0x7f) <= 9, plan.syncHistory)
        }
        val uid = ByteArray(8) { it.toByte() }
        val other = uid.copyOf().also { it[0] = 9 }
        for (status in listOf(2, 5, 7, 8)) for (glucose in listOf(0, 120)) {
            val expected = glucose != 0 || status == 5 || status == 7
            assertEquals(expected, Libre2Gen1RecordLifecycle.shouldResetAfterActivation(uid, uid.copyOf(), status, glucose, true))
            assertEquals(false, Libre2Gen1RecordLifecycle.shouldResetAfterActivation(uid, other, status, glucose, true))
            assertEquals(false, Libre2Gen1RecordLifecycle.shouldResetAfterActivation(uid, uid, status, glucose, false))
            assertEquals(false, Libre2Gen1RecordLifecycle.shouldResetAfterActivation(null, uid, status, glucose, true))
        }
    }

    @Test
    fun nfcStreamingFollowUpPreservesWarmupAndOtherStatusBits() {
        for (high in listOf(0, 0x0f00, 0xff00)) for (low in 0..255) {
            val status = high or low
            val plan = Libre2Gen1RecordLifecycle.planStreamingFollowUp(status)
            val expectedStatus = when (low) {
                8, 9 -> 0
                0x85, 0x87 -> status and 0x80.inv()
                else -> status
            }
            val expectedAction = when (low) {
                8, 0x85, 0x87 -> Libre2Gen1RecordLifecycle.StreamingAction.ENABLE
                9 -> Libre2Gen1RecordLifecycle.StreamingAction.RESET_BLE
                else -> Libre2Gen1RecordLifecycle.StreamingAction.NONE
            }
            assertEquals(expectedStatus, plan.status)
            assertEquals(expectedAction, plan.action)
        }
    }

    @Test
    fun nfcRawTrendPreservesNativeRingOrderAndAllSixteenSlots() {
        for (pointer in 0..15) {
            val fram = ByteArray(344)
            fram[26] = pointer.toByte()
            for (i in 0..15) {
                val value = 0xc000 or (1000 + i)
                fram[28 + 6 * i] = value.toByte()
                fram[29 + 6 * i] = (value ushr 8).toByte()
            }
            for ((start, end) in listOf(0 to 24, 24 to 320, 320 to 344)) {
                val crc = Libre2Gen2Crypto.crc16(fram, start + 2, end - start - 2)
                fram[start] = crc.toByte()
                fram[start + 1] = (crc ushr 8).toByte()
            }
            val trend = requireNotNull(Libre2Gen1Samples.rawScanTrend(fram))
            val expected = List(16) { (1000 + (pointer + it) % 16).toShort() }
            assertEquals(expected, trend.toList())
            val words = ShortArray(Libre2Gen1RecordLifecycle.SCAN_RECORD_WORDS)
            Libre2Gen1Samples.nfcProcessor(null, null, trend).accept(words)
            assertEquals(1, words[27].toInt())
            assertEquals(1, words[28].toInt())
            assertEquals(expected, words.slice(32..47))
            Libre2Gen1Samples.nfcProcessor(null, null).accept(words)
            assertEquals(0, words[28].toInt())
            fram[40] = (fram[40].toInt() xor 1).toByte()
            assertEquals(null, Libre2Gen1Samples.rawScanTrend(fram))
        }
    }

    @Test
    fun preparesGen1NfcWithoutCalibrationForCorruptOrUnstartedFram() {
        val uid = byteArrayOf(0x90.toByte(), 0xf1.toByte(), 0xa4.toByte(), 5, 0, 0, 7, 0xe0.toByte())
        val patch = byteArrayOf(0x9d.toByte(), 8, 0x30, 1, 0x55, 0xaa.toByte())
        fun checksummed(phase: Int): ByteArray {
            val fram = ByteArray(344)
            fram[4] = phase.toByte()
            for ((start, end) in listOf(0 to 24, 24 to 320, 320 to 344)) {
                val crc = Libre2Gen2Crypto.crc16(fram, start + 2, end - start - 2)
                fram[start] = crc.toByte()
                fram[start + 1] = (crc ushr 8).toByte()
            }
            return fram
        }
        fun prepare(plain: ByteArray): Libre2Gen1ScanInput {
            val raw = requireNotNull(Libre2Gen1Crypto.decryptFram(uid, patch, plain))
            return Libre2Gen1ScanInput.prepare(uid, patch, raw)
        }
        fun admission(input: Libre2Gen1ScanInput): Int {
            val words = ShortArray(31)
            input.processor.accept(words)
            assertEquals(1, words[1].toInt())
            return words[0].toInt()
        }
        val activation = prepare(checksummed(1))
        assertEquals(1, admission(activation))
        assertEquals(null, activation.divisors)
        assertTrue(Libre2Gen1Samples.needsActivation(requireNotNull(activation.decoded)))
        val reading = prepare(checksummed(2))
        assertEquals(2, admission(reading))
        assertTrue(requireNotNull(reading.divisors).isNotEmpty())
        val corrupt = prepare(checksummed(2).apply { this[50] = 1 })
        assertEquals(0, admission(corrupt))
        assertEquals(null, corrupt.divisors)
        val other = patch.copyOf().apply { this[2] = 0x39 }
        assertEquals(null, Libre2Gen1ScanInput.prepare(uid, other, ByteArray(344)).decoded)
        assertEquals(0, admission(Libre2Gen1ScanInput.prepare(uid, patch, ByteArray(343))))
    }

    @Test
    fun failedNfcCacheUpdateCannotReuseScanFlagAsSuccess() {
        val initial = ShortArray(626)
        Libre2Gen1ActivationState.initialize(initial)
        val processors = listOf(
            Libre2Gen1Samples.nfcProcessor(null, null),
            Libre2Gen1Samples.nfcProcessor(ShortArray(258), FloatArray(0)),
            Libre2Gen1Samples.nfcProcessor(ShortArray(257), floatArrayOf(1f)),
        )
        for (processor in processors) {
            for (size in listOf(Libre2Gen1NumericPipeline.FRAME_PIPELINE_WORDS,
                                Libre2Gen1NumericPipeline.PROJECTED_FRAME_WORDS)) {
                val words = initial.copyOf(size)
                words[626] = 1 // NFC flag, not a cache-update success marker.
                words[1825] = 1 // Stale output from a previous call.
                if (size == Libre2Gen1NumericPipeline.PROJECTED_FRAME_WORDS) words[1978] = 1
                processor.accept(words)
                assertEquals(0, words[1825].toInt())
                assertEquals(initial.take(624), words.take(624))
                if (size == Libre2Gen1NumericPipeline.PROJECTED_FRAME_WORDS)
                    assertEquals(0, words[1978].toInt())
            }
            val checked = initial.copyOf(Libre2Gen1NfcConfiguration.CHECKED_MESSAGE_WORDS)
            checked[626] = 1
            checked[627] = 1
            processor.accept(checked)
            assertEquals(0, checked[626].toInt())
            assertEquals(initial.take(624), checked.take(624))
        }
    }

    @Test
    fun historyCalibrationBatchPreservesExportUnitsAndTruncation() {
        val at = 1_700_000_000L
        val rows = longArrayOf(at - 60, 1000, at, 1015, at + 86400, 1200, at + 90000000, 1234)
        val actual = Libre2Gen1ReadingResult.calibrateHistoryBatch(rows, at, 1.15, 2.35)
        val expected = LongArray(rows.size / 2) { index ->
            val raw = rows[2 * index + 1] / 10.0
            val elapsed = rows[2 * index] - at
            val adjusted = raw * 1.15 + 2.35
            val weight = if (elapsed <= 0) 1.0 else
                2.0 / (1.0 + kotlin.math.exp(2.3148148148148148e-6 * elapsed))
            ((weight * adjusted + (1.0 - weight) * raw) * 10.0).toLong()
        }
        org.junit.Assert.assertArrayEquals(expected, actual)
        org.junit.Assert.assertArrayEquals(longArrayOf(1000, 1015, 1200, 1234),
            Libre2Gen1ReadingResult.calibrateHistoryBatch(rows, at, Double.NaN, 0.0))
        assertEquals(0, Libre2Gen1ReadingResult.calibrateHistoryBatch(LongArray(0), at, 1.0, 0.0).size)
    }

    @Test
    fun gen1HistoryExportMatchesStreamIdClockMinuteAndScanPrecedence() {
        // Stored history matches stream by id, then by clock minute; a
        // standalone point inside a stream gap supplies both lanes.
        val rows = longArrayOf(
            5, 2, 4,
            600, 10, 1111, 0,
            665, 11, 1222, 0,
            800, 13, 1333, 0,
            1205, 20, 1444, 0,
            1805, 30, 1555, 0,
            1210, 20, 1600, 0,
            1805, 30, 1700, 1,
            605, 10, 1000, 0,
            670, 12, 1100, 0,
            900, 15, 1200, 0,
            2400, 40, 1300, 0,
        )
        val expected = longArrayOf(
            605, 1000, 1111,
            670, 1100, 1222,
            800, 0, 1333,
            900, 1200, 0,
            1210, 1600, 1444,
            1805, 1700, 1555,
            2400, 1300, 0,
        )
        org.junit.Assert.assertArrayEquals(expected,
            Libre2Gen1ReadingResult.exportHistory(rows, 0, 0, 1.0, 0.0, false, false))
        org.junit.Assert.assertArrayEquals(expected.copyOfRange(6, expected.size),
            Libre2Gen1ReadingResult.exportHistory(rows, 670, 0, 1.0, 0.0, false, false))
        val calibrated = requireNotNull(Libre2Gen1ReadingResult.exportHistory(
            rows, 0, 2400, 2.0, 0.0, true, false))
        assertEquals(2000L, calibrated[1])
        assertEquals(2222L, calibrated[2])
        assertEquals(1700L, calibrated[16]) // Resolved scan is not calibrated twice.
        assertEquals(3110L, calibrated[17])
        org.junit.Assert.assertArrayEquals(longArrayOf(800, 1333, 1205, 1444, 1805, 1555),
            Libre2Gen1ReadingResult.exportHistory(rows, 670, 0, 1.0, 0.0, false, true))
        assertEquals(null, Libre2Gen1ReadingResult.exportHistory(rows, 2400, 0, 1.0, 0.0, false, false))
    }

    @Test
    fun gen1ConnectionPolicyPreservesReconnectAndRecoveryBoundaries() {
        val p = Libre2Gen1ConnectionPolicy
        assertFalse(p.needsReconnect(true, false, 1000, 150999))
        assertTrue(p.needsReconnect(true, false, 1000, 151000))
        assertFalse(p.needsReconnect(false, false, -1, 1001))
        assertTrue(p.needsReconnect(false, true, -1, 1001))
        assertTrue(p.needsReconnect(true, true, 1000, 1001))
        assertTrue(p.needsReconnect(true, false, -1, 1001))
        assertFalse(p.shouldEscalate(2, 0, 150000))
        assertFalse(p.shouldEscalate(3, 0, 149999))
        assertTrue(p.shouldEscalate(3, 0, 150000))
        assertFalse(p.shouldEscalate(3, -1, 150000))
        assertTrue(p.mayArmEscalation(false, 2, false))
        assertFalse(p.mayArmEscalation(true, 2, false))
        assertFalse(p.mayArmEscalation(false, 3, false))
        assertFalse(p.mayArmEscalation(false, 2, true))
        assertEquals("outage-limit", p.recoverySkip(3, 1))
        assertEquals("cooldown", p.recoverySkip(2, 1))
        assertEquals(null, p.recoverySkip(2, 0))
        assertEquals(listOf(8000L, 12000L, 24000L), (1..3).map(p::recoveryDelay))
        assertTrue(p.countFailedAttempt(0, true, false, 0))
        assertFalse(p.countFailedAttempt(1, true, false, 0))
        assertFalse(p.countFailedAttempt(0, false, false, 0))
        assertTrue(p.shouldResetRadio(19, true))
        assertFalse(p.shouldResetRadio(19, false))
        assertFalse(p.shouldResetRadio(133, true))
        assertTrue(p.retryBusyWrite(1))
        assertFalse(p.retryBusyWrite(2))
    }

    @Test
    fun nfcRawHistoryUsesAllRingPositionsAndManagedPlannerInput() {
        for (pointer in 0..31) {
            val fram = ByteArray(344)
            fram[27] = pointer.toByte()
            for (i in 0..31) {
                val value = 0xc000 or (1000 + i)
                fram[124 + 6 * i] = value.toByte()
                fram[125 + 6 * i] = (value ushr 8).toByte()
            }
            for ((start, end) in listOf(0 to 24, 24 to 320, 320 to 344)) {
                val crc = Libre2Gen2Crypto.crc16(fram, start + 2, end - start - 2)
                fram[start] = crc.toByte()
                fram[start + 1] = (crc ushr 8).toByte()
            }
            val raw = requireNotNull(Libre2Gen1Samples.rawScanHistory(fram))
            assertEquals(List(32) { (1000 + (pointer + it) % 32).toShort() }, raw.toList())
            val plan = ShortArray(Libre2Gen1ScanHistory.RAW_INPUT_MESSAGE_WORDS)
            plan[0] = 1
            plan[3] = 32
            plan[4] = 15
            plan[10] = 15
            plan[11] = 1
            plan[13] = 100
            plan[15] = 99
            Libre2Gen1Samples.nfcProcessor(null, null, null, raw).accept(plan)
            assertEquals(1, plan[269].toInt())
            assertEquals(1, plan[9].toInt())
            assertEquals(raw[0], plan[15])
            Libre2Gen1Samples.nfcProcessor(null, null).accept(plan)
            assertEquals(0, plan[269].toInt())
            assertEquals(0, plan[9].toInt())
            fram[130] = (fram[130].toInt() xor 1).toByte()
            assertEquals(null, Libre2Gen1Samples.rawScanHistory(fram))
        }
    }

    @Test
    fun nfcRawTrendPlannerConsumesVerifiedRingWithoutNativeSamples() {
        val raw = ShortArray(16) { (1000 + it).toShort() }
        val words = ShortArray(Libre2Gen1RawTrend.RAW_INPUT_MESSAGE_WORDS)
        words[0] = 100
        val now = 1700000000
        words[2] = now.toShort()
        words[3] = (now ushr 16).toShort()
        words[4] = 25000
        Libre2Gen1Samples.nfcProcessor(null, null, raw).accept(words)
        assertEquals(1, words[406].toInt())
        assertEquals(15, words[0].toInt())
        for (i in 0..14) assertEquals(raw[i], words[8 + 5 * i])
        Libre2Gen1Samples.nfcProcessor(null, null).accept(words)
        assertEquals(0, words[406].toInt())
    }

    @Test
    fun nfcAdmissionKeepsActivationFramWithoutRequiringNumericInputs() {
        fun admission(records: ShortArray?, divisors: FloatArray?): Int {
            val message = ShortArray(31)
            Libre2Gen1Samples.nfcProcessor(records, divisors).accept(message)
            assertEquals(1, message[1].toInt())
            return message[0].toInt()
        }
        val records = ShortArray(258)
        assertEquals(0, admission(null, null))
        assertEquals(0, admission(ShortArray(257), floatArrayOf(1f)))
        assertEquals(0, admission(records, floatArrayOf(1f)))
        records[253] = 1 // Validated checksums.
        assertEquals(1, admission(records, null))
        records[256] = 1 // Readable phase.
        assertEquals(0, admission(records, null))
        assertEquals(0, admission(records, FloatArray(0)))
        assertEquals(2, admission(records, floatArrayOf(1f)))
    }

}
