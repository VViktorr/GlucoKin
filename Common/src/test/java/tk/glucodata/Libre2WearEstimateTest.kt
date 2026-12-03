package tk.glucodata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tk.glucodata.drivers.libre2.Libre2Gen2Crypto
import tk.glucodata.drivers.libre2.Libre2WearDates
import tk.glucodata.drivers.libre2.Libre2WearSample

class Libre2WearEstimateTest {
    private val start = 1_795_019_820_000L

    @Test
    fun countdownDatesUseLatestValidScanAndRetainNativeDurationAsFallback() {
        val dates = Libre2WearDates(start - 120_000L, start + 1_000L, start + 2_000L)
        val valid = Libre2WearSample(start + 20_000L * 60_300L, 20_000, 20_880)
        val later = Libre2WearSample(start + 20_001L * 60_310L, 20_001, 20_880)
        assertEquals(start + 20_880L * 60_300L, dates.withConfirmedStart(start, valid)?.expectedEndMs)
        assertEquals(start + 20_880L * 60_310L, dates.withConfirmedStart(start, later)?.expectedEndMs)
        val invalid = Libre2WearSample(start + 60_000L, 1, 20_880)
        assertEquals(Libre2WearDates(start, start + 121_000L, start + 122_000L), dates.withConfirmedStart(start, invalid))
        assertNull(dates.withConfirmedStart(0L, valid))
    }

    @Test
    fun projectsEndFromMeasuredClockRate() {
        val sample = Libre2WearSample(start + 20_000L * 60_300L, 20_000, 20_880)
        assertEquals(start + 20_880L * 60_300L, sample.predictEnd(start))
    }

    @Test
    fun ignoresShortAndInconsistentSamples() {
        assertNull(Libre2WearSample(start + 300L * 60_000L, 300, 20_880).predictEnd(start))
        assertNull(Libre2WearSample(start + 20_000L * 50_000L, 20_000, 20_880).predictEnd(start))
        assertNull(Libre2WearSample(start + 20_000L * 60_000L, 20_000, 20_880).predictEnd(0L))
    }

    @Test
    fun readsClockAndFooterFromValidatedFram() {
        val fram = ByteArray(344)
        fram[4] = 3
        writeWord(fram, 0x13c, 20_000)
        writeWord(fram, 0x146, 20_880)
        for ((from, to) in listOf(0 to 24, 24 to 320, 320 to 344)) {
            writeWord(fram, from, Libre2Gen2Crypto.crc16(fram, from + 2, to - from - 2))
        }
        assertEquals(Libre2WearSample(start, 20_000, 20_880), Libre2WearSample.fromFram(fram, start))
        fram[30] = 1
        assertNull(Libre2WearSample.fromFram(fram, start))
    }

    private fun writeWord(bytes: ByteArray, offset: Int, word: Int) {
        bytes[offset] = word.toByte()
        bytes[offset + 1] = (word ushr 8).toByte()
    }
}
