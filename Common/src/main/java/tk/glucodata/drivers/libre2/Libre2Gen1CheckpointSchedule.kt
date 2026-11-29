package tk.glucodata.drivers.libre2

import java.util.concurrent.TimeUnit
import java.util.function.BiPredicate

/** Keeps checkpoint deadlines per connected sensor, using the monotonic BLE clock. */
internal class Libre2Gen1CheckpointSchedule(
    private val writer: BiPredicate<ByteArray, ByteArray> = Libre2Gen1Checkpoint,
) {
    private var nextAttempt: Long? = null

    fun onReadingAccepted(now: Long) {
        if (nextAttempt == null) nextAttempt = now + INTERVAL
    }

    fun writerIfDue(now: Long): BiPredicate<ByteArray, ByteArray>? {
        if (now < (nextAttempt ?: return null)) return null
        return BiPredicate { path, state ->
            val saved = writer.test(path, state)
            nextAttempt = now + if (saved) INTERVAL else RETRY
            saved
        }
    }

    private companion object {
        val INTERVAL = TimeUnit.HOURS.toMillis(1)
        val RETRY = TimeUnit.MINUTES.toMillis(1)
    }
}
