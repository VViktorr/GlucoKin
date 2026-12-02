package tk.glucodata.drivers.libre2

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Libre2Gen1LibreViewHistoryTest {
    @Test
    fun realHistoryRangeRespectsPhysicalAndPersistedLimits() {
        val model = Libre2Gen1HistoryExport
        val read = 1L shl 32
        assertEquals(read or 120L, model.planRealHistoryRange(20,120,200,1920))
        assertEquals(120L, model.planRealHistoryRange(120,120,200,1920))
        assertEquals(120L, model.planRealHistoryRange(130,120,200,1920))
        assertEquals(read or 1920L, model.planRealHistoryRange(1919,2000,2100,1920))
        assertEquals(-1L, model.planRealHistoryRange(1920,2000,2100,1920))
        assertEquals(-1L, model.planRealHistoryRange(1921,2000,2100,1920))
        assertEquals(-1L, model.planRealHistoryRange(0,201,200,1920))
        assertEquals(-1L, model.planRealHistoryRange(0,0,-1,1920))
        assertEquals(-1L, model.planRealHistoryRange(0,0,200,0))
        assertEquals(-1L, model.planRealHistoryRange(-1,0,200,1920))
        assertEquals(0L, model.planRealHistoryRange(0,0,200,1920))
    }

    @Test
    fun fullReplayAndDatedReplayPublishConsistentMetadata() {
        val model = Libre2Gen1HistoryExport
        val empty = longArrayOf()
        assertArrayEquals(longArrayOf(0,0,0,0,0,0,0,0),
            model.planLibreViewResetState(empty,empty,empty,0,1920,0,true)!!)
        assertArrayEquals(longArrayOf(0,0,0,0,0,500,0,0),
            model.planLibreViewResetState(empty,empty,empty,500,1920,0,true)!!)
        assertArrayEquals(longArrayOf(2,1,0,1002,0,20,0,1),
            model.planLibreViewResetState(longArrayOf(10,-1,30),longArrayOf(10,30),
                longArrayOf(30),20,1920,1000,false)!!)
        assertNull(model.planLibreViewResetState(empty,empty,empty,-1,1920,0,true))
        assertNull(model.planLibreViewResetState(empty,empty,empty,0,1920,1,true))
        assertNull(model.planLibreViewResetState(longArrayOf(1),empty,empty,0,1920,0,true))
        assertNull(model.planLibreViewResetState(empty,empty,empty,0,0,0,true))
    }

    @Test
    fun historyLaneSelectionMatchesPersistedStreamMarkers() {
        val model=Libre2Gen1HistoryExport
        assertEquals(1,model.selectLibreViewHistoryMode(0,0,0))
        assertEquals(0,model.selectLibreViewHistoryMode(0,100,10))
        assertEquals(1,model.selectLibreViewHistoryMode(1,0,10))
        assertEquals(0,model.selectLibreViewHistoryMode(12,11,100))
        assertEquals(1,model.selectLibreViewHistoryMode(12,12,100))
        assertEquals(-1,model.selectLibreViewHistoryMode(65536,0,1))
        assertEquals(-1,model.selectLibreViewHistoryMode(0,0,-1))
    }

    @Test
    fun viewedPublicationKeepsLaterRowsInOrderWithoutTruncation() {
        val model=Libre2Gen1HistoryExport
        assertArrayEquals(intArrayOf(105,-1,110,105),
            model.retainViewedAfterPublication(intArrayOf(99,105,104,-1,110,105),100,105)!!)
        assertArrayEquals(intArrayOf(-1),model.retainViewedAfterPublication(intArrayOf(-1,Int.MAX_VALUE),
            Int.MAX_VALUE.toLong(),0xffffffffL)!!)
        assertArrayEquals(intArrayOf(),model.retainViewedAfterPublication(intArrayOf(),100,101)!!)
        assertNull(model.retainViewedAfterPublication(intArrayOf(100),100,100))
        assertNull(model.retainViewedAfterPublication(intArrayOf(100),100,0x100000000L))
    }

    @Test
    fun resetPublicationKeepsAbsoluteCurrentAndRelativeHistoryDistinct() {
        val model = Libre2Gen1HistoryExport
        assertArrayEquals(longArrayOf(2, 1, 0, 1002),
            model.planLibreViewResetPublication(longArrayOf(10, -1, 30),
                longArrayOf(10, 30), longArrayOf(30), 20, 1920, 1000)!!)
        assertArrayEquals(longArrayOf(0, 0, 0, 16400),
            model.planLibreViewResetPublication(LongArray(16400) { it.toLong()+1 },
                longArrayOf(), longArrayOf(), 20000, 1920, 0)!!)
        assertNull(model.planLibreViewResetPublication(longArrayOf(1, 2), longArrayOf(),
            longArrayOf(), 2, 1920, 0xffffffffL))
        assertNull(model.planLibreViewResetPublication(longArrayOf(), longArrayOf(),
            longArrayOf(), 2, 1920, -1))
    }

    @Test
    fun storedModePlanRejectsUnrepresentableCursors() {
        val model = Libre2Gen1HistoryExport
        assertEquals(3, model.planStoredLibreViewMode(intArrayOf(15, 30, -1),
            intArrayOf(), 3, 0, true, 1920))
        assertEquals(-1, model.planStoredLibreViewMode(intArrayOf(15, 30, -1),
            intArrayOf(), 3, 0, true, 2))
        assertEquals(-1, model.planStoredLibreViewMode(intArrayOf(), intArrayOf(),
            0x4000, 0, true, 1920))
        assertEquals(12, model.planStoredLibreViewMode(IntArray(0x3fff),
            intArrayOf(), 0x3fff, 12, true, 1920))
    }

    @Test
    fun saturatedPollModeKeepsDistinctHistoryAndPollCursorUnits() {
        val model = Libre2Gen1HistoryExport
        assertEquals(1920, model.planStoredLibreViewMode(IntArray(0x3fff) { -1 },
            intArrayOf(), 0x3fff, 1920, true, 1920))
        assertEquals(-1, model.planStoredLibreViewMode(IntArray(0x3fff) { -1 },
            intArrayOf(), 0x3fff, 1921, true, 1920))
        // Leaving real history returns a poll index, NOT a history bitmap index.
        assertEquals(2, model.planStoredLibreViewMode(intArrayOf(-1, 15, 30, 45),
            intArrayOf(20, -1), 0x3fff, 2, false, 1920))
        val polls = IntArray(1922) { -1 }.also { it[1921] = 15 }
        assertEquals(1922, model.planStoredLibreViewMode(polls,
            intArrayOf(20), 0x3fff, 1, false, 1920))
        assertEquals(-1, model.planStoredLibreViewMode(intArrayOf(-1, 15),
            intArrayOf(), 0x3fff, 1, false, 1920))
    }

    @Test
    fun scanPublicationAcceptsExactUnsignedIdAndSignedOffsetBoundaries() {
        val expected = longArrayOf(65534, 0, 1, 8000, 0)
        val model = Libre2Gen1HistoryExport
        assertEquals(0x8000ffffL, model.planLibreViewPublication(1, expected, expected,
            longArrayOf(65535, -32768), intArrayOf(65535)))
        assertEquals(0x7fffffffL, model.planLibreViewPublication(1, expected, expected,
            longArrayOf(65535, 32767), intArrayOf(65535)))
        assertEquals(-1L, model.planLibreViewPublication(1, expected, expected,
            longArrayOf(65535, 32768), intArrayOf(65535)))
        assertEquals(-1L, model.planLibreViewPublication(1, expected, expected,
            longArrayOf(65536, -32768), intArrayOf(65536)))
    }

    @Test
    fun minimalFlagTableAndMaximumPollCursorAreIndependentlyBounded() {
        val model = Libre2Gen1HistoryExport
        val flags = java.nio.ByteBuffer.allocateDirect(1)
        assertEquals(-1L, model.planLibreViewAcknowledgement(intArrayOf(0, 15),
            flags, 17, 0, 0x3fff, 0))
        assertEquals(0.toByte(), flags.get(0))
        assertEquals(0x3fffL, model.planLibreViewAcknowledgement(intArrayOf(0),
            flags, 17, 0, 0x3fff, 0))
        assertEquals(1.toByte(), flags.get(0))
    }

    @Test
    fun absenceOfPollsSelectsRealHistoryRegardlessOfStreamMarker() {
        val model = Libre2Gen1HistoryExport
        assertEquals(1, model.selectLibreViewHistoryMode(12, 11, 0))
        assertEquals(0, model.selectLibreViewHistoryMode(12, 11, 1))
    }

    @Test
    fun publicationRejectsStaleCurrentCursorAndUnsentOrOutOfRangeSlots() {
        val expected = longArrayOf(100, 8000)
        fun plan(observed: LongArray = expected, next: Long = 105, rows: IntArray = intArrayOf(104, 100)) =
            Libre2Gen1HistoryExport.planLibreViewPublication(0, expected, observed, longArrayOf(next), rows)
        assertEquals(105L, plan())
        assertEquals(-1L, plan(observed = longArrayOf(101, 8000)))
        assertEquals(-1L, plan(observed = longArrayOf(100, 8001)))
        assertEquals(-1L, plan(next = 100))
        assertEquals(-1L, plan(rows = intArrayOf()))
        assertEquals(-1L, plan(rows = intArrayOf(99)))
        assertEquals(-1L, plan(rows = intArrayOf(105)))
        assertEquals(-1L, plan(rows = intArrayOf(104,104)))
    }

    @Test
    fun publicationPreservesSignedScanOffsetAndRejectsChangedOrUnorderedScans() {
        val expected = longArrayOf(10, -5, 1, 8000, 0)
        val proposed = longArrayOf(14, -5)
        fun plan(observed: LongArray = expected, rows: IntArray = intArrayOf(11, 14),
                 next: LongArray = proposed) =
            Libre2Gen1HistoryExport.planLibreViewPublication(1, expected, observed, next, rows)
        assertEquals((65531L shl 16) or 14L, plan())
        assertEquals((65531L shl 16) or 14L, plan(rows = intArrayOf()))
        assertEquals(-1L, plan(observed = longArrayOf(10, -5, 1, 8000, 1)))
        assertEquals(-1L, plan(observed = longArrayOf(10, -4, 1, 8000, 0)))
        assertEquals(-1L, plan(observed = longArrayOf(10, -5, 0, 8000, 0)))
        assertEquals(-1L, plan(rows = intArrayOf(14, 11)))
        assertEquals(-1L, plan(rows = intArrayOf(11, 11)))
        assertEquals(-1L, plan(rows = intArrayOf(15)))
        assertEquals(-1L, plan(next = longArrayOf(14, -32769)))
    }

    @Test
    fun selectsUnsentRowsAndStopsAtFirstEligibleRowBeyondCutoff() {
        val rows = longArrayOf(100, 1, 200, 0, 300, 1, 400, 0, 500, 1, 600, 1)
        assertArrayEquals(intArrayOf(14, 12),
            Libre2Gen1HistoryExport.planLibreViewHistory(rows, 10, 100, 450)!!)
        assertArrayEquals(intArrayOf(16, 12, 14, 15),
            Libre2Gen1HistoryExport.planLibreViewHistory(rows, 10, 100, 0xffffffffL)!!)
    }

    @Test
    fun preservesLegacyStartFilteringAndInclusiveWearCutoff() {
        val rows = longArrayOf(300, 1, 90, 1, 400, 1, 401, 1)
        assertArrayEquals(intArrayOf(3, 0, 1, 2),
            Libre2Gen1HistoryExport.planLibreViewHistory(rows, 0, 100, 400)!!)
    }

    @Test
    fun preservesFirstUnsentRowBeyondWearEvenWithNoBatch() {
        assertArrayEquals(intArrayOf(7),
            Libre2Gen1HistoryExport.planLibreViewHistory(longArrayOf(501, 1), 7, 100, 500)!!)
        assertArrayEquals(intArrayOf(9),
            Libre2Gen1HistoryExport.planLibreViewHistory(longArrayOf(100, 0, 200, 1), 7, 200, 500)!!)
        assertArrayEquals(intArrayOf(7),
            Libre2Gen1HistoryExport.planLibreViewHistory(longArrayOf(), 7, 100, 500)!!)
    }

    @Test
    fun realHistoryCursorOnlyAdvancesUnlessUnrepresentableTailRemains() {
        val model = Libre2Gen1HistoryExport
        val emptyRows = longArrayOf(100, 0, 110, 0)
        assertArrayEquals(intArrayOf(12), model.planLibreViewHistory(emptyRows, 10, 0, 1000, 12)!!)
        assertNull(model.planLibreViewHistory(emptyRows, 10, 0, 1000, 13))
        assertNull(model.planLibreViewHistory(emptyRows, 10, 0, 1000, 11))
        val rows = longArrayOf(100, 1, 200, 1)
        assertArrayEquals(intArrayOf(11), model.planLibreViewHistory(rows, 10, 150, 150, 13)!!)
        assertArrayEquals(intArrayOf(12, 11), model.planLibreViewHistory(rows, 10, 150, 1000, 13)!!)
        assertNull(model.planLibreViewHistory(emptyRows, 10, 0, 1000, 0x100000000L))
    }

    @Test
    fun officialWearCutoffIncludesFirstEligibleRowAndUnsignedMaximum() {
        val model = Libre2Gen1HistoryExport
        val last = 0xffffffffL
        assertArrayEquals(intArrayOf(1, 0), model.planLibreViewHistory(longArrayOf(400, 1), 0, 0, 400)!!)
        assertArrayEquals(intArrayOf(0), model.planLibreViewHistory(longArrayOf(401, 1), 0, 0, 400)!!)
        assertArrayEquals(intArrayOf(2, 0, 1),
            model.planLibreViewHistory(longArrayOf(last - 1, 1, last, 1), 0, 0, last)!!)
        assertNull(model.planLibreViewHistory(longArrayOf(last + 1, 1), 0, 0, last))
        assertNull(model.planLibreViewHistory(longArrayOf(100, 1), 0, 0, last + 1))
        assertNull(model.planLibreViewHistory(longArrayOf(100, 1), 0, 0, -1))
    }

    @Test
    fun exactHistoryBitmapExhaustionDiffersFromHiddenTail() {
        val model = Libre2Gen1HistoryExport
        assertEquals(1920L, model.planRealHistoryRange(1920, 1920, 20160, 1920))
        assertEquals(-1L, model.planRealHistoryRange(1920, 1921, 20160, 1920))
        assertEquals(-1L, model.planRealHistoryRange(0x100000000L, 0, 20160, 1920))
    }

    @Test
    fun currentAndScanCutoffAcceptUnsignedMaximumAndExactAgeBoundary() {
        val model = Libre2Gen1HistoryExport
        val last = 0xffffffffL
        assertArrayEquals(intArrayOf(11, 10),
            model.planLibreViewCurrents(longArrayOf(700, 1, 1), 10, 10, intArrayOf(), 1000, last)!!)
        assertArrayEquals(intArrayOf(10, -1),
            model.planLibreViewCurrents(longArrayOf(700, 1, 1), 10, 10, intArrayOf(), 1001, last)!!)
        assertArrayEquals(intArrayOf(11, 10),
            model.planLibreViewCurrents(longArrayOf(last, 1, 1), 10, 10, intArrayOf(), last, last)!!)
        assertArrayEquals(intArrayOf(10, -1),
            model.planLibreViewCurrents(longArrayOf(last, 1, 1), 10, 10, intArrayOf(), last, last - 1)!!)
        assertNull(model.planLibreViewCurrents(longArrayOf(last + 1, 1, 1), 10, 10, intArrayOf(), 1000, 1000))
        assertArrayEquals(intArrayOf(0, 2, 0, 1),
            model.planLibreViewScans(longArrayOf(last - 1, last), 0, 0, false, 0, 0, last)!!)
        assertArrayEquals(intArrayOf(0, 0),
            model.planLibreViewScans(longArrayOf(last), 0, 0, false, 0, 0, last - 1)!!)
    }

    @Test
    fun modeSwitchUsesLastValidAcknowledgedPoll() {
        val polls = intArrayOf(15, 30, -1, 90)
        assertEquals(3, Libre2Gen1HistoryExport.planLibreViewMode(polls, intArrayOf(), 3, 0, true))
        assertEquals(7, Libre2Gen1HistoryExport.planLibreViewMode(polls, intArrayOf(), 4, 0, true))
        assertEquals(4, Libre2Gen1HistoryExport.planLibreViewMode(polls, intArrayOf(), 0, 0, true))
        assertEquals(4, Libre2Gen1HistoryExport.planLibreViewMode(intArrayOf(-1), intArrayOf(), 1, 0, true))
    }

    @Test
    fun modeSwitchBackPreservesLegacyEarliestMatchingPoll() {
        val polls = intArrayOf(-1, 15, 30, 45, 60)
        val history = intArrayOf(15, 30, -1, 60)
        assertEquals(2, Libre2Gen1HistoryExport.planLibreViewMode(polls, history, 0, 3, false))
        assertEquals(0, Libre2Gen1HistoryExport.planLibreViewMode(polls, history, 0, 0, false))
        assertEquals(-1, Libre2Gen1HistoryExport.planLibreViewMode(polls, history, 0, 5, false))
        assertEquals(-1, Libre2Gen1HistoryExport.planLibreViewMode(polls, history, 6, 0, true))
        assertEquals(-1, Libre2Gen1HistoryExport.planLibreViewMode(intArrayOf(-2), history, 1, 0, true))
    }

    private fun polls(minutes: IntRange): LongArray =
        minutes.flatMap { listOf(it * 60L, it.toLong(), 1L) }.toLongArray()

    @Test
    fun plansOnlyCompletedPollBuckets() {
        val rows = polls(1..37)
        assertArrayEquals(intArrayOf(37, 3, 15, 7, 22, 30, 22, 37),
            Libre2Gen1HistoryExport.planLibreViewPollBuckets(rows, 0, 0, 0xffffffffL)!!)
        assertArrayEquals(intArrayOf(22, 2, 15, 7, 22),
            Libre2Gen1HistoryExport.planLibreViewPollBuckets(rows, 0, 0, 36 * 60L)!!)
        assertArrayEquals(intArrayOf(37, 3, 30, 22, 37),
            Libre2Gen1HistoryExport.planLibreViewPollBuckets(rows, 22, 0, 0xffffffffL)!!)
        assertArrayEquals(intArrayOf(0, 0),
            Libre2Gen1HistoryExport.planLibreViewPollBuckets(polls(1..6), 0, 0, 0xffffffffL)!!)
    }

    @Test
    fun pollBucketsPreserveInvalidSlotsAndRejectMalformedRows() {
        val rows = polls(1..37)
        rows[3 * 9 + 2] = 0
        assertArrayEquals(intArrayOf(37, 3, 15, 7, 22, 30, 22, 37),
            Libre2Gen1HistoryExport.planLibreViewPollBuckets(rows, 0, 0, 0xffffffffL)!!)
        assertArrayEquals(intArrayOf(0, 0),
            Libre2Gen1HistoryExport.planLibreViewPollBuckets(rows, 0, 0, 0)!!)
        assertNull(Libre2Gen1HistoryExport.planLibreViewPollBuckets(rows, 38, 0, 0xffffffffL))
        rows[2] = 2
        assertNull(Libre2Gen1HistoryExport.planLibreViewPollBuckets(rows, 0, 0, 0xffffffffL))
    }

    @Test
    fun acknowledgedFlagsAreValidatedBeforeWriting() {
        val flags = java.nio.ByteBuffer.allocateDirect(8)
        flags.put(1, 1)
        assertEquals(false, Libre2Gen1HistoryExport.markLibreViewSent(intArrayOf(30, 120), flags))
        assertEquals(0, flags.get(2).toInt())
        assertEquals(false, Libre2Gen1HistoryExport.markLibreViewSent(intArrayOf(30), flags.asReadOnlyBuffer()))
        assertEquals(true, Libre2Gen1HistoryExport.markLibreViewSent(intArrayOf(30, 45, 30), flags))
        assertArrayEquals(byteArrayOf(0, 1, 1, 1, 0, 0, 0, 0),
            ByteArray(flags.capacity()) { flags.get(it) })
    }

    @Test
    fun aggregatesStockAndMixedBucketsWithLegacyRounding() {
        val rows = longArrayOf(
            480, 8, 1, 100, 1001, -1,
            540, 9, 1, 101, 1002, -1,
            600, 10, 0, 0, 0, 0,
            1380, 23, 1, 120, 0, 125,
            1440, 24, 1, 130, 800, 132
        )
        val plan = intArrayOf(5, 3, 15, 0, 3, 30, 3, 5)
        assertArrayEquals(longArrayOf(510, 101, 1002, 0, 1410, 129, 800, 1),
            Libre2Gen1HistoryExport.aggregateLibreViewPollBuckets(rows, plan)!!)
        val partial = rows.copyOf().also { it[4*6+5] = -1 }
        assertNull(Libre2Gen1HistoryExport.aggregateLibreViewPollBuckets(partial, plan))
        assertNull(Libre2Gen1HistoryExport.aggregateLibreViewPollBuckets(rows,
            intArrayOf(5, 3, 15, 0, 4, 30, 3, 5)))
    }

    @Test
    fun acknowledgesOnlyValidCursorAndFlagBatches() {
        val flags = java.nio.ByteBuffer.allocateDirect(8)
        val ids = intArrayOf(30, 45)
        val model = Libre2Gen1HistoryExport
        assertEquals(-1L, model.planLibreViewAcknowledgement(ids, flags, 17, 2, 0x4000, 4))
        assertEquals(0, flags.get(2).toInt())
        assertEquals(-1L, model.planLibreViewAcknowledgement(intArrayOf(30, 120), flags, 17, 2, 20, 4))
        assertEquals(0, flags.get(2).toInt())
        assertEquals((4L shl 16) or 17L,
            model.planLibreViewAcknowledgement(ids, flags, 17, 2, 0, 4))
        assertEquals(1, flags.get(2).toInt())
        assertEquals(1, flags.get(3).toInt())
        assertEquals((4L shl 16) or 20L,
            model.planLibreViewAcknowledgement(ids, flags, 17, 4, 20, 0))
    }

    @Test
    fun rejectsUnrepresentablePersistentPollAndFlagCursors() {
        val model = Libre2Gen1HistoryExport
        assertEquals(true, model.fitsLibreViewStorage(intArrayOf(16383, 1093, 16380, 16368, 16383), 16368, 1920))
        assertEquals(false, model.fitsLibreViewStorage(intArrayOf(16384, 1093, 16380, 16368, 16384), 16368, 1920))
        assertEquals(false, model.fitsLibreViewStorage(intArrayOf(16384, 0), 16383, 1920))
        assertEquals(true, model.fitsLibreViewStorage(intArrayOf(16383, 0), 16383, 1920))
        assertEquals(true, model.fitsLibreViewStorage(intArrayOf(15, 1920, 28785, 0, 15), 0, 1920))
        assertEquals(false, model.fitsLibreViewStorage(intArrayOf(15, 1921, 28800, 0, 15), 0, 1920))
        assertEquals(false, model.fitsLibreViewStorage(intArrayOf(15, 1, 15, 0, 15), 0, 1920))
        assertEquals(false, model.fitsLibreViewStorage(intArrayOf(15, 2, 15, 0, 15), 1, 1920))
    }

    @Test
    fun longWearPlanIsNotSilentlyTruncatedToFourteenBitCursor() {
        val model = Libre2Gen1HistoryExport
        val rows = polls(1..16402)
        val plan = model.planLibreViewPollBuckets(rows, 0, 0, 0xffffffffL)!!
        assertEquals(true, plan[0] > 0x3fff)
        assertEquals(false, model.fitsLibreViewStorage(plan, 0, 1920))
    }

    @Test
    fun continuesAfterLegacyPollCursorSaturatesUsingAcknowledgedBuckets() {
        val model = Libre2Gen1HistoryExport
        val flags = ByteArray(1920)
        val firstPlan = model.planStoredLibreViewBuckets(polls(1..16402), 0, 0, 0xffffffffL, flags)!!
        assertEquals(16402, firstPlan[0])
        assertEquals(1094, firstPlan[1])
        for (i in 2 until firstPlan.size step 3) flags[firstPlan[i] / 15] = 1
        assertArrayEquals(intArrayOf(16383, 0),
            model.planStoredLibreViewBuckets(polls(1..16402), 16383, 0, 0xffffffffL, flags)!!)
        assertArrayEquals(intArrayOf(16417, 1095, 16410, 16402, 16417),
            model.planStoredLibreViewBuckets(polls(1..16417), 16383, 0, 0xffffffffL, flags)!!)
        assertEquals(1094, model.planLibreViewMode(IntArray(16383) { it }, intArrayOf(), 16383, 1094, true))
    }

    @Test
    fun sendsRepresentablePrefixBeforeDeferringUnrepresentableHistory() {
        val model = Libre2Gen1HistoryExport
        val flags = ByteArray(2)
        assertArrayEquals(intArrayOf(22, 2, 15, 7, 22),
            model.planStoredLibreViewBuckets(polls(1..37), 0, 0, 0xffffffffL, flags)!!)
        assertNull(model.planStoredLibreViewBuckets(polls(1..37), 22, 0, 0xffffffffL, flags))
        flags[0] = 2
        assertNull(model.planStoredLibreViewBuckets(polls(1..37), 0, 0, 0xffffffffL, flags))
    }

    @Test
    fun dateResetUsesSparseSnapshotsAndAvoidsWrappingPollPosition() {
        val model = Libre2Gen1HistoryExport
        assertArrayEquals(intArrayOf(2, 2, 1, 2),
            model.planLibreViewResetRows(longArrayOf(10, -1, 30, 25), longArrayOf(-1, 10, 30),
                longArrayOf(10, 30), 20, 1920)!!)
        assertArrayEquals(intArrayOf(0, 0, 0, 16389),
            model.planLibreViewResetRows(LongArray(16400) { it.toLong()+1 }, longArrayOf(),
                longArrayOf(), 16390, 1920)!!)
        assertNull(model.planLibreViewResetRows(longArrayOf(-2), longArrayOf(), longArrayOf(), 20, 1920))
        assertNull(model.planLibreViewReset(10, 1921, 0, 1920))
        assertNull(model.planLibreViewReset(10, 0, 65536, 1920))
    }

    @Test
    fun scanExportKeepsRecordNumbersAcrossHolesAndOfficialCutoff() {
        val model = Libre2Gen1HistoryExport
        val rows = longArrayOf(100, 200, -1, 300, 400, 500)
        assertArrayEquals(intArrayOf(1, 4, 1, 3, 4),
            model.planLibreViewScans(rows, 0, 0, false, 150, 100, 400)!!)
        assertArrayEquals(intArrayOf(1, 5, 5),
            model.planLibreViewScans(rows, 4, 1, true, 0, 0, 500)!!)
        assertArrayEquals(intArrayOf(0, 4, 1, 3),
            model.planLibreViewScans(rows, 0, 0, true, 0, 150, 300)!!)
    }

    @Test
    fun scanExportRejectsOverflowAndReplansInvalidOffsets() {
        val model = Libre2Gen1HistoryExport
        assertArrayEquals(intArrayOf(-1, 4, 2),
            model.planLibreViewScans(longArrayOf(100, -1, 300), 3, 32767, true, 200, 0, 300)!!)
        assertArrayEquals(intArrayOf(0, 0),
            model.planLibreViewScans(longArrayOf(), 0, 0, false, 0, 0, 0)!!)
        assertNull(model.planLibreViewScans(longArrayOf(-2), 0, 0, true, 0, 0, 100))
        assertNull(model.planLibreViewScans(LongArray(65536) { 100L }, 65535, 0, true, 0, 0, 100))
        assertNull(model.planLibreViewScans(longArrayOf(100), 0, 32768, true, 0, 0, 100))
    }

    @Test
    fun currentExportPreservesAbsoluteIndicesAndViewedOrder() {
        val model = Libre2Gen1HistoryExport
        val rows = longArrayOf(800,1,1, 850,1,1, 900,0,0, 950,1,1, 1000,1,1)
        assertArrayEquals(intArrayOf(15,14,11,10),
            model.planLibreViewCurrents(rows,10,9,intArrayOf(11,12,10,11,14,99,10),1000,1000)!!)
        assertArrayEquals(intArrayOf(14,13,11),
            model.planLibreViewCurrents(rows,10,11,intArrayOf(11,12,14),1000,950)!!)
        assertArrayEquals(intArrayOf(15,-1),
            model.planLibreViewCurrents(rows,10,15,intArrayOf(11),1000,1000)!!)
    }

    @Test
    fun currentExportDefersOldReadingsAndRejectsMalformedRows() {
        val model = Libre2Gen1HistoryExport
        assertArrayEquals(intArrayOf(10,-1),
            model.planLibreViewCurrents(longArrayOf(600,1,1),10,10,intArrayOf(10),1000,1000)!!)
        assertArrayEquals(intArrayOf(11,10),
            model.planLibreViewCurrents(longArrayOf(700,1,1),10,10,intArrayOf(),1000,1000)!!)
        assertArrayEquals(intArrayOf(11,-1,10),
            model.planLibreViewCurrents(longArrayOf(700,1,0),10,10,intArrayOf(10),1000,1000)!!)
        assertNull(model.planLibreViewCurrents(longArrayOf(700,0,1),10,10,intArrayOf(),1000,1000))
        assertNull(model.planLibreViewCurrents(longArrayOf(700,1,1),Int.MAX_VALUE,0,intArrayOf(),1000,1000))
    }

    @Test
    fun currentCursorKeepsWearDeferredRowsForLaterExport() {
        val model = Libre2Gen1HistoryExport
        val rows = longArrayOf(800,1,1, 900,1,1, 1000,1,1)
        val beforeEnd = model.planLibreViewCurrents(rows,10,10,intArrayOf(10,12),1000,900)!!
        assertArrayEquals(intArrayOf(12,11,10), beforeEnd)
        assertArrayEquals(intArrayOf(13,12),
            model.planLibreViewCurrents(rows,10,beforeEnd[0].toLong(),intArrayOf(12),1000,1000)!!)
        assertArrayEquals(intArrayOf(10,-1),
            model.planLibreViewCurrents(rows,10,10,intArrayOf(),1000,799)!!)
    }

    @Test
    fun acknowledgementRejectsCorruptFlagsAndUnrepresentableHistoryWithoutMutation() {
        val model = Libre2Gen1HistoryExport
        val flags = java.nio.ByteBuffer.allocateDirect(8)
        flags.put(1,1)
        fun bytes() = ByteArray(flags.capacity()) { flags.get(it) }
        val before = bytes()
        assertEquals(-1L,model.planLibreViewAcknowledgement(intArrayOf(30),flags,17,9,20,4))
        assertArrayEquals(before,bytes())
        assertEquals(-1L,model.planLibreViewAcknowledgement(intArrayOf(30),flags,17,2,20,9))
        assertArrayEquals(before,bytes())
        assertEquals(-1L,model.planLibreViewAcknowledgement(intArrayOf(30,120),flags,17,2,20,8))
        assertArrayEquals(before,bytes())
        flags.put(7,2)
        val corrupt = bytes()
        assertEquals(-1L,model.planLibreViewAcknowledgement(intArrayOf(30),flags,17,2,20,8))
        assertArrayEquals(corrupt,bytes())
        flags.put(7,0)
        assertEquals((8L shl 16) or 20L,
            model.planLibreViewAcknowledgement(intArrayOf(30,45),flags,17,2,20,8))
        assertArrayEquals(byteArrayOf(0,1,1,1,0,0,0,0),bytes())
    }

    @Test
    fun rejectsMalformedSnapshots() {
        assertNull(Libre2Gen1HistoryExport.planLibreViewHistory(longArrayOf(100), 0, 0, 500))
        assertNull(Libre2Gen1HistoryExport.planLibreViewHistory(longArrayOf(100, 2), 0, 0, 500))
        assertNull(Libre2Gen1HistoryExport.planLibreViewHistory(longArrayOf(-1, 1), 0, 0, 500))
        assertNull(Libre2Gen1HistoryExport.planLibreViewHistory(longArrayOf(100, 1), -1, 0, 500))
    }
}
