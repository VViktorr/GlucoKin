package tk.glucodata

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.IntentCompat
import tk.glucodata.drivers.ManagedBluetoothSensorDriver

@SuppressLint("MissingPermission")
internal class SensorBluetoothReceivers(private val bluetooth: SensorBluetooth) {
    private var adapterRegistered = false
    private var bondRegistered = false
    private var pairingRegistered = false

    private val adapterReceiver = object : BroadcastReceiver() {
        @Suppress("DEPRECATION")
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                BluetoothAdapter.STATE_OFF -> {
                    if (Log.doLog) Log.v(TAG, "BLUETOOTH switched OFF")
                    bluetooth.stopScan(false)
                    for (callback in SensorBluetooth.gattcallbacks) {
                        if (callback.constatchange[1] < callback.constatchange[0]) {
                            callback.constatchange[1] = System.currentTimeMillis()
                            callback.constatstatusstr = "Bluetooth off"
                        }
                        if (callback is ManagedBluetoothSensorDriver) {
                            // Adapter loss is temporary. Keep the managed driver's executor alive.
                            callback.closeGattTransport()
                            try {
                                callback.onBluetoothAdapterUnavailable()
                            } catch (error: Throwable) {
                                Log.stack(TAG, "${callback.SerialNumber} adapter-off cleanup", error)
                            }
                        } else {
                            callback.close()
                        }
                    }
                    if (SensorBluetooth.keepBluetooth) SensorBluetooth.currentScanAdapter().enable()
                }
                BluetoothAdapter.STATE_ON -> {
                    if (Log.doLog) Log.v(TAG, "BLUETOOTH switched ON")
                    if (!Applic.isWearable) Applic.app.numdata.startall()
                    bluetooth.connectToAllActiveDevices(500)
                }
            }
        }
    }

    private val bondReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            if (SensorBluetooth.blueone == null) {
                if (Log.doLog) Log.i(TAG, "Bond Broadcast: no SensorBluetooth")
                return
            }
            if (device == null) {
                Log.e(TAG, "Bond Broadcast: BluetoothDevice.EXTRA_DEVICE ==null")
                return
            }
            val address = device.address
            if (address == null) {
                Log.e(TAG, "Bond Broadcast: device.getAddress()==null")
                return
            }
            val action = intent.action
            if (action == null) {
                Log.e(TAG, "Bond Broadcast: action==null")
                return
            }
            val callback = callbackAt(address)
            if (callback == null) {
                if (Log.doLog) Log.i(TAG, "Bond Broadcast: no sensor matches address $address")
                return
            }
            if (Log.doLog && action == BluetoothDevice.ACTION_BOND_STATE_CHANGED) {
                val state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                val label = when (state) {
                    BluetoothDevice.BOND_BONDING -> "BOND_BONDING"
                    BluetoothDevice.BOND_BONDED -> "BOND_BONDED"
                    BluetoothDevice.BOND_NONE -> "BOND_NONE"
                    BluetoothDevice.ERROR -> "ERROR"
                    else -> state.toString()
                }
                Log.i(TAG, "Broadcast: $label $address")
            }
            callback.bonded()
        }
    }

    private val pairingReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            try {
                val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                val address = device?.address
                if (Log.doLog) Log.i(TAG, "onReceive ACTION_PAIRING_REQUEST $address")
                if (address != null && callbackAt(address)?.pairingRequest() == true) abortBroadcast()
            } catch (error: Throwable) {
                Log.stack(TAG, "ACTION_PAIRING_REQUEST", error)
            }
        }
    }

    @Synchronized
    fun register() {
        if (!adapterRegistered) {
            Applic.app.registerReceiver(adapterReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
            adapterRegistered = true
        }
        if (!bondRegistered) {
            Applic.app.registerReceiver(bondReceiver, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED))
            bondRegistered = true
        }
        if (!pairingRegistered) {
            try {
                // Keep the protected system broadcast receivable from Android's Bluetooth process.
                Applic.app.registerReceiver(pairingReceiver, IntentFilter(BluetoothDevice.ACTION_PAIRING_REQUEST))
                pairingRegistered = true
            } catch (error: Throwable) {
                Log.stack(TAG, "registerReceiver ACTION_PAIRING_REQUEST", error)
            }
        }
    }

    @Synchronized
    fun unregister() {
        if (adapterRegistered) {
            adapterRegistered = false
            unregister(adapterReceiver, "removeBluetoothStateReceiver")
        }
        if (bondRegistered) {
            bondRegistered = false
            unregister(bondReceiver, "removeBondStateReceiver")
        }
        if (pairingRegistered) {
            pairingRegistered = false
            unregister(pairingReceiver, "unregisterReceiver ACTION_PAIRING_REQUEST")
        }
    }

    private fun unregister(receiver: BroadcastReceiver, label: String) {
        try {
            Applic.app.unregisterReceiver(receiver)
        } catch (error: Throwable) {
            Log.stack(TAG, label, error)
        }
    }

    private fun callbackAt(address: String): SuperGattCallback? =
        SensorBluetooth.gattcallbacks.firstOrNull { address == it.mActiveDeviceAddress }

    private companion object {
        const val TAG = "SensorBluetooth"
    }
}
