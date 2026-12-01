package tk.glucodata.drivers.libre2

import kotlin.math.exp
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Libre2Gen1UserCalibrationTest {
    @Test
    fun cloneAcknowledgementRequiresTheExactTransmittedSnapshot() {
        val model = Libre2Gen1UserCalibration
        assertEquals(5, model.cloneAcknowledgedCursor(5, 2, 2, 5, 2, true))
        assertEquals(2, model.cloneAcknowledgedCursor(2, 5, 2, 2, 5, true))
        assertEquals(0, model.cloneAcknowledgedCursor(0, 5, 0, 0, 5, true))
        assertEquals(-1, model.cloneAcknowledgedCursor(5, 2, 2, 5, 2, false))
        assertEquals(-1, model.cloneAcknowledgedCursor(5, 2, 2, 4, 2, true))
        assertEquals(-1, model.cloneAcknowledgedCursor(5, 2, 2, 5, 1, true))
        assertEquals(-1, model.cloneAcknowledgedCursor(5, 2, 1, 5, 2, true))
        assertEquals(-1, model.cloneAcknowledgedCursor(5, 5, 5, 5, 5, true))
        assertEquals(-1, model.cloneAcknowledgedCursor(51, 2, 2, 51, 2, true))
    }

    @Test
    fun cloneCursorHonoursUnsignedTimeAndRecordCapacity() {
        val model = Libre2Gen1UserCalibration
        val max = 0xffffffffL
        assertEquals(1, model.cloneCursorAt(longArrayOf(max - 1, max, max), max))
        assertEquals(50, model.cloneCursorAt(LongArray(50) { it.toLong() }, max))
        assertEquals(-1, model.cloneCursorAt(LongArray(51), max))
        assertEquals(-1, model.cloneCursorAt(longArrayOf(max + 1), max))
        assertEquals(-1, model.cloneCursorAt(longArrayOf(-1), max))
        assertEquals(-1, model.cloneCursorAt(longArrayOf(max), max + 1))
        assertEquals(-1, model.cloneCursorAt(longArrayOf(max), -1))
        assertEquals(5, model.cloneSendStart(5, max))
        assertEquals(-1, model.cloneSendStart(5, max + 1))
        assertEquals(-1, model.cloneSendStart(5, -1))
    }

    @Test
    fun cloneAcknowledgementChecksUnsignedCursorAndUnchangedCount() {
        val model = Libre2Gen1UserCalibration
        val max = 0xffffffffL
        assertEquals(5, model.cloneAcknowledgedCursor(5, max, 5, 5, max, true))
        assertEquals(-1, model.cloneAcknowledgedCursor(5, max, 5, 5, max - 1, true))
        assertEquals(-1, model.cloneAcknowledgedCursor(5, max, 5, 4, max, true))
        assertEquals(-1, model.cloneAcknowledgedCursor(5, max + 1, 5, 5, max + 1, true))
        assertEquals(-1, model.cloneAcknowledgedCursor(5, max, 5, 5, max, false))
    }

    @Test
    fun calibrationExportRejectsOverflowBeforeNarrowingAndPreservesValidUnsignedTime() {
        val model = Libre2Gen1UserCalibration
        val max = 0xffffffffL
        val empty = doubleArrayOf()
        assertArrayEquals(intArrayOf(100, Int.MAX_VALUE),
            model.calibrateExportBatch(empty, longArrayOf(max, 100, max, Int.MAX_VALUE.toLong()), false))
        for (invalid in listOf(longArrayOf(max + 1, 100), longArrayOf(max, 0),
            longArrayOf(max, -1), longArrayOf(max, Int.MAX_VALUE.toLong() + 1))) {
            assertNull(model.calibrateExportBatch(empty, longArrayOf(10, 100) + invalid, false))
        }
        val invalidRecords = doubleArrayOf((max + 1).toDouble(), 1.0, 0.0)
        assertNull(model.calibrateExportBatch(invalidRecords, longArrayOf(max, 100), true))
        assertEquals(true, model.calibrateAt(invalidRecords, max, 100.0, true).isNaN())
        assertEquals(true, model.calibrateAt(empty, max + 1, 100.0, false).isNaN())
        val refs = doubleArrayOf(0.0, max.toDouble(), 110.0)
        assertNull(model.selectSamples(doubleArrayOf((max + 1).toDouble(), 100.0, 0.0, 1.0),
            refs, max, 40, 500))
    }

    @Test
    fun fitsWeightedSlopeAndInterceptUsingLegacyModeration() {
        val samples = doubleArrayOf(80.0, 98.0, 2.0, 120.0, 142.0, 2.0, 160.0, 186.0, 1.0)
        val decay = exp(-5.0 / 3.0)
        assertArrayEquals(doubleArrayOf(1.1 - 0.1 * decay, 10.0 * (1.0 - decay), 5.0),
            Libre2Gen1UserCalibration.coefficients(samples, 30.0, false)!!, 1e-10)
    }

    @Test
    fun preservesOffsetOnlyAndLowWeightRules() {
        val samples = doubleArrayOf(100.0, 110.0, 2.0, 120.0, 140.0, 1.0)
        val expected = doubleArrayOf(1.0, (40.0 / 3.0) * (1.0 - exp(-1.0)), 3.0)
        assertArrayEquals(expected, Libre2Gen1UserCalibration.coefficients(samples, 10.0, false)!!, 1e-10)
        assertArrayEquals(expected, Libre2Gen1UserCalibration.coefficients(samples, 10.0, true)!!, 1e-10)
    }

    @Test
    fun insufficientSpreadDoesNotFitSlope() {
        val samples = doubleArrayOf(100.0, 110.0, 2.0, 100.0, 130.0, 2.0)
        val expected = doubleArrayOf(1.0, 20.0 * (1.0 - exp(-4.0 / 3.0)), 4.0)
        assertArrayEquals(expected, Libre2Gen1UserCalibration.coefficients(samples, 50.0, false)!!, 1e-10)
    }

    @Test
    fun selectsStableSamplesAndPreservesReferenceSpacing() {
        val stream = doubleArrayOf(
            3600.0, 100.0, 0.0, 1.0,
            3660.0, 101.0, 0.0, 1.0,
            6000.0, 130.0, 0.0, 1.0,
            6060.0, 131.0, 0.0, 1.0,
            7200.0, 150.0, 1.0, 1.0,
        )
        val references = doubleArrayOf(
            0.0, 7200.0, 160.0, // slope too steep
            0.0, 6000.0, 140.0,
            0.0, 5700.0, 135.0, // too close to last accepted reference
            0.0, 3600.0, 110.0,
        )
        val expected = doubleArrayOf(130.0, 140.0,
            2.0 / (1.0 + exp(2.3148148148148148e-6 * 1200.0)),
            100.0, 110.0, 2.0 / (1.0 + exp(2.3148148148148148e-6 * 3600.0)))
        assertArrayEquals(expected,
            Libre2Gen1UserCalibration.selectSamples(stream, references, 7200, 40, 500)!!, 1e-10)
    }

    @Test
    fun rejectsUnstableNeighboursAndDistantReadings() {
        val stream = doubleArrayOf(
            3600.0, 100.0, 0.0, 1.0,
            3660.0, 120.0, 0.0, 1.0,
        )
        val references = doubleArrayOf(0.0, 7200.0, 130.0, 0.0, 3600.0, 110.0)
        assertArrayEquals(doubleArrayOf(),
            Libre2Gen1UserCalibration.fitReadings(stream, references, 7200, 40, 500, false)!!, 0.0)
    }

    @Test
    fun allowsLastValidSampleWithinThreeMinutes() {
        val stream = doubleArrayOf(3600.0, 100.0, 0.0, 1.0, 3660.0, 100.0, 0.0, 0.0)
        val references = doubleArrayOf(0.0, 3780.0, 110.0)
        assertArrayEquals(doubleArrayOf(100.0, 110.0, 1.0),
            Libre2Gen1UserCalibration.selectSamples(stream, references, 3780, 40, 500)!!, 1e-10)
    }

    @Test
    fun insertsReplacesAndDeletesCalibrationRecordsInOrder() {
        val capacity = 5
        val countAt = capacity * 24
        val data = java.nio.ByteBuffer.allocateDirect(countAt + 12)
            .order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val mutate = { op: Int, key: Long, a: Double ->
            Libre2Gen1UserCalibration.mutateRecords(data, capacity, 2, op, key, 1f, a, 2.0)
        }
        assertEquals(0, mutate(0, 100L, 1.0))
        assertEquals(1, mutate(0, 300L, 1.1))
        data.putInt(countAt + 4, 2)
        data.putInt(countAt + 8, 0)
        assertEquals(1, mutate(0, 200L, 1.2))
        assertEquals(3, data.getInt(countAt))
        assertEquals(listOf(100, 200, 300), (0..2).map { data.getInt(it * 24) })
        assertEquals(1, data.getInt(countAt + 4))
        assertEquals(0, data.getInt(countAt + 8))
        assertEquals(1, mutate(0, 200L, 1.3))
        assertEquals(3, data.getInt(countAt))
        assertEquals(1.3, data.getDouble(24 + 8), 0.0)
        assertEquals(1, mutate(1, 200L, 0.0))
        assertEquals(2, data.getInt(countAt))
        assertEquals(300, data.getInt(24))
        assertEquals(1, mutate(3, 1L, 1.4))
        assertEquals(1.4, data.getDouble(24 + 8), 0.0)
        assertEquals(0, mutate(2, 0L, 0.0))
        assertEquals(1, data.getInt(countAt))
        assertEquals(300, data.getInt(0))
        assertEquals(0, data.getInt(countAt + 4))
        assertEquals(-1, mutate(2, 1L, 0.0))
    }

    @Test
    fun calibrationMutationRejectsMalformedViewsBeforeWriting() {
        val data = java.nio.ByteBuffer.allocateDirect(56)
            .order(java.nio.ByteOrder.LITTLE_ENDIAN)
        data.putInt(48, 3) // count exceeds the two-record capacity
        val before = ByteArray(data.capacity()) { data.get(it) }
        assertEquals(-2, Libre2Gen1UserCalibration.mutateRecords(data, 2, 1, 0, 100L, 1f, 1.0, 0.0))
        assertEquals(-2, Libre2Gen1UserCalibration.mutateRecords(data.asReadOnlyBuffer(),
            2, 1, 0, 100L, 1f, 1.0, 0.0))
        assertArrayEquals(before, ByteArray(data.capacity()) { data.get(it) })
    }

    @Test
    fun rejectsMalformedCalibrationSnapshotBeforeNumericNarrowing() {
        val stream = doubleArrayOf(3600.0, 100.0, 0.0, 1.0)
        val references = doubleArrayOf(0.0, 3600.0, 110.0)
        for ((index, value) in listOf(0 to Double.NaN, 0 to 3600.5,
            1 to Double.POSITIVE_INFINITY, 3 to 2.0)) {
            val invalid = stream.copyOf().also { it[index] = value }
            assertNull(Libre2Gen1UserCalibration.selectSamples(invalid, references, 3600, 40, 500))
        }
        for ((index, value) in listOf(0 to Double.NaN, 0 to 0.5,
            1 to Double.NaN, 1 to 3599.5, 2 to Double.POSITIVE_INFINITY)) {
            val invalid = references.copyOf().also { it[index] = value }
            assertNull(Libre2Gen1UserCalibration.selectSamples(stream, invalid, 3600, 40, 500))
        }
    }

    @Test
    fun referenceAdmissionUsesTheSameStabilityRulesAsFitting() {
        val stable = doubleArrayOf(3600.0, 100.0, 0.0, 1.0, 3660.0, 104.0, 0.0, 1.0)
        assertEquals(1, Libre2Gen1UserCalibration.referenceEligibility(stable, 3600, 40, 500))
        assertEquals(0, Libre2Gen1UserCalibration.referenceEligibility(stable, 4000, 40, 500))
        assertEquals(0, Libre2Gen1UserCalibration.referenceEligibility(stable, 3600, 110, 500))
        val unstable = stable.copyOf().also { it[5] = 125.0 }
        assertEquals(0, Libre2Gen1UserCalibration.referenceEligibility(unstable, 3600, 40, 500))
        val malformed = stable.copyOf().also { it[3] = 3.0 }
        assertEquals(-1, Libre2Gen1UserCalibration.referenceEligibility(malformed, 3600, 40, 500))
    }

    @Test
    fun selectsHistoricalCalibrationStrictlyBeforeReadingOrLatestForPast() {
        val records = doubleArrayOf(1000.0, 1.0, 10.0, 2000.0, 1.0, 20.0)
        val model = Libre2Gen1UserCalibration
        assertEquals(true, model.calibrateAt(records, 1000, 100.0, false).isNaN())
        assertEquals(120.0, model.calibrateAt(records, 1000, 100.0, true), 1e-10)
        assertEquals(100.0 + 10.0 * 2.0 / (1.0 + exp(2.3148148148148148e-6 * 1000.0)),
            model.calibrateAt(records, 2000, 100.0, false), 1e-10)
        assertEquals(true, model.calibrateAt(records.reversedArray(), 3000, 100.0, false).isNaN())
    }

    @Test
    fun graphCalibrationKeepsResolvedRowsAndLegacyHistoricalBoundary() {
        val records = doubleArrayOf(1000.0, 1.0, 10.0, 2000.0, 1.0, 20.0)
        val rows = doubleArrayOf(
            900.0, 100.0, 1.0, 0.0,
            1000.0, 100.0, 1.0, 0.0,
            1500.0, 100.0, 0.0, 0.0,
            2000.0, 100.0, 1.0, 1.0,
            2100.0, 100.0, 1.0, 0.0,
            2200.0, 0.0, 0.0, 0.0
        )
        val model = Libre2Gen1UserCalibration
        val last = 100.0 + 20.0 * 2.0 / (1.0 + exp(2.3148148148148148e-6 * 100.0))
        val historical = model.planGraph(records, rows, false, false)!!
        assertArrayEquals(doubleArrayOf(1.0, 110.0, 3.0, Double.NaN, 4.0, last), historical, 1e-10)
        assertArrayEquals(doubleArrayOf(0.0, Double.NaN, 1.0, 110.0, 3.0, Double.NaN, 4.0, last),
            model.planGraph(records, rows, false, true)!!, 1e-10)
        assertArrayEquals(doubleArrayOf(0.0, 120.0, 1.0, 120.0, 3.0, Double.NaN, 4.0, last),
            model.planGraph(records, rows, true, true)!!, 1e-10)
    }

    @Test
    fun graphAndCloneHandleEmptyMalformedAndDeletedCalibrationRecords() {
        val model = Libre2Gen1UserCalibration
        val rows = doubleArrayOf(1000.0, 100.0, 1.0, 0.0)
        assertArrayEquals(doubleArrayOf(0.0, Double.NaN),
            model.planGraph(doubleArrayOf(), rows, false, true)!!, 0.0)
        assertEquals(0, model.planGraph(doubleArrayOf(1000.0, 1.0, 10.0), rows, false, false)!!.size)
        assertNull(model.planGraph(doubleArrayOf(1000.0, 1.0, 10.0),
            doubleArrayOf(1000.0, 100.0, 2.0, 0.0), true, false))
        val times = longArrayOf(100, 200, 200, 300)
        assertEquals(0, model.cloneCursorAt(times, 100))
        assertEquals(1, model.cloneCursorAt(times, 200))
        assertEquals(3, model.cloneCursorAt(times, 201))
        assertEquals(-1, model.cloneCursorAt(longArrayOf(200, 100), 300))
        assertEquals(2, model.cloneSendStart(4, 2))
        assertEquals(2, model.cloneSendStart(2, 4))
        assertEquals(0, model.cloneSendStart(0, 4))
        assertEquals(-1, model.cloneSendStart(51, 0))
    }

    @Test
    fun receivedCloneCalibrationRewindsOnlyAffectedPeers() {
        val capacity = 4
        val countAt = capacity * 24
        val data = java.nio.ByteBuffer.allocateDirect(countAt + 16)
            .order(java.nio.ByteOrder.LITTLE_ENDIAN)
        data.putInt(countAt, 0)
        data.putInt(countAt + 4, 4)
        data.putInt(countAt + 8, 1)
        data.putInt(countAt + 12, 0x12345678)
        assertEquals(2, Libre2Gen1UserCalibration.mutateRecords(data, capacity, 2, 4, 2L, 0f, 0.0, 0.0))
        assertEquals(0, data.getInt(countAt))
        assertEquals(2, data.getInt(countAt + 4))
        assertEquals(1, data.getInt(countAt + 8))
        assertEquals(0x12345678, data.getInt(countAt + 12))
        val before = ByteArray(data.capacity()) { data.get(it) }
        assertEquals(-1, Libre2Gen1UserCalibration.mutateRecords(data, capacity, 2, 4, 5L, 0f, 0.0, 0.0))
        assertArrayEquals(before, ByteArray(data.capacity()) { data.get(it) })
    }

    @Test
    fun replacementIsAtomicAndRewindsCloneWhenTableIsFull() {
        val model = Libre2Gen1UserCalibration
        val capacity = 2
        val countAt = capacity * 24
        val data = java.nio.ByteBuffer.allocateDirect(countAt + 8)
            .order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals(0, model.mutateRecords(data, capacity, 1, 0, 100, 1f, 1.0, 10.0))
        assertEquals(1, model.mutateRecords(data, capacity, 1, 0, 200, 1f, 1.0, 20.0))
        data.putInt(countAt + 4, 2)
        fun bytes() = ByteArray(data.capacity()) { data.get(it) }
        val before = bytes()
        assertEquals(-2, model.replaceRecords(data, capacity, 1, 100, 300, 1f, Double.NaN, 30.0))
        assertArrayEquals(before, bytes())
        assertEquals(-1, model.replaceRecords(data, capacity, 1, 400, 300, 1f, 1.0, 30.0))
        assertArrayEquals(before, bytes())
        assertEquals(0, model.replaceRecords(data, capacity, 1, 100, 300, 1f, 1.0, 30.0))
        assertEquals(200, data.getInt(0))
        assertEquals(300, data.getInt(24))
        assertEquals(30.0, data.getDouble(40), 0.0)
        assertEquals(2, data.getInt(countAt))
        assertEquals(0, data.getInt(countAt + 4))
        data.putInt(countAt + 4, 2)
        assertEquals(1, model.replaceRecords(data, capacity, 1, 300, 300, 1f, 1.0, 35.0))
        assertEquals(35.0, data.getDouble(40), 0.0)
        assertEquals(1, data.getInt(countAt + 4))
    }

    @Test
    fun exportBatchMatchesScalarSelectionAndNativeRounding() {
        val model = Libre2Gen1UserCalibration
        val records = doubleArrayOf(1000.0, 1.0, 0.5, 2000.0, 1.0, 10.5, 2000.0, 1.0, 20.5)
        val rows = longArrayOf(1000, 100, 1001, 100, 2000, 100, 2001, 100)
        for (latest in listOf(false, true)) {
            val expected = IntArray(rows.size/2) { i ->
                val v = model.calibrateAt(records, rows[2*i], rows[2*i+1].toDouble(), latest)
                if (v.isNaN()) rows[2*i+1].toInt()
                else (if (v < 0) kotlin.math.ceil(v-0.5) else kotlin.math.floor(v+0.5)).toInt()
            }
            assertArrayEquals(expected, model.calibrateExportBatch(records, rows, latest))
        }
        assertArrayEquals(intArrayOf(121,121),
            model.calibrateExportBatch(records, longArrayOf(1000,100,2000,100), true))
    }

    @Test
    fun exportBatchValidatesEmptyAndMalformedInputs() {
        val model = Libre2Gen1UserCalibration
        assertArrayEquals(intArrayOf(100), model.calibrateExportBatch(doubleArrayOf(), longArrayOf(1000,100), false))
        assertArrayEquals(intArrayOf(), model.calibrateExportBatch(doubleArrayOf(), longArrayOf(), false))
        assertNull(model.calibrateExportBatch(doubleArrayOf(), longArrayOf(1000), false))
        assertNull(model.calibrateExportBatch(doubleArrayOf(), longArrayOf(-1,100), false))
        assertNull(model.calibrateExportBatch(doubleArrayOf(1.0, Double.NaN, 0.0), longArrayOf(1000,100), false))
        assertNull(model.calibrateExportBatch(doubleArrayOf(1.0, 1e100, 0.0), longArrayOf(1000,100), true))
        assertArrayEquals(intArrayOf(-1), model.calibrateExportBatch(doubleArrayOf(1000.0, 0.0, -0.5), longArrayOf(1000,100), true))
    }

    @Test
    fun replacementCanInsertWhenPreviousTimestampWasNeverStored() {
        val model = Libre2Gen1UserCalibration
        val capacity = 3
        val countAt = capacity * 24
        val data = java.nio.ByteBuffer.allocateDirect(countAt + 8)
            .order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals(0, model.mutateRecords(data, capacity, 1, 0, 100, 1f, 1.0, 10.0))
        data.putInt(countAt + 4, 1)
        assertEquals(0, model.replaceRecords(data, capacity, 1, 50, 200, 1f, 1.0, 20.0))
        assertEquals(2, data.getInt(countAt))
        assertEquals(100, data.getInt(0))
        assertEquals(200, data.getInt(24))
        assertEquals(0, data.getInt(countAt + 4))
    }

    @Test
    fun fullCalibrationTableAllowsReplacementButRejectsAdditionalRecord() {
        val model = Libre2Gen1UserCalibration
        val buffer = java.nio.ByteBuffer.allocateDirect(56).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals(0, model.mutateRecords(buffer,2,1,0,100,1f,1.0,10.0))
        assertEquals(1, model.mutateRecords(buffer,2,1,0,200,1f,1.0,20.0))
        buffer.putInt(52,2)
        assertEquals(1, model.mutateRecords(buffer,2,1,0,200,1f,1.0,25.0))
        assertEquals(2, buffer.getInt(48))
        assertEquals(1, buffer.getInt(52))
        assertEquals(25.0, buffer.getDouble(40),0.0)
        val before = ByteArray(56) { buffer.get(it) }
        assertEquals(-1, model.mutateRecords(buffer,2,1,0,300,1f,1.0,30.0))
        assertArrayEquals(before,ByteArray(56) { buffer.get(it) })
    }

    @Test
    fun rejectsMalformedOrNonFiniteInputs() {
        for (samples in listOf(doubleArrayOf(), doubleArrayOf(1.0),
            doubleArrayOf(100.0, Double.NaN, 1.0), doubleArrayOf(100.0, 110.0, 0.0))) {
            assertNull(Libre2Gen1UserCalibration.coefficients(samples, 20.0, false))
        }
    }
}
