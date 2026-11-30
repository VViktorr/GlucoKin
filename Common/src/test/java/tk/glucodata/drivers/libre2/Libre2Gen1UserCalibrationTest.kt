package tk.glucodata.drivers.libre2

import kotlin.math.exp
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Libre2Gen1UserCalibrationTest {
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
    fun rejectsMalformedOrNonFiniteInputs() {
        for (samples in listOf(doubleArrayOf(), doubleArrayOf(1.0),
            doubleArrayOf(100.0, Double.NaN, 1.0), doubleArrayOf(100.0, 110.0, 0.0))) {
            assertNull(Libre2Gen1UserCalibration.coefficients(samples, 20.0, false))
        }
    }
}
