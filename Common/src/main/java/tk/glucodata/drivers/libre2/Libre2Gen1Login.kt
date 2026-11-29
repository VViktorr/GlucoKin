package tk.glucodata.drivers.libre2

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Builds a BLE login and releases it only after reserving its counter in the shared record. */
internal object Libre2Gen1Login {
    /** The native record lock is held throughout this call, including the write. */
    @JvmStatic
    fun commitCounter(
        expectedStart: Long,
        currentStart: Long,
        expectedPatch: ByteArray,
        currentPatch: ByteArray,
        counter: Int,
        recordCounter: ByteBuffer,
    ): Boolean {
        if (expectedStart != currentStart || !expectedPatch.contentEquals(currentPatch) ||
            recordCounter.capacity() != Int.SIZE_BYTES
        ) return false
        recordCounter.order(ByteOrder.nativeOrder())
        if (recordCounter.getInt(0) != counter) return false
        recordCounter.putInt(0, counter + 1)
        return true
    }

    fun create(
        uid: ByteArray,
        patch: ByteArray,
        read: (ByteArray, ByteArray, LongArray) -> Boolean,
        commit: (Long, Int) -> Boolean,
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
            if (commit(enabledAt, counter)) return payload
        }
        return null
    }
}
