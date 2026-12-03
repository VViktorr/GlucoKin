package tk.glucodata

import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit.MILLISECONDS
import tk.glucodata.drivers.ManagedBluetoothSensorDriver

/** Serializes scan transitions with the Bluetooth manager and invalidates retired tasks. */
internal class BleScanSchedule(
    private val bluetooth: SensorBluetooth,
    private val intervalMillis: Int,
    private val timeoutMillis: Long,
) {
    @Volatile private var pendingOrRunning = false
    private var generation = 0L
    private var pendingAtNanos = 0L
    private var startTask: ScheduledFuture<*>? = null
    private var timeoutTask: ScheduledFuture<*>? = null

    fun isActiveOrPending(): Boolean = bluetooth.mScanning || pendingOrRunning

    fun start(delayMillis: Long): Boolean = synchronized(bluetooth) {
        if (Log.doLog) Log.i(TAG, "scanStarter($delayMillis)")
        val activity = MainActivity.thisone
        if (!(activity?.finepermission() ?: Applic.mayscan())) {
            Applic.missingScanPermission()
            return@synchronized true
        }
        if (!SensorBluetooth.bluetoothIsEnabled()) {
            Applic.Toaster(R.string.bluetooth_is_turned_off)
            return@synchronized false
        }
        if (bluetooth.mScanning) return@synchronized false
        if (pendingOrRunning && dueAt(delayMillis) - pendingAtNanos >= 0L) return@synchronized false

        for (sensor in SensorBluetooth.gattcallbacks) {
            if (sensor.mBluetoothGatt == null &&
                (sensor !is ManagedBluetoothSensorDriver || sensor.shouldShowSearchingStatusWhenIdle())
            ) {
                sensor.constatstatusstr = "Searching for sensors"
            }
        }
        Applic.updatescreen()
        cancelTasks()
        pendingOrRunning = true
        scheduleStart(delayMillis)
        false
    }

    fun stop(retry: Boolean) {
        synchronized(bluetooth) {
            if (Log.doLog) Log.d(TAG, "Stop scanning retry=$retry")
            cancelTasks()
            pendingOrRunning = false
            if (!bluetooth.mScanning) return

            bluetooth.stopscantime = System.currentTimeMillis()
            bluetooth.mScanning = false
            bluetooth.scanner.stop()
            if (retry && SensorBluetooth.bluetoothIsEnabled()) {
                var delayMillis = intervalMillis
                if (bluetooth.scantime > 0L) {
                    for (sensor in SensorBluetooth.gattcallbacks) {
                        val foundAt = sensor.foundtime
                        if (foundAt > bluetooth.scantime && SuperGattCallback.lastfound() > foundAt) {
                            bluetooth.increasedwait *= 2
                            delayMillis = bluetooth.increasedwait
                        }
                    }
                }
                start(delayMillis.toLong())
            }
        }
    }

    private fun runScan(expectedGeneration: Long) {
        synchronized(bluetooth) {
            if (expectedGeneration != generation || !pendingOrRunning || bluetooth.mScanning) return
            try {
                bluetooth.scantime = System.currentTimeMillis()
                if (!SensorBluetooth.bluetoothIsEnabled() ||
                    !SensorBluetooth.hasScanTargets(SensorBluetooth.gattcallbacks)
                ) {
                    pendingOrRunning = false
                    Log.i(TAG, "scanRunnable: nothing to scan (BT off or no Bluetooth sensors)")
                } else if (!bluetooth.scanner.init()) {
                    Log.w(TAG, "Scanner init failed, retrying in 2s...")
                    scheduleStart(2_000)
                } else if (bluetooth.scanner.start()) {
                    bluetooth.mScanning = true
                    timeoutTask = Applic.scheduler.schedule(
                        Runnable { onTimeout(expectedGeneration) }, timeoutMillis, MILLISECONDS,
                    )
                    Log.i(TAG, "scanRunnable: Scanner STARTED")
                } else {
                    pendingOrRunning = false
                    Log.w(TAG, "scanRunnable: Scanner START FAILED")
                }
            } catch (error: Exception) {
                pendingOrRunning = false
                Log.stack(TAG, "scanRunnable EXCEPTION", error)
            }
        }
    }

    private fun onTimeout(expectedGeneration: Long) {
        synchronized(bluetooth) {
            if (expectedGeneration != generation || !bluetooth.mScanning) return
            Log.i(TAG, "Timeout scanning")
            bluetooth.scantimeouttime = System.currentTimeMillis()
            stop(true)
        }
    }

    private fun scheduleStart(delayMillis: Long) {
        val expectedGeneration = generation
        pendingAtNanos = dueAt(delayMillis)
        startTask = Applic.scheduler.schedule(Runnable { runScan(expectedGeneration) }, delayMillis, MILLISECONDS)
    }

    private fun dueAt(delayMillis: Long): Long = System.nanoTime() + MILLISECONDS.toNanos(delayMillis.coerceAtLeast(0))

    private fun cancelTasks() {
        generation++
        startTask?.cancel(false)
        startTask = null
        timeoutTask?.cancel(false)
        timeoutTask = null
    }

    private companion object {
        const val TAG = "SensorBluetooth"
    }
}
