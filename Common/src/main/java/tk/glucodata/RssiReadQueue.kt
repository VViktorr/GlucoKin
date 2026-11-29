package tk.glucodata

import java.lang.ref.WeakReference
import java.util.ArrayDeque
import java.util.concurrent.Executor
import java.util.function.BooleanSupplier
import java.util.function.Consumer

/** Serializes optional RSSI samples across GATT clients. Android shares RSSI callback routing. */
internal class RssiReadQueue<G : Any>(
    private val worker: Executor,
    private val postTimeout: Consumer<Runnable>,
) {
    private class Read<G>(val gatt: G, val start: BooleanSupplier, val onTimeout: Runnable)

    private val pending = ArrayDeque<Read<G>>()
    private val awaitingLateResult = ArrayList<WeakReference<G>>()
    private var active: Read<G>? = null
    private var acceptingResult = false

    @Synchronized
    fun request(gatt: G, start: BooleanSupplier, onTimeout: Runnable) {
        if (active?.gatt === gatt) return
        awaitingLateResult.removeAll { it.get() == null }
        if (awaitingLateResult.any { it.get() === gatt } || pending.any { it.gatt === gatt }) return
        pending.addLast(Read(gatt, start, onTimeout))
        dispatchNext()
    }

    @Synchronized
    fun onResult(gatt: G?) {
        if (awaitingLateResult.removeAll { it.get() === gatt }) return
        val read = active ?: return
        if (acceptingResult && read.gatt === gatt) finish(read)
    }

    private fun dispatchNext() {
        if (active != null || pending.isEmpty()) return
        val read = pending.removeFirst()
        active = read
        worker.execute { start(read) }
    }

    private fun start(read: Read<G>) {
        synchronized(this) {
            acceptingResult = true
        }
        if (read.start.asBoolean) {
            postTimeout.accept {
                if (expire(read)) read.onTimeout.run()
            }
        } else {
            finish(read)
        }
    }

    @Synchronized
    private fun expire(read: Read<G>): Boolean {
        if (active !== read) return false
        // Wait for Android's late callback before reusing the same GATT.
        awaitingLateResult.add(WeakReference(read.gatt))
        return finish(read)
    }

    @Synchronized
    private fun finish(read: Read<G>): Boolean {
        if (active !== read) return false
        active = null
        acceptingResult = false
        dispatchNext()
        return true
    }
}
