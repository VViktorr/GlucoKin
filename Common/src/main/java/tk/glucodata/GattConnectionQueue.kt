package tk.glucodata

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.os.Build
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

@SuppressLint("MissingPermission")
internal class GattConnectionQueue(private val callback: SuperGattCallback) {
    private var ticket: Any? = null
    private var pending: ScheduledFuture<*>? = null

    @Volatile
    private var startedAtMillis = 0L

    fun enqueue(delayMillis: Long): Boolean = synchronized(callback) {
        val serial = callback.SerialNumber
        if (Log.doLog) Log.i(TAG, "connectDevice($delayMillis) $serial")
        if (!canConnect()) return@synchronized false
        if (ticket != null) {
            if (Log.doLog) Log.i(TAG, "connectDevice skipped, connect already pending for $serial")
            return@synchronized true
        }

        // A disconnected GATT object can still be stored. Release it before a new attempt.
        if (callback.mBluetoothGatt != null) {
            if (Log.doLog) Log.d(TAG, "$serial getConnectDevice: clearing stale mBluetoothGatt")
            callback.closeGattTransport()
        }
        if (callback.mActiveDeviceAddress == null || callback.mActiveBluetoothDevice == null) {
            if (Log.doLog) Log.i(TAG, "$serial cb.mActiveBluetoothDevice == null")
            SensorBluetooth.blueone?.scanStarter(0)
            callback.foundtime = 0L
            return@synchronized false
        }

        val next = Any()
        ticket = next
        try {
            pending = Applic.scheduler.schedule(Runnable { runAttempt(next) }, delayMillis, TimeUnit.MILLISECONDS)
        } catch (error: RuntimeException) {
            ticket = null
            throw error
        }
        true
    }

    fun hasPendingAttempt(): Boolean = synchronized(callback) { ticket != null }

    fun cancel() {
        synchronized(callback) {
            ticket = null
            pending?.cancel(false)
            pending = null
        }
    }

    private fun runAttempt(expected: Any) {
        synchronized(callback) {
            // A cancelled task may already be running and waiting to acquire this monitor.
            if (ticket !== expected) return
            pending = null
            try {
                openConnection()
            } finally {
                if (ticket === expected) ticket = null
            }
        }
    }

    private fun canConnect(): Boolean =
        !callback.stop && !CloneSensorRegistry.isCloneSensor(callback.SerialNumber) &&
            !SensorOwnershipRuntime.blocksLocalConnection(callback.SerialNumber) &&
            (callback.dataptr != 0L || callback.allowConnectWithoutDataptr())

    private fun openConnection() {
        val serial = callback.SerialNumber
        if (Log.doLog) Log.i(TAG, "getConnectDevice Runnable $serial")
        if (!canConnect()) {
            if (Log.doLog) Log.i(TAG, "$serial getConnectDevice: cancelled (stop=${callback.stop}, dataptr=${callback.dataptr})")
            return
        }

        val device = callback.mActiveBluetoothDevice
        if (SensorBluetooth.blueone == null) {
            Log.e(TAG, "$serial sensorbluetooth==null")
            return
        }
        if (!SensorBluetooth.bluetoothIsEnabled()) {
            Log.e(TAG, "$serial !sensorbluetooth.bluetoothIsEnabled()")
            return
        }
        if (device == null) {
            Log.e(TAG, "$serial device==null")
            return
        }
        if (callback.mBluetoothGatt != null) {
            if (Log.doLog) Log.d(TAG, "$serial cb.mBluetoothGatt!=null")
            return
        }
        val deviceName = device.name
        if (deviceName != null) callback.mDeviceName = deviceName
        if (Log.doLog) {
            Log.d(TAG, "$serial Try connection to ${device.address} $deviceName autoconnect=${callback.useAutoConnect()}")
        }
        try {
            startedAtMillis = System.currentTimeMillis()
            val gatt = callback.openGatt(device)
            callback.mBluetoothGatt = gatt
            if (Applic.isWearable) callback.setGattOptions(gatt)
            if (gatt != null) callback.watchConnectionAttempt(gatt)
            if (Log.doLog) Log.i(TAG, "$serial after connectGatt =$gatt")
            callback.connectTime = System.currentTimeMillis()
        } catch (error: SecurityException) {
            val message = if (Build.VERSION.SDK_INT > 30) {
                Applic.getContext().getString(R.string.turn_on_nearby_devices_permission)
            } else {
                error.message.orEmpty()
            }
            Applic.Toaster(message)
            Log.stack(TAG, "$serial connectGatt", error)
        } catch (error: Throwable) {
            Log.stack(TAG, "$serial connectGatt", error)
        }
    }

    fun noteFirstCallback(which: String?, gatt: BluetoothGatt?) {
        val started = startedAtMillis
        if (started == 0L) return
        val current = callback.mBluetoothGatt
        if (current != null && gatt != null && gatt !== current) return
        startedAtMillis = 0L
        if (Log.doLog) {
            Log.i(TAG, "${callback.SerialNumber} first GATT callback $which " +
                "${System.currentTimeMillis() - started}ms after connectGatt autoConnect=${callback.useAutoConnect()}")
        }
    }

    private companion object {
        const val TAG = "SuperGattCallback"
    }
}
