package tk.glucodata.ui.screens

import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import tk.glucodata.GlucosePoint
import tk.glucodata.Notify

class WearHeadlineReadingTests {
    private val now = 2_000_000L

    @Test
    fun onlyFreshReadingsCanSupplyTheHeadlineValue() {
        val fresh = GlucosePoint(now - Notify.glucosetimeout + 1L, 102f)
        assertSame(fresh, currentWearHeadlineReading(fresh, 0, now))
        assertNull(currentWearHeadlineReading(GlucosePoint(now - Notify.glucosetimeout, 102f), 0, now))
        assertNull(currentWearHeadlineReading(GlucosePoint(now - 17 * 60_000L, 102f), 0, now))
        assertNull(currentWearHeadlineReading(GlucosePoint(now + 1L, 102f), 0, now))
        assertNull(currentWearHeadlineReading(null, 0, now))
    }

    @Test
    fun theHeadlineRequiresAValidValueInTheDisplayedMode() {
        val rawOnly = GlucosePoint(now, Float.NaN, 98f)
        assertNull(currentWearHeadlineReading(rawOnly, 0, now))
        assertSame(rawOnly, currentWearHeadlineReading(rawOnly, 1, now))
        assertNull(currentWearHeadlineReading(GlucosePoint(now, 0f), 0, now))
    }
}
