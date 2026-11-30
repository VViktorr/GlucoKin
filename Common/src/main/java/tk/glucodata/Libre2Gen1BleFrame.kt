package tk.glucodata

import tk.glucodata.drivers.libre2.Libre2Gen1CheckpointSchedule
import tk.glucodata.drivers.libre2.Libre2Gen1Crypto
import tk.glucodata.drivers.libre2.Libre2Gen1Samples

internal class Libre2Gen1BleFrame private constructor(
    private val raw: ByteArray,
    private val decoded: ByteArray,
    private val samples: IntArray,
) {
    fun persist(stream: Long, stats: LongArray?, checkpoints: Libre2Gen1CheckpointSchedule, receivedAt: Long): Long =
        Natives.processTooth(stream, raw, decoded, stats, samples,
            Libre2Gen1Samples.windowMerger(samples), checkpoints.writerIfDue(receivedAt))

    companion object {
        @JvmStatic
        fun decode(uid: ByteArray?, frame: ByteArray): Libre2Gen1BleFrame? {
            val plaintext = Libre2Gen1Crypto.decryptBle(uid ?: return null, frame) ?: return null
            val decoded = frame.copyOf()
            plaintext.copyInto(decoded, destinationOffset = 2)
            return Libre2Gen1BleFrame(frame, decoded, Libre2Gen1Samples.decode(plaintext))
        }
    }
}
