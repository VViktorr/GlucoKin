package tk.glucodata.drivers.libre2

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Libre2Gen1LibreViewHistoryTest {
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
    fun rejectsMalformedSnapshots() {
        assertNull(Libre2Gen1HistoryExport.planLibreViewHistory(longArrayOf(100), 0, 0, 500))
        assertNull(Libre2Gen1HistoryExport.planLibreViewHistory(longArrayOf(100, 2), 0, 0, 500))
        assertNull(Libre2Gen1HistoryExport.planLibreViewHistory(longArrayOf(-1, 1), 0, 0, 500))
        assertNull(Libre2Gen1HistoryExport.planLibreViewHistory(longArrayOf(100, 1), -1, 0, 500))
    }
}
