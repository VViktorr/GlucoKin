package tk.glucodata

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothProfile
import android.os.Build
import java.util.concurrent.TimeUnit.MILLISECONDS

/** Tracks connection attempts and the local Android GATT link for one callback. */
@SuppressLint("MissingPermission")
internal class GattLinkLifecycle(
    private val callback: SuperGattCallback,
    private val queue: GattConnectionQueue,
) {
    @Volatile
    private var localGatt: BluetoothGatt? = null

    @Volatile
    var isRetired = false
        private set

    private val deadline = GattConnectDeadline<BluetoothGatt>(
        callback,
        { task, delay ->
            val future = Applic.scheduler.schedule(task, delay, MILLISECONDS)
            GattConnectDeadline.Cancellation { future.cancel(false) }
        },
        { attempt -> AndroidGattTransport.retryExpiredAttempt(callback, attempt) },
    )

    fun watch(attempt: BluetoothGatt?) {
        synchronized(callback) {
            if (attempt == null || callback.mBluetoothGatt !== attempt || callback.stop) return
            val timeout = callback.connectionAttemptTimeoutMillis()
            if (timeout > 0L) deadline.arm(attempt, timeout)
        }
    }

    // Called under the callback's monitor.
    fun acceptAttemptCallback(gatt: BluetoothGatt?, state: Int): Boolean {
        if (gatt !== callback.mBluetoothGatt) {
            Log.i(TAG, "${callback.SerialNumber} ignore retired connection callback")
            return false
        }
        if (gatt != null && (state == BluetoothProfile.STATE_CONNECTED || state == BluetoothProfile.STATE_DISCONNECTED)) {
            deadline.completed(gatt)
        }
        return !callback.stop
    }

    fun noteState(gatt: BluetoothGatt?, state: Int) {
        when (state) {
            BluetoothProfile.STATE_CONNECTED -> localGatt = gatt
            BluetoothProfile.STATE_DISCONNECTED -> clearLocalLink(gatt)
        }
    }

    fun isLocallyConnected(gatt: BluetoothGatt?): Boolean = localGatt === gatt

    fun setPaused(pause: Boolean): Boolean = synchronized(callback) {
        if (!pause && isRetired) return@synchronized false
        callback.stop = pause
        if (pause) cancelAttempts()
        true
    }

    fun retire() {
        synchronized(callback) {
            isRetired = true
            callback.stop = true
            cancelAttempts()
        }
    }

    fun cancelAttempts() {
        deadline.cancel()
        queue.cancel()
    }

    fun disconnect() {
        cancelAttempts()
        val gatt = callback.mBluetoothGatt
        if (Log.doLog) Log.i(TAG, if (gatt == null) "Disconnect mBluetoothGatt==null" else "Disconnect")
        gatt?.disconnect()
    }

    fun close() {
        cancelAttempts()
        val serial = callback.SerialNumber
        if (Log.doLog) Log.i(TAG, "close $serial")
        val gatt = callback.mBluetoothGatt
        callback.mBluetoothGatt = null
        if (gatt == null) {
            if (Log.doLog) Log.i(TAG, "close mBluetoothGatt==null")
            return
        }

        callback.onClosingGattTransport()
        clearLocalLink(gatt)
        try {
            AndroidGattTransport.disconnectAndClose(gatt)
        } catch (error: Throwable) {
            val message = if (Build.VERSION.SDK_INT > 30) {
                Applic.getContext().getString(R.string.turn_on_nearby_devices_permission)
            } else {
                error.message.orEmpty()
            }
            Applic.Toaster(message)
            Log.stack(TAG, "$serial BluetoothGatt.close()", error)
        }
    }

    private fun clearLocalLink(gatt: BluetoothGatt?) {
        if (localGatt === gatt) {
            localGatt = null
            WearSensorClaim.onLocalGattDisconnected(callback.SerialNumber)
        }
    }

    private companion object {
        const val TAG = "SuperGattCallback"
    }
}
