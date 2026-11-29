package tk.glucodata.drivers.libre2

/** Reserves a counter in the shared sensor record before constructing a BLE login. */
internal object Libre2Gen1Login {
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
            if (commit(enabledAt, counter, counter + 1)) {
                val protocolTime = Libre2Gen1Crypto.protocolSeconds(enabledAt)
                return Libre2Gen1Crypto.streamingUnlockPayload(uid, patch, protocolTime, counter)
            }
        }
        return null
    }
}
