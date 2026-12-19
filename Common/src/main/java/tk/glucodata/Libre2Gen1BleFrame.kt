package tk.glucodata

import tk.glucodata.drivers.libre2.Libre2Gen1CheckpointSchedule
import tk.glucodata.drivers.libre2.Libre2Gen1Crypto
import tk.glucodata.drivers.libre2.Libre2Gen1Samples

internal class Libre2Gen1BleFrame private constructor(
    private val raw: ByteArray,
    private val decoded: ByteArray,
    private val samples: IntArray,
) {
    var temperatureCelsius: Float? = null
        private set

    fun persist(stream: Long, stats: LongArray?, checkpoints: Libre2Gen1CheckpointSchedule, receivedAt: Long): Long =
        Natives.processTooth(stream, raw, decoded, stats, samples,
            Libre2Gen1Samples.windowMerger(samples) { temperatureCelsius = it }, checkpoints.writerIfDue(receivedAt))

    companion object {
        @JvmStatic
        fun decode(uid: ByteArray?, frame: ByteArray): Libre2Gen1BleFrame? {
            if (uid == null || uid.size != 8 || frame.size != 46) return null
            val raw = frame.copyOf()
            val plaintext = Libre2Gen1Crypto.decryptBle(uid, raw) ?: return null
            val decoded = raw.copyOf()
            plaintext.copyInto(decoded, destinationOffset = 2)
            return Libre2Gen1BleFrame(raw, decoded, Libre2Gen1Samples.decode(plaintext))
        }
    }
}
