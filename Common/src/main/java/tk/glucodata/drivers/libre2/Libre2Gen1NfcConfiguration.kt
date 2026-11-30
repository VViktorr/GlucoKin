package tk.glucodata.drivers.libre2

/** Refreshes an existing calibration configuration from the decoded NFC scan. */
internal object Libre2Gen1NfcConfiguration {
    const val MESSAGE_WORDS = 627
    const val CHECKED_MESSAGE_WORDS = 640

    fun applyChecked(configuration: ShortArray, records: ShortArray, divisors: FloatArray) {
        configuration[626] = 0
        configuration[627] = 1
        if (!Libre2Gen1ActivationState.configurationChecksumValid(configuration)) return
        apply(configuration, records, divisors)
    }

    fun apply(configuration: ShortArray, records: ShortArray, divisors: FloatArray) {
        configuration[626] = 0
        if (records.size != 258 || divisors.isEmpty()) return
        val days = configuration[0x0c / 2].toInt() and 0xffff
        val divisor = divisors[(days - 180).coerceIn(0, divisors.lastIndex)].toRawBits()

        configuration[0x04 / 2] = configuration[624]
        configuration[0x06 / 2] = configuration[625]
        configuration[0x0e / 2] = records[254]
        configuration[0x10 / 2] = records[240]
        configuration[0x180 / 2] = records[241]
        configuration[0x182 / 2] = records[242]
        configuration[0x188 / 2] = records[251]
        configuration[0x18a / 2] = records[252]
        configuration[0x18c / 2] = divisor.toShort()
        configuration[0x18e / 2] = (divisor ushr 16).toShort()
        configuration[0x190 / 2] = ((records[246].toInt() and 0xff) or (records[247].toInt() shl 8)).toShort()
        val unchangedFlags = configuration[0x192 / 2].toInt() and 0xff00
        configuration[0x192 / 2] = (unchangedFlags or (records[248].toInt() and 0xff)).toShort()
        records.copyInto(configuration, 0x194 / 2, 0, 240)
        configuration[626] = 1
    }
}
