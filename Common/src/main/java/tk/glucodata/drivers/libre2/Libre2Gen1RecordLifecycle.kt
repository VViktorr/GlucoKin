package tk.glucodata.drivers.libre2

/** Chooses when Gen1 should use, create or rebuild its sensor record. */
internal object Libre2Gen1RecordLifecycle {
    private const val SAVED = 0
    private const val RECORD_CHANGED = 1

    fun prepareStreaming(prepare: (create: Boolean) -> Int): Boolean {
        return when (prepare(false)) {
            SAVED -> true
            RECORD_CHANGED -> when (prepare(true)) {
                SAVED -> true
                RECORD_CHANGED -> prepare(false) == SAVED
                else -> false
            }
            else -> false
        }
    }

    fun selectScanAction(words: ShortArray) {
        val hadState = words[0].toInt() != 0
        val knownStart = words[1].toInt() != 0
        words[2] = when {
            knownStart -> 1 // Use the saved record, rebuilding algorithm state if needed.
            !hadState -> 2 // Initialize the sensor from NFC.
            else -> 0 // Continue with the loaded state.
        }
    }

    fun selectFinishedScan(words: ShortArray) {
        val measuredAt = timestamp(words, 0)
        val scannedAt = timestamp(words, 2)
        words[4] = if (measuredAt < scannedAt - 180L) 1 else 0
    }

    private fun timestamp(words: ShortArray, offset: Int): Long =
        (words[offset].toLong() and 0xffff) or ((words[offset + 1].toLong() and 0xffff) shl 16)

}
