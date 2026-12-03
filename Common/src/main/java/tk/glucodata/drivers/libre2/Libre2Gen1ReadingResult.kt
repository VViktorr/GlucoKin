package tk.glucodata.drivers.libre2

import java.util.function.Consumer
import kotlin.math.floor
import kotlin.math.ceil

/** Converts the filtered Gen1 BLE estimate into the values and flags stored with a reading. */
internal object Libre2Gen1ReadingResult {
    const val NFC_STATUS_MESSAGE_WORDS = 30

    /** Selects the NFC result and the effects to apply to the shared sensor record. */
    fun planNfcCompletion(words: ShortArray) {
        val initialized = words[0].toInt() != 0
        val hasAlgorithm = words[1].toInt() != 0
        val hasScanRecord = words[2].toInt() != 0
        val age = word(words, 3)
        val glucose = word(words, 4)
        val enableRequested = words[5].toInt() != 0
        val streamingDisabled = words[6].toInt() != 0
        val rebuilt = words[7].toInt() != 0
        val finished = words[8].toInt() != 0
        val removed = words[9].toInt() != 0
        val terminated = words[10].toInt() != 0
        val activationRequired = words[11].toInt() != 0

        val warmup = (5 shl 16) or ((60 - age) shl 24)
        val enable = enableRequested || streamingDisabled
        var effects = 0
        val result = when {
            initialized -> {
                effects = NFC_MARK_INITIALIZED
                (if (age < 60) warmup else 7 shl 16) or (if (enable) 0x80 shl 16 else 0)
            }
            !hasAlgorithm -> (if (activationRequired) 3 else 2) shl 16
            !hasScanRecord -> 4 shl 16
            glucose != 0 -> {
                effects = NFC_PUBLISH_SCAN
                if (finished && !enable) effects = effects or NFC_REACTIVATE
                glucose or when {
                    enable || finished -> 8 shl 16
                    rebuilt -> 9 shl 16
                    else -> 0
                }
            }
            age < 60 -> {
                effects = NFC_MARK_INITIALIZED
                if (finished) effects = effects or NFC_CLEAR_FINISHED_AND_ENABLE
                warmup or when {
                    finished || enable -> 0x80 shl 16
                    rebuilt -> 0x40 shl 16
                    else -> 0
                }
            }
            removed && !terminated -> {
                effects = NFC_REMOVE_STATE
                if (!finished) effects = effects or NFC_MARK_FINISHED
                14 shl 16
            }
            else -> {
                if (finished) effects = NFC_REACTIVATE
                if (removed) 13 shl 16 else (6 shl 16) or (if (rebuilt) 0x40 shl 16 else 0)
            }
        }
        words[12] = result.toShort()
        words[13] = (result ushr 16).toShort()
        words[14] = effects.toShort()
        words[15] = 1
    }

    private const val NFC_MARK_INITIALIZED = 1
    private const val NFC_PUBLISH_SCAN = 2
    private const val NFC_REACTIVATE = 4
    private const val NFC_CLEAR_FINISHED_AND_ENABLE = 8
    private const val NFC_REMOVE_STATE = 16
    private const val NFC_MARK_FINISHED = 32

    const val PUBLICATION_LIFECYCLE_WORDS = 52

    private val publication = Consumer<ShortArray>(::packPublicationLifecycle)

    @JvmStatic
    fun publicationProcessor(): Consumer<ShortArray> = publication

    /** Packs the reading and selects the state transitions for a live stream publication. */
    fun packPublicationLifecycle(words: ShortArray) {
        words[43] = 0
        // New callers expose the bounded latest coefficient snapshot and settings.
        // Kotlin decides whether calibration and the data-available alarm apply.
        if (words[46].toInt() == 1) {
            // Already-resolved rows (including Clone) must not be calibrated twice.
            words[27] = if (words[44].toInt() in 1..50 && words[45].toInt() != 0 && words[51].toInt() == 0) 1 else 0
            if (words[47].toInt() == 0) words[4] = (word(words, 4) and (1 shl 6).inv()).toShort()
        }
        val hasGlucose = word(words, 0) != 0 || word(words, 1) != 0
        if (hasGlucose) {
            packPublication(words)
        } else {
            words.fill(0, 21, 25)
        }
        val live = words[48].toInt() != 0
        val published = live && (21..24).any { words[it].toInt() != 0 }
        val finished = words[38].toInt() != 0
        val removedByUser = words[39].toInt() != 0
        words[40] = if (published) 1 else 0
        words[41] = if (published && finished && !removedByUser) 1 else 0
        words[42] = if (published) 1 else 0
        // Match the legacy stream transition even if the packed reading is zero.
        words[49] = if (live && hasGlucose) 1 else 0
        // The shared database only applies the radio-on transition for a live value.
        words[50] = if (live && hasGlucose) 1 else 0
        words[43] = 1
    }

    const val PUBLICATION_MESSAGE_WORDS = 38

    fun packPublication(words: ShortArray) {
        fun dword(index: Int): Int = word(words, index) or (word(words, index + 1) shl 16)
        val rawGlucose = dword(0).toUInt()
        val glucose = if (words[27].toInt() != 0) {
            calibratedMgL(rawGlucose, dword(25).toUInt(), dword(28).toUInt(),
                getDouble(words, 30), getDouble(words, 34))
        } else {
            (rawGlucose * 10u).toInt()
        }
        val rate = getFloat(words, 2)
        val flags = word(words, 4)
        fun enabled(bit: Int): Boolean = (flags and (1 shl bit)) != 0
        val projected = glucose.toFloat() + rate * 0.4f * 180f
        val code = when {
            glucose.toUInt() < dword(5).toUInt() -> 5
            glucose.toUInt() > dword(7).toUInt() -> 4
            enabled(0) && glucose.toUInt() > dword(9).toUInt() -> 16
            enabled(1) && glucose.toUInt() > dword(11).toUInt() -> 6
            enabled(2) && glucose.toUInt() < dword(13).toUInt() -> 17
            enabled(3) && glucose.toUInt() < dword(15).toUInt() -> 7
            enabled(4) && projected < dword(17).toUInt().toFloat() -> 19
            enabled(5) && projected > dword(19).toUInt().toFloat() -> 18
            enabled(6) -> 3
            else -> 0
        }
        val alarm = code.toLong() shl 48
        val milligramsPerLiter = glucose.toUInt().toLong()
        val scaled = rate.toDouble() * 1000.0
        val encodedRate = when {
            rate.isNaN() -> 0x8000
            scaled < 0 -> ceil(scaled - 0.5).toInt().coerceAtLeast(-0x7fff)
            else -> floor(scaled + 0.5).toInt().coerceAtMost(0x7fff)
        }
        val result = ((encodedRate.toLong() and 0xffff) shl 32) or alarm or milligramsPerLiter
        for (i in 0 until 4) words[21 + i] = (result ushr (16 * i)).toShort()
    }

    internal fun calibrate(value: Double, now: UInt, calibratedAt: UInt, slope: Double, offset: Double): Double {
        val adjusted = value * slope + offset
        if (now <= calibratedAt) return adjusted
        val weight = 2.0 / (1.0 + kotlin.math.exp(2.3148148148148148e-6 * (now - calibratedAt).toDouble()))
        return if (weight > 0.0) weight * adjusted + (1.0 - weight) * value else Double.NaN
    }

    /** Export uses truncation, not the live publication's rounding. One JNI call per batch. */
    @JvmStatic
    fun calibrateHistoryBatch(rows: LongArray, calibratedAt: Long, slope: Double, offset: Double): LongArray {
        require(rows.size % 2 == 0)
        return LongArray(rows.size / 2) { index ->
            val raw = rows[2 * index + 1]
            val value = calibrate(raw / 10.0, rows[2 * index].toUInt(), calibratedAt.toUInt(), slope, offset)
            if (value.isNaN()) raw else (value * 10.0).toLong()
        }
    }

    @JvmStatic
    fun exportHistory(rows: LongArray, start: Long, calibratedAt: Long, slope: Double, offset: Double,
                      enabled: Boolean, laneOnly: Boolean): LongArray? =
        Libre2Gen1HistoryExport.export(rows, start, calibratedAt, slope, offset, enabled, laneOnly)

    private fun calibratedMgL(raw: UInt, now: UInt, calibratedAt: UInt, slope: Double, offset: Double): Int {
        val calibrated = calibrate(raw.toDouble(), now, calibratedAt, slope, offset)
        val scaled = calibrated * 10.0
        // The wire field is unsigned. Invalid coefficients must never wrap a
        // negative or nonfinite value into a very high glucose alarm.
        if (!scaled.isFinite() || scaled < 1.0 || scaled > UInt.MAX_VALUE.toDouble()) return (raw * 10u).toInt()
        return floor(scaled + 0.5).toLong().toInt()
    }

    private fun getDouble(words: ShortArray, index: Int): Double {
        var bits = 0L
        for (i in 0 until 4) bits = bits or (word(words, index + i).toLong() shl (16 * i))
        return Double.fromBits(bits)
    }

    const val PERSISTED_RESULT_MESSAGE_WORDS = 182

    /** Projects the persisted result into the current reading and history exposed to the app. */
    fun projectPersisted(words: ShortArray) {
        val kind = words[180].toInt()
        val initial = kind == 2
        val count = if (initial) 0 else minOf(word(words, 5), 31)
        val pending = kind == 1 && count != 0
        val rateKnown = !initial && words[7].toInt() == 0
        val output = ShortArray(138)
        output[0] = (count + if (pending) 1 else 0).toShort()
        output[1] = if (initial) 0 else words[0]
        output[2] = if (initial) 0x8000.toShort() else words[2]
        output[3] = if (initial) 0 else words[1]
        if (rateKnown) {
            output[4] = words[16]
            output[5] = words[17]
        }
        val rate = if (rateKnown) words[4].toFloat() / 100f else Float.NaN
        putFloat(output, 6, rate)
        if (!initial) {
            output[8] = words[18]
            output[9] = words[19]
        }
        for (i in 0 until count) {
            val source = 24 + 5 * i
            val row = 10 + 4 * i
            output[row] = words[source + 2]
            output[row + 2] = words[source + 1]
            output[row + 3] = words[source]
        }
        if (pending) {
            val row = 10 + 4 * count
            val minute = word(words, 24 + 5 * (count - 1) + 2) + 15
            output[row] = minute.toShort()
            output[row + 1] = (minute ushr 16).toShort()
            output[row + 2] = 0x8000.toShort()
        }
        output.copyInto(words)
        words[181] = 1
    }

    fun apply(words: ShortArray) {
        var filteredGlucose = getFloat(words, 0)
        var filteredRate = getFloat(words, 2)
        var reportedRate = getFloat(words, 4)
        val temperature = getFloat(words, 6)
        val minimum = word(words, 8)
        val maximum = word(words, 9)
        val low = word(words, 10)
        val high = word(words, 11)
        val warmup = word(words, 12)
        val elapsed = (word(words, 13).toLong() or (word(words, 14).toLong() shl 16))
        var quality = word(words, 15) or word(words, 16)
        val disagreement = word(words, 17)
        val context = word(words, 18)
        val requireHistory = word(words, 23) != 0
        if (!(filteredGlucose > 0f)) quality = quality or 0x8000
        val transformed = if (quality == 0) curve(filteredGlucose) else 0f
        if (quality == 0 && !(transformed > 0f)) quality = quality or 0x8000

        var rateQuality = disagreement
        for (i in 19..21) {
            val status = word(words, i)
            if (status != 0x8000) rateQuality = rateQuality or status
        }
        if (requireHistory) rateQuality = rateQuality or word(words, 22)
        if (quality != 0 || context != 0) rateQuality = 0x8000
        if (rateQuality != 0) {
            filteredRate = 0f
            reportedRate = 0f
        }
        if (quality != 0) filteredGlucose = 0f
        val reportedGlucose = if (quality == 0) transformed else 0f
        val rawQuality = quality
        var secondary = if (quality == 0) (roundNative(reportedGlucose).coerceAtLeast(0).toFloat().toLong().toInt() and 0xffff) else 0
        var glucose = when {
            quality != 0 -> 0
            secondary < minimum -> minimum - 1
            secondary > maximum -> maximum + 1
            else -> secondary
        }
        var inRange = glucose in minimum..maximum
        if (!inRange) {
            reportedRate = 0f
            filteredRate = 0f
            rateQuality = rateQuality or 0x8000
        }
        var arrow = if (!inRange) 0 else when {
            reportedRate < -2f -> 1
            reportedRate < -1f -> 2
            reportedRate <= 1f -> 3
            reportedRate <= 2f -> 4
            else -> 5
        }
        val future = roundNative(reportedRate * 15f + reportedGlucose).toShort().toInt()
        var category = when {
            quality != 0 -> 0
            glucose < low -> 1
            glucose > high -> 5
            disagreement != 0 -> 0
            future < low -> 2
            future > high -> 4
            else -> 3
        }
        var temperatureTenths = if (quality == 0 && temperature > 0f && temperature < 50f) {
            roundNative(temperature * 10f)
        } else {
            999
        }
        var rateHundredths = roundNative(reportedRate * 100f)
        if (elapsed < 10 || (elapsed < warmup && (reportedGlucose < minimum || reportedGlucose > maximum))) {
            quality = quality or 0x8000
            rateQuality = 0x8000
            glucose = 0
            secondary = 0
            rateHundredths = 0
            arrow = 0
            category = 0
            temperatureTenths = 999
            inRange = false
            filteredGlucose = 0f
            filteredRate = 0f
        }

        putFloat(words, 0, filteredGlucose)
        putFloat(words, 2, filteredRate)
        putFloat(words, 4, reportedRate)
        putFloat(words, 6, reportedGlucose)
        words[8] = quality.toShort()
        words[9] = rawQuality.toShort()
        words[10] = rateQuality.toShort()
        words[11] = glucose.toShort()
        words[12] = secondary.toShort()
        words[13] = rateHundredths.toShort()
        words[14] = arrow.toShort()
        words[15] = category.toShort()
        words[16] = temperatureTenths.toShort()
        words[17] = if (inRange) 1 else 0
    }

    fun curve(input: Float): Float {
        val sixth = Math.pow((input / 37.5f).toDouble(), 6.0).toFloat()
        val fraction = (1f - sixth) / (sixth + 1f)
        val slope = (fraction + 1f) * 0.49f + 1.02f
        return slope * input + -4f
    }

    private fun roundNative(value: Float): Int =
        if (value < 0f) ceil(value.toDouble() - 0.5).toInt() else floor(value.toDouble() + 0.5).toInt()

    private fun word(words: ShortArray, index: Int): Int = words[index].toInt() and 0xffff
    private fun getFloat(words: ShortArray, index: Int): Float =
        Float.fromBits(word(words, index) or (word(words, index + 1) shl 16))

    private fun putFloat(words: ShortArray, index: Int, value: Float) {
        val bits = value.toRawBits()
        words[index] = bits.toShort()
        words[index + 1] = (bits ushr 16).toShort()
    }
}
