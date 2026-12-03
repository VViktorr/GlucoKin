package tk.glucodata.drivers.libre2

import kotlin.math.floor

/** Builds or completes the configuration used for a new or recovered Gen1 sensor. */
internal object Libre2Gen1ActivationState {
    fun initialize(words: ShortArray) {
        val factoryDay = words[0].toInt()
        val warmup = words[1].toInt()
        val wear = words[2].toInt()
        val low = words[3].toInt()
        val high = words[4].toInt()
        val features = words[5].toInt()
        val upper = words[6].toInt()
        val lower = words[7].toInt()
        val footerAge = words[8].toInt()
        val thermistor = words[9].toInt()
        val index = words[10].toInt()
        val correction = words[11].toInt()
        val average = words[12].toInt()
        val peak = words[13].toInt()

        val bytes = ByteArray(0x4e0)
        putWord(bytes, 8, 10368)
        putWord(bytes, 12, factoryDay)
        putWord(bytes, 0x12, warmup)
        putWord(bytes, 0x14, wear)
        putWord(bytes, 0x16, low)
        putWord(bytes, 0x18, high)
        putWord(bytes, 0x1a, 1045)
        putWord(bytes, 0x1c, 500)
        putWord(bytes, 0x1e, 40)
        putWord(bytes, 0x26, 500)
        putWord(bytes, 0x28, 70)
        putWord(bytes, 0x2a, 20)
        putWord(bytes, 0x2c, -20)
        bytes[0x30] = features.toByte()
        for (i in 0 until 3) putDword(bytes, 0x34 + 4 * i, 4294967296f.toRawBits())
        bytes.fill((-1).toByte(), 0x40, 0x40 + 320)
        putWord(bytes, 0x180, upper)
        putWord(bytes, 0x182, lower)
        putWord(bytes, 0x184, footerAge)
        putWord(bytes, 0x186, thermistor)
        putWord(bytes, 0x188, index)
        bytes[0x190] = correction.toByte()
        bytes[0x191] = average.toByte()
        bytes[0x192] = peak.toByte()
        bytes[0x193] = 4
        for (i in 0 until 48) putWord(bytes, 0x194 + 10 * i + 8, 0x8000)
        for (i in 0 until 31) {
            putWord(bytes, 0x3a4 + 10 * i + 2, 0xffff)
            putWord(bytes, 0x3a4 + 10 * i + 4, 15 * (i + 1))
        }
        finish(bytes, words)
    }

    fun complete(words: ShortArray) {
        val day = readDword(words, 624)
        val start = readDword(words, 626)
        val bytes = ByteArray(0x4e0)
        for (i in 0 until 624) putWord(bytes, 2 * i, words[i].toInt())
        if (day != 0 && start != 0) {
            val index = words[0x188 / 2].toInt() and 0xffff
            val factoryDay = words[12 / 2].toInt() and 0xffff
            val correction = words[0x190 / 2].toInt() and 0xff
            val unix = (day * 86400 + 1356998400).toLong() and 0xffffffffL
            val activationDay = (unix / 86400 - 15706).toShort().toInt()
            val storageDays = maxOf(0, activationDay - factoryDay)
            putDword(bytes, 0, start)
            putWord(bytes, 12, storageDays)
            val coefficients = ShortArray(4)
            if (index in 1..1023) Libre2Gen1Factory.writeCoefficients(index, coefficients, 0)
            putDword(bytes, 0x188, readDword(coefficients, 2))
            putDword(bytes, 0x18c, Libre2Gen1Factory.adjustedDivisor(index, correction, storageDays).toRawBits())
        }
        finish(bytes, words)
    }

    const val CHECKED_COMPLETION_WORDS = 634

    /** Validate the incoming configuration and complete activation in one managed call. */
    fun completeChecked(words: ShortArray) {
        words[628] = 0
        words[629] = 1
        if (!configurationChecksumValid(words)) return
        complete(words)
        words[628] = 1
    }

    const val VALIDATE_MESSAGE_WORDS = 630

    fun validateSavedConfiguration(words: ShortArray) {
        val storedWear = words[0x14 / 2].toInt() and 0xffff
        val nominalWear = words[624].toInt() and 0xffff
        words[625] = if (savedConfigurationMatches(words, storedWear, nominalWear)) 1 else 0
        words[626] = 1
    }

    internal fun savedConfigurationMatches(words: ShortArray, storedWear: Int, nominalWear: Int): Boolean =
        readDword(words, 0) != 0 && storedWear == nominalWear && configurationChecksumValid(words)

    const val VALIDATE_PATCH_MESSAGE_WORDS = 636

    /** Validate the saved configuration and select how to use its activation start. */
    fun planBleSavedState(words: ShortArray) {
        words[625] = 0
        words[626] = 0
        val nominalWear = Libre2Gen1RecordLifecycle.nominalWearMinutes(words[624].toInt() and 0xffff)
            ?: return
        val storedWear = words[0x14 / 2].toInt() and 0xffff
        words[625] = when {
            !savedConfigurationMatches(words, storedWear, nominalWear) -> 0
            words[627].toInt() == 0 -> 1 // Reuse the saved start.
            words[628].toInt() != 0 -> 2 // Restore the database start.
            else -> 3 // The legacy start needs a database timestamp.
        }
        words[626] = 1
    }

    // Separate from the saved-sensor compatibility check: an active frame only
    // needs the configuration checksum, not a second check of the sensor profile.
    const val CHECKSUM_MESSAGE_WORDS = 632

    fun validateConfigurationChecksum(words: ShortArray) {
        words[624] = if (configurationChecksumValid(words)) 1 else 0
        words[625] = 1
    }

    internal fun configurationChecksumValid(words: ShortArray): Boolean {
        val checksumOffset = 0x4de
        val bytes = ByteArray(checksumOffset) { index ->
            (words[index / 2].toInt() ushr (8 * (index and 1))).toByte()
        }
        val checksum = words[checksumOffset / 2].toInt() and 0xffff
        return Libre2Gen2Crypto.crc16(bytes, 0, bytes.size) == checksum
    }

    const val RESTORE_MESSAGE_WORDS = 629

    fun restoreStart(words: ShortArray) {
        val bytes = ByteArray(0x4e0)
        for (i in 0 until 624) putWord(bytes, 2 * i, words[i].toInt())
        putDword(bytes, 0, readDword(words, 624))
        finish(bytes, words)
        words[628] = 1
    }

    const val ACTIVATION_START_WORDS = 36

    /** Factory footer type and clock determine the initial activation timestamp. */
    fun estimateActivationStart(words: ShortArray) {
        val type = words[2].toInt() and 0xffff
        val wear = Libre2Gen1RecordLifecycle.nominalWearMinutes(type) ?: when (type) {
            4, 0x3a, 0x7a -> 21600
            6, 0x3b, 0x7b -> 30240
            5, 0x3c, 0x74, 0x7c -> 14400
            else -> 20160
        }
        val minute = words[0].toInt() and 0xffff
        val clock = words[1].toInt() and 0xffff
        // The standard 14-day Gen1 footer with a 20880-minute factory
        // clock already has unit scale (14.5 * 24 * 60 / 20880).
        // Adding the inherited 0.75% correction biases the initial
        // wall-clock start earlier as the sensor ages. On this verified
        // profile, use the same minute-to-seconds basis as BLE.
        // Leave other footer/clock profiles and the legacy elapsed callback
        // unchanged until independently checked against sensor observations.
        val elapsed = if (type == 0x30 && clock == 20880) minute * 60
            else elapsedSecondsValue(minute, clock, wear)
        val start = readDword(words, 3) - elapsed
        words[5] = start.toShort()
        words[6] = (start ushr 16).toShort()
        words[7] = 1
    }

    fun elapsedSeconds(words: ShortArray) {
        val elapsed = elapsedSecondsValue(words[0].toInt() and 0xffff,
            words[1].toInt() and 0xffff, words[2].toInt() and 0xffff)
        words[0] = elapsed.toShort()
        words[1] = (elapsed ushr 16).toShort()
    }

    private fun elapsedSecondsValue(minute: Int, clock: Int, wear: Int): Int {
        val days = when (wear) {
            14400 -> 10.36
            21600 -> 15.54
            30240 -> 21.75
            43200 -> 31.07
            else -> 14.5
        }
        val scale = if (clock != 0) days * 24.0 * 60.0 / clock else 0.0
        return floor(minute * scale * 1.0075 * 60.0 + 0.5).toLong().toInt()
    }

    private fun finish(bytes: ByteArray, words: ShortArray) {
        val checksum = bytes.size - 2
        putWord(bytes, checksum, Libre2Gen2Crypto.crc16(bytes, 0, checksum))
        for (i in 0 until bytes.size / 2) {
            words[i] = ((bytes[2 * i].toInt() and 0xff) or (bytes[2 * i + 1].toInt() shl 8)).toShort()
        }
    }

    private fun readDword(words: ShortArray, offset: Int): Int =
        (words[offset].toInt() and 0xffff) or (words[offset + 1].toInt() shl 16)

    private fun putDword(bytes: ByteArray, offset: Int, value: Int) {
        putWord(bytes, offset, value)
        putWord(bytes, offset + 2, value ushr 16)
    }

    private fun putWord(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = value.toByte()
        bytes[offset + 1] = (value ushr 8).toByte()
    }
}
