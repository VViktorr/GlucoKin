package tk.glucodata.drivers.libre2

/** Builds a BLE login and releases it only after reserving its counter in the shared record. */
internal object Libre2Gen1Login {
    @JvmStatic
    fun canCommitCounter(
        expectedStart: Long,
        currentStart: Long,
        expectedPatch: ByteArray,
        currentPatch: ByteArray,
        counter: Int,
        nextCounter: Int,
        currentCounter: Int,
    ): Boolean = expectedStart == currentStart && expectedPatch.contentEquals(currentPatch) &&
        counter == currentCounter && nextCounter == counter + 1

    fun create(
        uid: ByteArray,
        patch: ByteArray,
        read: (ByteArray, ByteArray, LongArray) -> Boolean,
        commit: (Long, Int, Int) -> Boolean,
    ): ByteArray? {
        val parameters = LongArray(2)
        repeat(8) {
            if (!read(uid, patch, parameters)) return null
            val enabledAt = parameters[0]
            val counter = parameters[1].toInt()
            val protocolTime = Libre2Gen1Crypto.protocolSeconds(enabledAt)
            val payload = Libre2Gen1Crypto.streamingUnlockPayload(uid, patch, protocolTime, counter)
                ?: return null
            // Preserve the existing unsigned 32-bit counter when crossing the JNI boundary.
            if (commit(enabledAt, counter, counter + 1)) return payload
        }
        return null
    }
}
