package tk.glucodata.drivers.libre2

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.function.Consumer

/** Prepares sample data for the shared Libre 2 processing pipeline. */
internal object Libre2Gen1Samples {
    private val trendLags = intArrayOf(0, 2, 4, 6, 7, 12, 15)

    fun decode(payload: ByteArray): IntArray {
        val minute = word(payload, 40)
        val completedHistory = (minute - 2).coerceAtLeast(0) / 15
        val firstTrendMinute = maxOf(1, minute - 15)
        val firstHistoryIndex = maxOf(1, completedHistory - 31)
        val trendCount = minOf(minute, 16)
        val historyCount = minOf(completedHistory, 32)
        // JNI layout: ten sample triples, minute, four window fields, ten sample positions.
        return IntArray(45).also { samples ->
            samples[30] = minute
            samples[31] = firstTrendMinute
            samples[32] = trendCount
            samples[33] = firstHistoryIndex
            samples[34] = historyCount
            for (index in 0 until 10) {
                val offset = index * 4
                val bits = (payload[offset].toInt() and 0xff) or
                    ((payload[offset + 1].toInt() and 0xff) shl 8) or
                    ((payload[offset + 2].toInt() and 0xff) shl 16) or
                    (payload[offset + 3].toInt() shl 24)
                val delta = (bits ushr 26) and 31
                samples[index * 3] = bits and 0x3fff
                samples[index * 3 + 1] = (bits ushr 14) and 0xfff
                samples[index * 3 + 2] = if (bits < 0) -delta else delta
                samples[35 + index] = if (index < trendLags.size) {
                    minute - trendLags[index] - firstTrendMinute
                } else {
                    completedHistory - (index - trendLags.size) - firstHistoryIndex
                }
            }
        }
    }

    internal class Processor(private val merge: (ShortArray) -> Unit) : Consumer<ShortArray> {
        override fun accept(words: ShortArray) = merge(words)

        // The mapped range is borrowed only for this synchronous call.
        fun writeHistoryResolved(words: ShortArray, destination: ByteBuffer): Long =
            Libre2Gen1ScanHistory.writeHistoryResolved(words, destination)

        // The buffer is a single mapped database record and must never escape this call.
        fun writeRecord(words: ShortArray, destination: ByteBuffer): Boolean {
            if (destination.isReadOnly || destination.limit() != destination.capacity()) return false
            if (words.size == Libre2Gen1RecordLifecycle.ROSTER_LINK_WORDS)
                return Libre2Gen1RecordLifecycle.linkRosterRecord(words, destination)
            if (words.size == Libre2Gen1RecordLifecycle.ROSTER_RECORD_WORDS)
                return Libre2Gen1RecordLifecycle.writeRosterRecord(words, destination)
            if (words.size == Libre2Gen1StreamHistory.HISTORY_BASELINE_WORDS)
                return Libre2Gen1StreamHistory.initializeHistoryBaseline(words, destination)
            if (words.size == Libre2Gen1StreamHistory.HISTORY_CURSOR_WORDS)
                return Libre2Gen1StreamHistory.commitHistoryCursors(words, destination)
            if (words.size == Libre2Gen1StreamHistory.BOUNDED_APPEND_METADATA_WORDS)
                return Libre2Gen1StreamHistory.planBoundedAppendMetadata(words, destination)
            if (words.size == Libre2Gen1StreamHistory.APPEND_METADATA_WORDS)
                return Libre2Gen1StreamHistory.commitAppendMetadata(words, destination)
            if (words.size == Libre2Gen1ScanHistory.SCAN_START_CURSOR_WORDS && destination.capacity() == Int.SIZE_BYTES)
                return Libre2Gen1ScanHistory.commitScanStart(words, destination)
            if (words.size == Libre2Gen1ScanHistory.SYNC_COMMIT_WORDS)
                return Libre2Gen1ScanHistory.commitScanSynchronization(words, destination)
            if (words.size == Libre2Gen1ScanHistory.SCAN_END_CURSOR_WORDS)
                return Libre2Gen1ScanHistory.advanceScanEnd(words, destination)
            if (words.size == Libre2Gen1ScanHistory.REWIND_CURSORS_WORDS)
                return Libre2Gen1ScanHistory.rewindCursors(words, destination)
            if (words.size == Libre2Gen1ScanHistory.HISTORY_BATCH_WORDS)
                return Libre2Gen1ScanHistory.writeHistoryBatch(words, destination)
            if (words.size == 1 && destination.capacity() == 1) {
                destination.put(0, words[0].toByte())
                return true
            }
            if (destination.capacity() != words.size * Short.SIZE_BYTES) return false
            destination.order(ByteOrder.LITTLE_ENDIAN)
            when (words.size) {
                1 -> destination.putShort(0, words[0])
                2 -> destination.putInt(0, (words[0].toInt() and 0xffff) or (words[1].toInt() shl 16))
                6, 10, 16 -> for (index in words.indices) destination.putShort(2 * index, words[index])
                else -> return false
            }
            return true
        }
    }

    private const val BLE_CONFIGURATION_WORDS = 631
    const val CHECKED_BLE_CONFIGURATION_WORDS = 638
    private const val BLE_CACHE_OFFSET = 0x194 / 2
    private const val BLE_FLAGS_OFFSET = 0x192 / 2

    fun windowMerger(samples: IntArray): Consumer<ShortArray> = windowMerger(samples, null)

    fun windowMerger(samples: IntArray, onTemperature: ((Float?) -> Unit)?): Consumer<ShortArray> = Processor { state ->
        if (processNumericMessage(state)) return@Processor
        if (state.size == Libre2Gen1NumericPipeline.FRAME_PIPELINE_WORDS ||
            state.size == Libre2Gen1NumericPipeline.PROJECTED_FRAME_WORDS) {
            Libre2Gen1NumericPipeline.processFrame(state) { mergeBleConfiguration(it, samples) }
            onTemperature?.invoke(currentTemperature(state, samples))
            return@Processor
        }
        check(state.size == BLE_CONFIGURATION_WORDS || state.size == CHECKED_BLE_CONFIGURATION_WORDS) {
            "Unexpected Gen1 BLE processing message"
        }
        if (state.size == CHECKED_BLE_CONFIGURATION_WORDS) {
            state[626] = 0
            state[627] = 1
            if (!Libre2Gen1ActivationState.configurationChecksumValid(state)) return@Processor
        }
        mergeBleConfiguration(state, samples)
    }

    private fun currentTemperature(state: ShortArray, samples: IntArray): Float? {
        if (state[1825].toInt() != 1 || state[1824].toInt() != 0 || samples[0] == 0) return null
        val current = samples[35] // zero-lag BLE sample in the trend window
        if (current !in 0..15 || current >= samples[32]) return null
        // Numeric result starts at 624. Each trend record at 240 has ten words.
        // +8 is validated measured temperature, +6 may contain the 32.5 °C fallback.
        val offset = 624 + 240 + 10 * current + 8
        val bits = (state[offset].toInt() and 0xffff) or (state[offset + 1].toInt() shl 16)
        return Float.fromBits(bits).takeIf { it > 0f && it < 50f }
    }

    private fun mergeBleConfiguration(state: ShortArray, samples: IntArray) {
        val oldMinute = state[0x10 / 2].toInt() and 0xffff
        val thermistor = state[0x186 / 2].toInt() and 0xffff
        val reuse = (state[BLE_FLAGS_OFFSET].toInt() and 0x0200) == 0
        val oldTrendStart = maxOf(1, oldMinute - 15)
        val oldHistoryStart = maxOf(1, (oldMinute - 2).coerceAtLeast(0) / 15 - 31)
        val merged = ShortArray(240)
        mergeWindow(state, merged, 0, 16, samples[31] - oldTrendStart, reuse)
        mergeWindow(state, merged, 80, 32, samples[33] - oldHistoryStart, reuse)
        for (index in 0 until 10) {
            val trend = index < trendLags.size
            val position = samples[35 + index]
            val count = if (trend) samples[32] else samples[34]
            if (position !in 0 until count) continue

            val slot = (if (trend) 0 else 80) + position * 5
            val adc = samples[3 * index]
            val temperature = samples[3 * index + 1]
            if (adc == 0) {
                merged.fill(0, slot, slot + 4)
                merged[slot + 4] = (0x8000 or temperature).toShort()
            } else {
                merged[slot] = adc.toShort()
                merged[slot + 1] = temperature.toShort()
                merged[slot + 2] = 0
                merged[slot + 3] = (thermistor + samples[3 * index + 2]).toShort()
                merged[slot + 4] = 0
            }
        }
        merged.copyInto(state, BLE_CACHE_OFFSET)
        state[4 / 2] = state[624]
        state[6 / 2] = state[625]
        state[0xe / 2] = samples[30].toShort()
        state[0x10 / 2] = samples[30].toShort()
        state[BLE_FLAGS_OFFSET] = (state[BLE_FLAGS_OFFSET].toInt() or 0x0400).toShort()
        state[626] = 1
    }

    private const val NFC_FRAME_ADMISSION_WORDS = 31

    /** 0: refuse, 1: retain verified FRAM for activation, 2: numeric scan. */
    fun admission(records: ShortArray?, hasDivisors: Boolean): Int = when {
        records == null || records.size != 258 || records[253].toInt() != 1 -> 0
        records[256].toInt() != 1 -> 1
        !hasDivisors -> 0
        else -> 2
    }

    fun nfcProcessor(records: ShortArray?, divisors: FloatArray?, rawTrend: ShortArray? = null,
                     rawHistory: ShortArray? = null): Consumer<ShortArray> =
        Processor { state ->
            if (state.size == Libre2Gen1Checkpoint.INVALIDATE_MESSAGE_WORDS) {
                Libre2Gen1Checkpoint.invalidateState(state)
            } else if (state.size == NFC_FRAME_ADMISSION_WORDS) {
                state[0] = admission(records, divisors != null && divisors.isNotEmpty()).toShort()
                state[1] = 1
            } else if (state.size == Libre2Gen1NumericPipeline.FRAME_PIPELINE_WORDS ||
                state.size == Libre2Gen1NumericPipeline.PROJECTED_FRAME_WORDS
            ) {
                Libre2Gen1NumericPipeline.processFrame(state) {
                    if (records != null && divisors != null) {
                        Libre2Gen1NfcConfiguration.apply(it, records, divisors)
                    }
                }
            } else if (state.size == Libre2Gen1NfcConfiguration.MESSAGE_WORDS) {
                state[626] = 0
                if (records != null && divisors != null) Libre2Gen1NfcConfiguration.apply(state, records, divisors)
            } else if (state.size == Libre2Gen1NfcConfiguration.CHECKED_MESSAGE_WORDS) {
                state[626] = 0
                state[627] = 0
                if (records != null && divisors != null) Libre2Gen1NfcConfiguration.applyChecked(state, records, divisors)
            } else if (state.size == Libre2Gen1ScanHistory.RAW_INPUT_MESSAGE_WORDS) {
                Libre2Gen1ScanHistory.applyRawInput(state, rawHistory)
            } else if (state.size == Libre2Gen1RawTrend.RAW_INPUT_MESSAGE_WORDS) {
                Libre2Gen1RawTrend.applyRawInput(state, rawTrend)
            } else if (state.size == Libre2Gen1RecordLifecycle.SCAN_RECORD_WORDS) {
                Libre2Gen1RecordLifecycle.planScanRecord(state)
                state[28] = 0
                if (rawTrend?.size == 16 && state[27].toInt() == 1) {
                    rawTrend.copyInto(state, 32)
                    state[28] = 1
                }
            } else if (state.size == NFC_ACTIVATION_WORDS) {
                val offset = Libre2Gen1ReadingResult.NFC_STATUS_MESSAGE_WORDS
                val fram = ByteArray(Libre2Gen1Crypto.FRAM_SIZE) { index ->
                    (state[offset + index / 2].toInt() ushr (8 * (index % 2))).toByte()
                }
                state[11] = if (needsActivation(fram)) 1 else 0
                Libre2Gen1ReadingResult.planNfcCompletion(state)
            } else {
                check(processNumericMessage(state)) { "Unexpected Gen1 NFC processing message" }
            }
        }

    private fun processNumericMessage(state: ShortArray): Boolean {
        when (state.size) {
            3 -> Libre2Gen1ActivationState.elapsedSeconds(state)
            Libre2Gen1ActivationState.ACTIVATION_START_WORDS -> Libre2Gen1ActivationState.estimateActivationStart(state)
            4 -> Libre2Gen1RecordLifecycle.selectScanAction(state)
            5 -> Libre2Gen1RecordLifecycle.selectFinishedScan(state)
            Libre2Gen1RecordLifecycle.SCAN_LIFECYCLE_WORDS -> Libre2Gen1RecordLifecycle.planScanLifecycle(state)
            Libre2Gen1RecordLifecycle.SCAN_RECORD_WORDS -> Libre2Gen1RecordLifecycle.planScanRecord(state)
            Libre2Gen1RecordLifecycle.REBUILT_STATE_WORDS -> Libre2Gen1RecordLifecycle.planRebuiltState(state)
            8 -> Libre2Gen1NumericInputs.qualifyCurrent(state)
            Libre2Gen1RecordLifecycle.RECOVERY_MESSAGE_WORDS -> Libre2Gen1RecordLifecycle.selectNfcStateRecovery(state)
            Libre2Gen1StreamHistory.BLE_STATE_MESSAGE_WORDS -> Libre2Gen1StreamHistory.planBleState(state)
            Libre2Gen1StreamHistory.FRAME_SAVE_MESSAGE_WORDS -> Libre2Gen1StreamHistory.planFrameSave(state)
            Libre2Gen1StreamHistory.FRAME_COMPLETION_WORDS -> Libre2Gen1StreamHistory.planFrameCompletion(state)
            Libre2Gen1ReadingResult.PUBLICATION_MESSAGE_WORDS -> Libre2Gen1ReadingResult.packPublication(state)
            Libre2Gen1ReadingResult.PUBLICATION_LIFECYCLE_WORDS -> Libre2Gen1ReadingResult.packPublicationLifecycle(state)
            Libre2Gen1ReadingResult.NFC_STATUS_MESSAGE_WORDS -> Libre2Gen1ReadingResult.planNfcCompletion(state)
            Libre2Gen1StreamHistory.POLL_SAVE_MESSAGE_WORDS -> Libre2Gen1StreamHistory.planPollSave(state)
            Libre2Gen1StreamHistory.POLL_RECORD_MESSAGE_WORDS -> Libre2Gen1StreamHistory.planPollRecord(state)
            Libre2Gen1RecordLifecycle.ROSTER_METADATA_WORDS -> Libre2Gen1RecordLifecycle.planRosterMetadata(state)
            Libre2Gen1RecordLifecycle.REGISTRATION_MESSAGE_WORDS -> Libre2Gen1RecordLifecycle.planRegistration(state)
            Libre2Gen1RecordLifecycle.PATCH_TIMING_MESSAGE_WORDS -> Libre2Gen1RecordLifecycle.planPatchTiming(state)
            Libre2Gen1RecordLifecycle.SCAN_IDENTITY_MESSAGE_WORDS -> Libre2Gen1RecordLifecycle.planScanIdentity(state)
            Libre2Gen1RecordLifecycle.SCAN_CLOCK_MESSAGE_WORDS -> Libre2Gen1RecordLifecycle.planScanClock(state)
            Libre2Gen1RecordLifecycle.NFC_OPEN_MESSAGE_WORDS -> Libre2Gen1RecordLifecycle.planNfcOpen(state)
            Libre2Gen1RecordLifecycle.ERROR_EPISODE_MESSAGE_WORDS -> Libre2Gen1RecordLifecycle.planErrorEpisode(state)
            14 -> Libre2Gen1StreamHistory.apply(state)
            Libre2Gen1ScanHistory.SYNC_MESSAGE_WORDS -> Libre2Gen1ScanHistory.planSync(state)
            Libre2Gen1ScanHistory.SCAN_COMMIT_MESSAGE_WORDS -> Libre2Gen1ScanHistory.planScanCommit(state)
            Libre2Gen1ScanHistory.MESSAGE_WORDS -> Libre2Gen1ScanHistory.apply(state)
            Libre2Gen1ScanHistory.POSITION_MESSAGE_WORDS -> Libre2Gen1ScanHistory.planPositions(state)
            Libre2Gen1ScanHistory.SCAN_LAYOUT_MESSAGE_WORDS -> Libre2Gen1ScanHistory.planScanLayout(state)
            Libre2Gen1ScanHistory.HISTORY_START_MESSAGE_WORDS -> Libre2Gen1ScanHistory.planHistoryStart(state)
            406 -> Libre2Gen1RawTrend.apply(state)
            24 -> Libre2Gen1ReadingResult.apply(state)
            Libre2Gen1ReadingResult.PERSISTED_RESULT_MESSAGE_WORDS -> Libre2Gen1ReadingResult.projectPersisted(state)
            96 -> Libre2Gen1HistoryFilter.apply(state)
            108 -> Libre2Gen1SignalCorrection.apply(state)
            156 -> Libre2Gen1CurrentProjection.apply(state)
            158 -> Libre2Gen1ReportedHistory.apply(state)
            262 -> Libre2Gen1HistoryMerge.apply(state)
            552 -> Libre2Gen1RawCalibration.apply(state)
            625 -> Libre2Gen1NumericInputs.apply(state)
            626 -> Libre2Gen1ActivationState.initialize(state)
            628 -> Libre2Gen1ActivationState.complete(state)
            Libre2Gen1ActivationState.CHECKED_COMPLETION_WORDS -> Libre2Gen1ActivationState.completeChecked(state)
            Libre2Gen1ActivationState.VALIDATE_MESSAGE_WORDS -> Libre2Gen1ActivationState.validateSavedConfiguration(state)
            Libre2Gen1ActivationState.VALIDATE_PATCH_MESSAGE_WORDS -> Libre2Gen1ActivationState.planBleSavedState(state)
            Libre2Gen1ActivationState.RESTORE_MESSAGE_WORDS -> Libre2Gen1ActivationState.restoreStart(state)
            Libre2Gen1ActivationState.CHECKSUM_MESSAGE_WORDS -> Libre2Gen1ActivationState.validateConfigurationChecksum(state)
            899 -> Libre2Gen1StateWriter.apply(state)
            Libre2Gen1Checkpoint.READ_MESSAGE_WORDS -> Libre2Gen1Checkpoint.readState(state)
            Libre2Gen1NumericPipeline.MESSAGE_WORDS -> Libre2Gen1NumericPipeline.apply(state)
            Libre2Gen1NumericPipeline.CONFIGURATION_PIPELINE_WORDS -> Libre2Gen1NumericPipeline.processConfiguration(state)
            else -> return false
        }
        return true
    }

    private fun mergeWindow(
        previous: ShortArray, merged: ShortArray, offset: Int, count: Int, shift: Int, reuse: Boolean,
    ) {
        for (index in 0 until count) {
            val source = index + shift
            val destination = offset + index * 5
            if (reuse && source in 0 until count) {
                val start = BLE_CACHE_OFFSET + offset + source * 5
                previous.copyInto(merged, destination, start, start + 5)
            } else {
                merged[destination + 4] = 0x8000.toShort()
            }
        }
    }

    /** Builds the chronological trend and history windows with their aligned minute and factory metadata. */
    private const val NFC_ACTIVATION_WORDS =
        Libre2Gen1ReadingResult.NFC_STATUS_MESSAGE_WORDS + Libre2Gen1Crypto.FRAM_SIZE / 2

    fun needsActivation(fram: ByteArray): Boolean =
        fram.size == Libre2Gen1Crypto.FRAM_SIZE && unsigned(fram, 4) == 1 &&
            word(fram, 316) == 0 && readingMinute(fram, 0) != null && validFramChecksums(fram)

    private fun readingMinute(fram: ByteArray, age: Int): Int? {
        val trendPointer = unsigned(fram, 26)
        val historyPointer = unsigned(fram, 27)
        if (trendPointer >= 16 || historyPointer >= 32) return null
        val lag = (age - trendPointer) and 15
        return if (lag <= minOf(age, 5)) age - lag else null
    }

    fun prepareFram(fram: ByteArray): ShortArray? {
        if (fram.size != Libre2Gen1Crypto.FRAM_SIZE) return null
        val framAge = word(fram, 316)
        val footerAge = word(fram, 0x146)
        val age = if (footerAge in 1..framAge) footerAge else framAge
        val minute = readingMinute(fram, age) ?: return null
        val trendPointer = unsigned(fram, 26)
        val historyPointer = unsigned(fram, 27)
        val thermistor = (unsigned(fram, 0x156) ushr 4) or (unsigned(fram, 0x157) shl 4)
        val records = ShortArray(258)
        unpackRing(fram, 28, 16, if (minute < 16) 0 else trendPointer,
            minOf(minute, 16), thermistor, records, 0)
        unpackRing(fram, 124, 32, if (minute < 482) 0 else historyPointer,
            minOf((minute - 2).coerceAtLeast(0) / 15, 32), thermistor, records, 80)
        // JNI layout: 80 trend words, 160 history words, minute, then factory metadata.
        records[240] = minute.toShort()
        records[241] = (word(fram, 0x151) and 0x3fff).toShort()
        val lower = unsigned(fram, 0x150)
        records[242] = (if (unsigned(fram, 0x154) and 2 != 0) -lower else lower).toShort()
        records[243] = thermistor.toShort()
        records[244] = ((word(fram, 2) ushr 3) and 1023).toShort()
        records[245] = word(fram, 0x144).toShort()
        records[246] = (unsigned(fram, 2) and 7).toShort()
        records[247] = (unsigned(fram, 0x14e) and 31).toShort()
        records[248] = (unsigned(fram, 0x14f) and 63).toShort()
        Libre2Gen1Factory.writeCoefficients(records[244].toInt(), records, 249)
        records[253] = if (validFramChecksums(fram)) 1 else 0
        records[254] = framAge.toShort()
        records[255] = footerAge.toShort()
        records[256] = if (unsigned(fram, 4) in 2..4) 1 else 0
        records[257] = (framAge - age).toShort()
        return records
    }

    /** Existing trends.dat layout: all sixteen 14-bit ADC samples in ring-pointer order.
     * Unlike the numeric input window, this also retains the unused slots of a young sensor.
     */
    fun rawScanTrend(fram: ByteArray): ShortArray? = rawRing(fram, 26, 28, 16)

    /** All 32 raw history slots in the same ring order used by the legacy store. */
    fun rawScanHistory(fram: ByteArray): ShortArray? = rawRing(fram, 27, 124, 32)

    private fun rawRing(fram: ByteArray, pointerOffset: Int, start: Int, count: Int): ShortArray? {
        if (fram.size != Libre2Gen1Crypto.FRAM_SIZE || !validFramChecksums(fram)) return null
        val pointer = unsigned(fram, pointerOffset)
        if (pointer >= count) return null
        return ShortArray(count) { index ->
            (word(fram, start + 6 * ((pointer + index) % count)) and 0x3fff).toShort()
        }
    }

    fun factoryDivisors(records: ShortArray): FloatArray =
        Libre2Gen1Factory.divisorByStorageDays(records[244].toInt(), records[246].toInt())

    private fun unpackRing(
        fram: ByteArray, start: Int, size: Int, pointer: Int, count: Int, thermistor: Int,
        records: ShortArray, destination: Int,
    ) {
        for (index in 0 until count) {
            val offset = start + 6 * ((pointer + index) % size)
            var bits = 0L
            for (byte in 0 until 6) {
                bits = bits or (unsigned(fram, offset + byte).toLong() shl (8 * byte))
            }
            val delta = ((bits ushr 38) and 0x1ff).toInt()
            val slot = destination + 5 * index
            records[slot] = (bits and 0x3fff).toShort()
            records[slot + 1] = ((bits ushr 26) and 0xfff).toShort()
            records[slot + 2] = ((bits ushr 14) and 0xc00).toShort()
            records[slot + 3] = (thermistor + if (bits ushr 47 == 0L) delta else -delta).toShort()
            records[slot + 4] = ((bits ushr 14) and 0x3ff).toShort()
        }
    }

    private fun validSection(fram: ByteArray, start: Int, end: Int): Boolean {
        val payloadStart = start + 2
        return Libre2Gen2Crypto.crc16(fram, payloadStart, end - payloadStart) == word(fram, start)
    }

    private fun validFramChecksums(fram: ByteArray): Boolean =
        validSection(fram, 0, 24) && validSection(fram, 24, 320) && validSection(fram, 320, 344)

    private fun word(bytes: ByteArray, offset: Int): Int =
        unsigned(bytes, offset) or (unsigned(bytes, offset + 1) shl 8)

    private fun unsigned(bytes: ByteArray, offset: Int): Int = bytes[offset].toInt() and 0xff
}
