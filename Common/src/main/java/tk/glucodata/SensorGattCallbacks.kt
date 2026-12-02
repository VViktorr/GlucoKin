package tk.glucodata

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanResult
import android.os.Build
import tk.glucodata.drivers.ManagedBluetoothSensorDriver
import tk.glucodata.drivers.ManagedSensorIdentityRegistry
import tk.glucodata.drivers.ManagedSensorViewModeStore
import tk.glucodata.drivers.aidex.AiDexNativeFactory

internal object SensorGattCallbacks {
    @JvmStatic
    fun create(name: String, dataPtr: Long): SuperGattCallback {
        if (name.startsWith("X-")) {
            return AiDexNativeFactory.createBleManager(name, dataPtr)
        }

        val hasLibre3 = BuildConfig.libreVersion == 3
        val hasDexcom = BuildConfig.DexCom == 1
        val hasSibionics = BuildConfig.SiBionics == 1
        if (hasLibre3 || hasDexcom || hasSibionics) {
            val version = Natives.getLibreVersion(dataPtr)
            if (hasLibre3 && version == 3) return Libre3GattCallback(name, dataPtr)
            if (hasDexcom) {
                when (version) {
                    0x40 -> return DexGattCallback(name, dataPtr)
                    0x20 -> return AccuGattCallback(name, dataPtr)
                    SensorSourceResolver.SENSOR_KIND_CARESENS_AIR -> return AirGattCallback(name, dataPtr)
                }
            }
            if (hasSibionics && version == 0x10) return SiGattCallback(name, dataPtr)
        }

        return if (Natives.getsensorgen(dataPtr) == 1) {
            ManagedSensorViewModeStore.restoreLibre2Gen1(Applic.app, name, newlyRegistered = false) { mode ->
                Natives.setViewMode(dataPtr, mode)
                true
            }
            Libre2Gen1KotlinGattCallback(name, dataPtr)
        } else {
            Libre2GattCallback(name, dataPtr)
        }
    }

    @JvmStatic
    fun restore(bluetooth: SensorBluetooth, names: Array<String>?) {
        val filtered = SensorBluetooth.filterActiveSensorNames(names)
        for (name in SensorBluetooth.distinctRuntimeSensorIds(filtered?.asList())) {
            if (name == null) continue
            if (!SensorBluetooth.isValidShortSensorName(name)) {
                if (Log.doLog) Log.w("SensorBluetooth", "setDevice skip invalid name $name")
                continue
            }
            if (Log.doLog) Log.i("SensorBluetooth", "setDevice $name")
            if (findIndex(name) >= 0 || hasPersistedManagedRecord(name) || shouldSuppressGenericManagedShell(name)) {
                continue
            }

            val callback = bluetooth.getGattCallback(name, Natives.getdataptr(name))
            if (callback != null) {
                if (findIndex(callback.SerialNumber ?: name) >= 0) {
                    callback.free()
                    continue
                }
                SensorBluetooth.gattcallbacks.add(callback)
                bluetooth.adoptCurrentSensorIfBlank(name)
            }
            bluetooth.resetScanBackoff()
        }
        bluetooth.addPersistedManagedCallbacks()
        Natives.setmaxsensors(SensorBluetooth.gattcallbacks.size)
    }

    @JvmStatic
    fun restoreManaged(bluetooth: SensorBluetooth) {
        val context = Applic.app ?: return
        for (sensorId in ManagedSensorIdentityRegistry.persistedSensorIds(context)) {
            if (findIndex(sensorId) >= 0) continue
            val dataPtr = resolvePersistedManagedDataptr(sensorId)
            val callback = ManagedSensorIdentityRegistry.createManagedCallback(context, sensorId, dataPtr) ?: continue
            if (findIndex(callback.SerialNumber) >= 0) {
                // A duplicate can share the live callback's native data.
                callback.discard()
                continue
            }
            SensorBluetooth.gattcallbacks.add(callback)
            val canRunWithoutNativeData = callback is ManagedBluetoothSensorDriver && callback.canConnectWithoutDataptr()
            if (dataPtr != 0L || canRunWithoutNativeData) bluetooth.adoptCurrentSensorIfBlank(sensorId)
            if (canRunWithoutNativeData) callback.connectDevice(0)
        }
    }

    @JvmStatic
    fun hasPersistedManagedRecord(sensorId: String?): Boolean {
        val context = Applic.app ?: return false
        if (sensorId.isNullOrEmpty()) return false
        return ManagedSensorIdentityRegistry.persistedSensorIds(context).any { SensorIdentity.matches(it, sensorId) }
    }

    @JvmStatic
    fun shouldSuppressGenericManagedShell(sensorId: String?): Boolean =
        !sensorId.isNullOrEmpty() && !hasPersistedManagedRecord(sensorId) &&
            !ManagedSensorIdentityRegistry.resolveManagedNativeSensorName(sensorId).isNullOrEmpty()

    @JvmStatic
    fun resolvePersistedManagedDataptr(sensorId: String?): Long {
        if (Applic.app == null || sensorId.isNullOrEmpty()) return 0L
        ManagedSensorIdentityRegistry.resolveManagedCallbackDataptr(sensorId)?.let { return it }
        val nativeName = ManagedSensorIdentityRegistry.resolveManagedNativeSensorName(sensorId)
        return if (nativeName.isNullOrEmpty()) 0L else Natives.getdataptr(nativeName)
    }

    @JvmStatic
    fun connectAll(bluetooth: SensorBluetooth, delayMillis: Long): Boolean {
        if (Log.doLog) Log.i("SensorBluetooth", "connectToAllActiveDevices($delayMillis)")
        if (!SensorBluetooth.bluetoothIsEnabled()) {
            Applic.Toaster(R.string.enable_bluetooth)
            return false
        }
        var scanNeeded = false
        for (callback in SensorBluetooth.gattcallbacks) {
            if (SensorBluetooth.mirroredOverClone(callback, "connectToAllActiveDevices")) continue
            if (!callback.connectDevice(delayMillis)) scanNeeded = true
        }
        return scanNeeded && bluetooth.scanStarter(delayMillis)
    }

    @JvmStatic
    @SuppressLint("MissingPermission")
    fun checkAndConnect(bluetooth: SensorBluetooth, callback: SuperGattCallback, delay: Long): Boolean {
        val serial = callback.SerialNumber
        if (Log.doLog) Log.i("SensorBluetooth", "checkandconnect($serial,$delay)")
        if (SensorOwnershipRuntime.blocksLocalConnection(serial)) {
            if (Log.doLog) Log.i("SensorBluetooth", "checkandconnect skipped: ownership released $serial")
            return false
        }
        if (SensorBluetooth.mirroredOverClone(callback, "checkandconnect")) return false

        var adapter = SensorBluetooth.currentScanAdapter()
        if (adapter == null) {
            val manager = SensorBluetooth.currentBluetoothManager()
            if (manager != null) {
                try {
                    adapter = manager.adapter
                    SensorBluetooth.setBluetoothAdapter(adapter)
                } catch (error: Throwable) {
                    Log.stack("SensorBluetooth", "checkandconnect getAdapter", error)
                }
            }
        }

        val address = callback.mActiveDeviceAddress
        if (address != null) {
            if (BluetoothAdapter.checkBluetoothAddress(address)) {
                if (Log.doLog) Log.i("SensorBluetooth", "$serial checkBluetoothAddress($address) succeeded")
                if (adapter != null) {
                    callback.mActiveBluetoothDevice = adapter.getRemoteDevice(address)
                } else if (Log.doLog) {
                    Log.w("SensorBluetooth", "$serial adapter unavailable for $address")
                }
                bluetooth.connectToActiveDevice(callback, delay)
                return false
            }
            if (Log.doLog) Log.i("SensorBluetooth", "$serial checkBluetoothAddress($address) failed")
            callback.setDeviceAddress(null)
        }

        val activity = MainActivity.thisone
        if (!(activity?.finepermission() ?: Applic.mayscan())) return true
        bluetooth.connectToActiveDevice(callback, delay)
        return false
    }

    @JvmStatic
    fun connectOne(bluetooth: SensorBluetooth, callback: SuperGattCallback, delayMillis: Long): Boolean {
        if (Log.doLog) Log.i("SensorBluetooth", "connectToActiveDevice(${callback.SerialNumber},$delayMillis)")
        if (SensorBluetooth.mirroredOverClone(callback, "connectToActiveDevice")) return false
        return !callback.connectDevice(delayMillis) && !bluetooth.mScanning && bluetooth.scanStarter(delayMillis)
    }

    @JvmStatic
    fun findIndex(serial: String?): Int {
        if (serial == null) return -1
        val callbacks = SensorBluetooth.gattcallbacks
        val exact = callbacks.indexOfFirst { serial == it.SerialNumber }
        return if (exact >= 0) exact else callbacks.indexOfFirst {
            SensorBluetooth.callbackMatchesSensorId(it, serial)
        }
    }

    @JvmStatic
    fun add(bluetooth: SensorBluetooth, serial: String?, dataPtr: Long): Boolean {
        if (Log.doLog) Log.d("SensorBluetooth", "addDevice $serial")
        val callbacks = SensorBluetooth.gattcallbacks
        val index = findIndex(serial)
        if (index >= 0) {
            val existing = callbacks[index]
            if (Log.doLog) Log.w("SensorBluetooth", "addDevice dedupe existing callback for $serial")
            if (dataPtr != 0L) existing.dataptr = dataPtr
            return bluetooth.checkandconnect(existing, 0)
        }
        if (dataPtr == 0L) {
            Log.e("SensorBluetooth", "dataptr==0L")
            return false
        }
        val callback = bluetooth.getGattCallback(serial, dataPtr)
        callbacks.add(callback)
        bluetooth.adoptCurrentSensorIfBlank(serial)
        Natives.setmaxsensors(callbacks.size)
        return bluetooth.connectRegisteredSensor(callback)
    }

    @JvmStatic
    fun resolveReplacement(removedSerial: String?, preferredCandidates: Iterable<String?>?): String? {
        val candidates = linkedSetOf<String>()
        fun addCandidate(serial: String?) {
            if (serial != null && SensorBluetooth.isValidShortSensorName(serial) &&
                !SensorIdentity.matches(serial, removedSerial)
            ) {
                candidates.add(serial)
            }
        }

        preferredCandidates?.forEach(::addCandidate)
        try {
            Natives.activeSensors()?.forEach(::addCandidate)
        } catch (error: Throwable) {
            Log.e("SensorBluetooth", "resolveReplacementSensorSerial activeSensors failed: ${error.message}")
        }
        if (SensorBluetooth.blueone != null) {
            SensorBluetooth.gattcallbacks.forEach { addCandidate(it.SerialNumber) }
        }
        val resolvedMain = try {
            SensorIdentity.resolveMainSensor()
        } catch (error: Throwable) {
            Log.e("SensorBluetooth", "resolveReplacementSensorSerial resolveMainSensor failed: ${error.message}")
            null
        }
        return SensorIdentity.pickReplacementSensor(candidates.toList(), resolvedMain, removedSerial)
    }

    @JvmStatic
    fun rehomeAfterRemoval(removedSerial: String?, preferredCandidates: Iterable<String?>?) {
        if (removedSerial.isNullOrEmpty() || !SensorIdentity.lostMainRole(removedSerial)) return
        val replacement = resolveReplacement(removedSerial, preferredCandidates)
        SensorBluetooth.setCurrentSensorSelection(replacement ?: "")
        if (Log.doLog) {
            Log.i("SensorBluetooth", "rehomeCurrentSensorAfterRemoval $removedSerial -> ${replacement ?: "<cleared>"}")
        }
    }

    @JvmStatic
    fun remove(bluetooth: SensorBluetooth, serial: String?) {
        val callbacks = SensorBluetooth.gattcallbacks
        val target = findIndex(serial)
        for (index in callbacks.indices) {
            val callback = callbacks[index]
            if (index != target) {
                callback.stopHealth = false
                continue
            }

            val removedSerial = callback.SerialNumber
            if (Log.doLog) Log.i("SensorBluetooth", "removeDevice $removedSerial")
            callback.free(SuperGattCallback.LifecycleReason.SENSOR_REMOVAL)
            callbacks.removeAt(index)
            bluetooth.rehomeCurrentSensorAfterRemoval(serial)
            if (removedSerial != null && removedSerial != serial) {
                bluetooth.rehomeCurrentSensorAfterRemoval(removedSerial)
            }
            Natives.setmaxsensors(callbacks.size)
            removePersistedSensor(serial)
            if (removedSerial != null && removedSerial != serial) removePersistedSensor(removedSerial)
            for (remaining in index until callbacks.size) callbacks[remaining].stopHealth = false
            GlucoseUpdateBroadcaster.sendNow()
            return
        }
        if (Log.doLog) Log.i("SensorBluetooth", "removeDevice: didn't remove$serial")
    }

    private fun removePersistedSensor(serial: String?) {
        val app = Applic.app ?: return
        if (serial.isNullOrEmpty()) return
        try {
            ManagedSensorIdentityRegistry.removePersistedSensor(app, serial)
        } catch (error: Throwable) {
            Log.e("SensorBluetooth", "removePersistedManagedSensor failed: ${error.message}")
        }
        try {
            ManagedCurrentSensor.clearIfMatches(serial)
        } catch (error: Throwable) {
            Log.e("SensorBluetooth", "ManagedCurrentSensor.clearIfMatches failed: ${error.message}")
        }
    }

    @JvmStatic
    fun resetNativeStream(bluetooth: SensorBluetooth, streamPtr: Long, serial: String?): Boolean {
        bluetooth.stopScanBeforeReset()
        val existing = SensorBluetooth.gattcallbacks.firstOrNull { Natives.sameSensor(streamPtr, it.dataptr) }
            ?: return bluetooth.addDevice(serial, streamPtr)
        if (Log.doLog) Log.d("SensorBluetooth", "reset free $serial")
        existing.resetdataptr()
        existing.sensorstartmsec = Natives.getSensorStartmsec(existing.dataptr)
        existing.setPause(false)
        // NFC created a separate stream wrapper for the same native record.
        Natives.freedataptr(streamPtr)
        return bluetooth.checkandconnect(existing, 0)
    }

    @JvmStatic
    fun reset(bluetooth: SensorBluetooth, serial: String?, dataPtrOut: LongArray): Boolean {
        if (serial == null) {
            dataPtrOut[0] = 0L
            return false
        }

        bluetooth.stopScanBeforeReset()
        val current = SensorBluetooth.gattcallbacks.firstOrNull { serial == it.SerialNumber }
        if (current != null) {
            if (Log.doLog) Log.d("SensorBluetooth", "reset free $serial")
            dataPtrOut[0] = current.resetdataptr()
            return bluetooth.checkandconnect(current, 0)
        }

        if (Log.doLog) Log.d("SensorBluetooth", "reset add $serial")
        val dataPtr = Natives.getdataptr(serial)
        dataPtrOut[0] = dataPtr
        return bluetooth.addDevice(serial, dataPtr)
    }

    @JvmStatic
    @SuppressLint("MissingPermission")
    fun matchScan(device: BluetoothDevice, advertisedName: String?, scanResult: ScanResult?): SuperGattCallback? {
        try {
            val deviceName = (advertisedName?.takeUnless { it.isEmptyDeviceName() } ?: device.name)
                ?.takeUnless { it.isEmptyDeviceName() }
            if (Log.doLog) Log.i("SensorBluetooth", "deviceName=$deviceName")

            val address = device.address
            val callbacks = SensorBluetooth.gattcallbacks
            for (callback in callbacks) {
                val activeAddress = callback.mActiveDeviceAddress
                if (activeAddress != null && address == activeAddress) {
                    val currentName = callback.mDeviceName
                    if (deviceName != null && (currentName == null || currentName.isEmptyDeviceName())) {
                        callback.mDeviceName = deviceName
                        SensorDisplayName.pushIfChanged()
                    }
                    return callback
                }
            }

            if (deviceName != null) {
                for (callback in callbacks) {
                    if (callback.matchDeviceName(deviceName, address)) {
                        val nameChanged = deviceName != callback.mDeviceName
                        callback.mDeviceName = deviceName
                        if (nameChanged) SensorDisplayName.pushIfChanged()
                        return callback
                    }
                    if (Log.doLog) Log.d("SensorBluetooth", "not: ${callback.SerialNumber}")
                }
            } else if (Log.doLog) {
                Log.d("SensorBluetooth", "Scan returns device without name")
            }

            return scanResult?.let { result -> callbacks.firstOrNull { it.matchScanResult(result) } }
        } catch (error: Throwable) {
            Log.stack("SensorBluetooth", "getCallback", error)
            if (!Applic.canBluetooth()) Applic.missingScanPermission()
            return null
        }
    }

    // Match String.trim() in the original Java scanner, including ASCII control characters.
    private fun String.isEmptyDeviceName(): Boolean = all { it <= ' ' }

    @JvmStatic
    @SuppressLint("MissingPermission")
    fun handleScan(
        bluetooth: SensorBluetooth,
        manager: BluetoothManager?,
        device: BluetoothDevice,
        advertisedName: String?,
        scanResult: ScanResult?,
    ): Boolean {
        try {
            val callback = matchScan(device, advertisedName, scanResult)
            if (callback == null) {
                if (Log.doLog) Log.d("SensorBluetooth", "BLE unknown device")
                return false
            }

            val firstSighting = callback.foundtime == 0L
            var shouldConnect = firstSighting
            if (firstSighting) {
                callback.foundtime = System.currentTimeMillis()
                if (callback.mBluetoothGatt != null && callback.mActiveBluetoothDevice === device) {
                    val state = checkNotNull(manager).getConnectionState(device, BluetoothProfile.GATT)
                    if (state == BluetoothGatt.STATE_CONNECTED || state == BluetoothGatt.STATE_CONNECTING) {
                        shouldConnect = false
                        if (Log.doLog) Log.i("SensorBluetooth", "old device connected state=$state")
                    }
                }
            } else if (Log.doLog) {
                Log.i("SensorBluetooth", "old device connected foundtime=${callback.foundtime}")
            }

            callback.setDevice(device)
            val allFound = SensorBluetooth.everyScanTargetFound(SensorBluetooth.gattcallbacks)
            if (allFound) bluetooth.stopScan(false)
            if (shouldConnect) bluetooth.connectToActiveDevice(callback, 0)
            return allFound
        } catch (error: Throwable) {
            Log.stack("SensorBluetooth", "checkdevice", error)
            if (Build.VERSION.SDK_INT > 30 && !Applic.mayscan()) Applic.missingScanPermission()
            return true
        }
    }
}
