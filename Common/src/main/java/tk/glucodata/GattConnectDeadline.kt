package tk.glucodata

import java.util.function.Consumer

/** A cancellable deadline tied to one GATT attempt, serialized with its owner. */
internal class GattConnectDeadline<T>(
    private val lock: Any,
    private val scheduler: Scheduler,
    private val expired: Consumer<T>,
) {
    fun interface Cancellation {
        fun cancel()
    }

    fun interface Scheduler {
        fun schedule(task: Runnable, delayMillis: Long): Cancellation
    }

    private var ticket: Any? = null
    private var current: T? = null
    private var pending: Cancellation? = null

    fun arm(attempt: T, delayMillis: Long) {
        synchronized(lock) {
            cancel()
            current = attempt
            val next = Any()
            ticket = next
            pending = scheduler.schedule({
                synchronized(lock) {
                    // The executor may already have dispatched a cancelled task.
                    if (ticket === next) {
                        ticket = null
                        current = null
                        pending = null
                        expired.accept(attempt)
                    }
                }
            }, delayMillis)
        }
    }

    fun completed(attempt: T) {
        synchronized(lock) {
            if (ticket != null && current === attempt) cancel()
        }
    }

    fun cancel() {
        synchronized(lock) {
            ticket = null
            current = null
            pending?.cancel()
            pending = null
        }
    }
}
