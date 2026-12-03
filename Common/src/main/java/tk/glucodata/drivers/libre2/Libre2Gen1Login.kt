package tk.glucodata.drivers.libre2

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Creates a BLE login and advances the original counter under the shared sensor-record lock. */
internal object Libre2Gen1Login {
    @JvmStatic
    fun reserve(uid: ByteArray, patch: ByteArray, enabledAt: Long, recordCounter: ByteBuffer): ByteArray? {
        if (Libre2Gen1RecordLifecycle.sensorSerial(uid, patch) == null ||
            enabledAt !in 0L..0xffffffffL ||
            recordCounter.capacity() != Int.SIZE_BYTES || recordCounter.isReadOnly
        ) return null
        recordCounter.order(ByteOrder.nativeOrder())
        val counter = recordCounter.getInt(0)
        val payload = Libre2Gen1Crypto.streamingUnlockPayload(
            uid, patch, Libre2Gen1Crypto.protocolSeconds(enabledAt), counter,
        ) ?: return null
        recordCounter.putInt(0, counter + 1)
        return payload
    }
}
