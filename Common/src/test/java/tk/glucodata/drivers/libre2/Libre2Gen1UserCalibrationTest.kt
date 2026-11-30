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
    fun rejectsMalformedOrNonFiniteInputs() {
        for (samples in listOf(doubleArrayOf(), doubleArrayOf(1.0),
            doubleArrayOf(100.0, Double.NaN, 1.0), doubleArrayOf(100.0, 110.0, 0.0))) {
            assertNull(Libre2Gen1UserCalibration.coefficients(samples, 20.0, false))
        }
    }
}
