package tk.glucodata

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.TimeUnit
import tk.glucodata.SuperGattCallback.LifecycleReason
import tk.glucodata.drivers.libre2.Libre2Gen1CheckpointSchedule
import tk.glucodata.drivers.libre2.Libre2Gen1Login
import tk.glucodata.drivers.libre2.Libre2Gen1ConnectionPolicy as Policy

/** Owns the Gen1 BLE lifecycle on the shared Android GATT transport. */
@SuppressLint("MissingPermission")
internal class Libre2Gen1KotlinGattCallback(serial: String, nativeStream: Long) :
    SuperGattCallback(serial, nativeStream, 1) {

    private enum class Phase { IDLE, DISCOVERING, LOGIN, SUBSCRIBING, STREAMING }

    private var profile = Libre2ReconnectSettings.get(serial)
    private var closedLinkAt = -1L
    private var loginSubmission = "none"
    private var loginCompletion = "none"

    @Synchronized
    fun applySelectedProfile() {
        val selected = Libre2ReconnectSettings.get(SerialNumber)
        if (selected == profile) return
        val restart = ownsConnection()
        endAttempt("profile-change")
        cancelRecovery()
        closeTransport("profile-change")
        profile = selected
        if (restart) connectDevice(0L)
    }

    private var phase = Phase.IDLE
    private var subscriptionQueued = false
    private var rawCharacteristic: BluetoothGattCharacteristic? = null
    @Volatile private var streamingGatt: BluetoothGatt? = null
    private var frameUid: ByteArray? = null
    private val frames = Libre2Gen1FrameAssembler()
    private val handshakeDeadline = GattConnectDeadline<BluetoothGatt>(
        this,
        { task, delay ->
            val pending = Applic.scheduler.schedule(task, delay, TimeUnit.MILLISECONDS)
            GattConnectDeadline.Cancellation { pending.cancel(false) }
        },
        { gatt -> if (acceptGattCallback(gatt)) fail(gatt, "handshake-timeout") },
    )

    private var disconnectingGatt: BluetoothGatt? = null
    private var retryDelayMs = 0L
    private var closeReason: String? = null
    private var disconnectReason = "reconnect-requested"
    private var linkStartedAt = -1L
    private var attemptStartedAt = -1L
    private var lastFrameAt = -1L
    private var packetGapAt = -1L
    private var failures = 0
    private var packets = 0
    private var attempt = 0
    private var softRecoveryTried = false
    private var hardRecoveryUsed = false
    private var recovering = false
    private var recoveryWakeLock: PowerManager.WakeLock? = null
    private var lastCompleted = "connect-queued"
    private var lastResult = "none"
    private var operationStartedAt = 0L
    private var lastConnectionParams = "none"
    @Volatile private var firstReadingPending = true
    internal val awaitingSessionReading: Boolean get() = hasLocallyConnectedGatt() && firstReadingPending
    private var historyRows = 0L
    private val frameStats = LongArray(2)
    private val disconnectDeadline = deadline<BluetoothGatt> { retryAfterDisconnect(it, "disconnect-timeout-$disconnectReason") }
    private val streamDeadline = deadline<BluetoothGatt>(::streamSilent)
    private var retryLoginWrite: (() -> Unit)? = null
    private val loginRetryDeadline = deadline<BluetoothGatt> { gatt ->
        val retry = retryLoginWrite
        retryLoginWrite = null
        if (acceptGattCallback(gatt) && phase == Phase.LOGIN) retry?.invoke()
    }
    private val escalationDeadline = deadline<Any> { hardRecover() }
    private val recoveryDeadline = deadline<Any> {
        recovering = false
        libre2Diag("hard-recovery-resume", "")
        if (!connectDevice(0L)) releaseRecoveryWakeLock()
    }

    private fun <T : Any> deadline(expired: (T) -> Unit) = GattConnectDeadline<T>(
        this,
        { task, delay ->
            val pending = Applic.scheduler.schedule(task, delay, TimeUnit.MILLISECONDS)
            GattConnectDeadline.Cancellation { pending.cancel(false) }
        },
        expired,
    )

    private fun ownsConnection(): Boolean = !stop && dataptr != 0L &&
        !CloneSensorRegistry.isCloneSensor(SerialNumber) &&
        !SensorOwnershipRuntime.blocksLocalConnection(SerialNumber)

    private fun acceptGattCallback(gatt: BluetoothGatt): Boolean =
        gatt === mBluetoothGatt && disconnectingGatt == null && !recovering && ownsConnection()

    override fun connectionAttemptTimeoutMillis(): Long = Policy.CONNECT_TIMEOUT_MS

    override fun onConnectionAttemptTimeout() {
        libre2Diag("connect-timeout", "")
        noteFailedAttempt()
        closeReason = "connect-timeout"
        endAttempt("connect-timeout")
    }

    @Synchronized
    override fun connectDevice(delayMillis: Long): Boolean {
        if (!ownsConnection() || recovering) return false
        val now = SystemClock.elapsedRealtime()
        mBluetoothGatt?.let { gatt ->
            // The connection, handshake and stream deadlines supervise startup until the first frame.
            if (profile.restartExisting(streamingGatt === gatt, disconnectingGatt != null, lastFrameAt, now))
                requestDisconnect(gatt, delayMillis)
            return true
        }
        if (hasPendingConnectionAttempt()) return true
        val nextDelay = profile.nextDelay(delayMillis, closedLinkAt, now)
        if (!super.connectDevice(nextDelay)) return false
        if (packetGapAt < 0L) packetGapAt = now
        attemptStartedAt = now
        packets = 0
        attempt++
        firstReadingPending = true
        lastCompleted = "connect-queued"
        lastResult = "none"
        lastConnectionParams = "none"
        loginSubmission = "none"
        loginCompletion = "none"
        libre2Diag("connect-queued", "requestedMs=$delayMillis delayMs=$nextDelay")
        return true
    }

    @Synchronized
    override fun reconnect(now: Long): Boolean {
        val staleBefore = now - showtime + 20L
        if (hasLocallyConnectedGatt() && charcha[0] >= staleBefore) return true
        if (charcha[1] >= staleBefore || connectTime >= now - 60_000L) return true
        noteLossOfSignal(now)
        return connectDevice(0L)
    }

    @Synchronized
    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
        if (gatt !== mBluetoothGatt || recovering) return
        if (!ownsConnection()) {
            close()
            return
        }
        if (disconnectingGatt != null && newState != BluetoothProfile.STATE_DISCONNECTED) return
        if (!acceptConnectionAttemptCallback(gatt, newState)) return
        noteFirstGattCallback("onConnectionStateChange", gatt)
        releaseRecoveryWakeLock()
        libre2Diag("gatt-state", "status=$status state=$newState")
        val now = System.currentTimeMillis()
        if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
            if (linkStartedAt >= 0L) return
            super.onConnectionStateChange(gatt, status, newState)
            linkStartedAt = SystemClock.elapsedRealtime()
            constatchange[0] = now
            setConStatus(status)
            lastCompleted = "connected"
            streamDeadline.arm(gatt, Policy.STREAM_SILENCE_MS)
            try {
                val queued = discoverLibreServices(gatt)
                reportGen1Step(null, "discovery-request-$queued")
                if (!queued) fail(gatt, "discovery-not-queued")
            } catch (error: RuntimeException) {
                Log.stack(TAG, "service discovery failed", error)
                fail(gatt, "discovery-exception")
            }
            return
        }
        if (newState != BluetoothProfile.STATE_DISCONNECTED && status == BluetoothGatt.GATT_SUCCESS) return
        constatchange[1] = now
        if (status != BluetoothGatt.GATT_SUCCESS && !(status == 22 && disconnectingGatt === gatt)) {
            val requestedBy = if (disconnectingGatt === gatt) disconnectReason else "none"
            BleErrorHistory.record(SerialNumber,
                "Status=$status phase=$phase profile=${profile.name} attempt=$linkId/$attempt " +
                    "lastStep=$lastCompleted loginSubmit=$loginSubmission loginCallback=$loginCompletion " +
                    "disconnectRequest=$requestedBy", now)
        }
        if (constatstatusstr != "Loss of signal") {
            val wasUp = linkStartedAt >= 0L
            if (status != BluetoothGatt.GATT_SUCCESS) {
                setConStatus(status, false)
            } else if (wasUp && disconnectingGatt == null) {
                recordEstablishedLinkDrop(0)
            }
        }
        if (newState == BluetoothProfile.STATE_DISCONNECTED) {
            super.onConnectionStateChange(gatt, status, newState)
            if (Policy.shouldResetRadio(status, subscriptionQueued)) {
                Natives.resetGen1Bluetooth(dataptr)
            }
            endAttempt("status=$status")
            retryAfterDisconnect(gatt, "gatt-status-$status", profile.disconnectedDelay(retryDelayMs))
        } else {
            requestDisconnect(gatt, 0L, "gatt-status-$status")
        }
    }

    private fun requestDisconnect(gatt: BluetoothGatt, delayMillis: Long, reason: String = "reconnect-requested") {
        if (gatt !== mBluetoothGatt) return
        retryDelayMs = delayMillis
        if (disconnectingGatt === gatt) return
        disconnectingGatt = gatt
        disconnectReason = reason
        libre2Diag("disconnect-requested", "reason=$reason phase=$phase")
        loginRetryDeadline.cancel()
        retryLoginWrite = null
        handshakeDeadline.cancel()
        streamDeadline.cancel()
        disconnectDeadline.arm(gatt, Policy.DISCONNECT_TIMEOUT_MS)
        try {
            super.disconnect()
        } catch (error: RuntimeException) {
            Log.stack(TAG, "disconnect failed", error)
            retryAfterDisconnect(gatt, "disconnect-exception")
        }
    }

    private fun retryAfterDisconnect(gatt: BluetoothGatt, reason: String, delay: Long = retryDelayMs) {
        if (gatt !== mBluetoothGatt) return
        endAttempt(reason)
        noteFailedAttempt()
        closeTransport(reason)
        val queued = connectDevice(delay)
        libre2Diag("retry-after-close", "trigger=$reason requestedMs=$delay queued=$queued")
    }

    private fun noteFailedAttempt() {
        if (Policy.countFailedAttempt(packets, ownsConnection(), Applic.isWearable, packetGapAt)) failures++
    }

    private fun streamSilent(gatt: BluetoothGatt) {
        if (!acceptGattCallback(gatt)) return
        libre2Diag("stream-silence", "timeoutMs=$Policy.STREAM_SILENCE_MS")
        // As in 1.4.0, only a silent connected session arms the one-off hard reset.
        // Failed connection attempts alone never arm it or move its deadline.
        if (profile.escalatesSilentLink && Policy.mayArmEscalation(Applic.isWearable, softRecoveryTried, hardRecoveryUsed)) {
            softRecoveryTried = true
            escalationDeadline.arm(Any(), Policy.STREAM_SILENCE_MS)
        }
        noteLossOfSignal(System.currentTimeMillis())
        requestDisconnect(gatt, 0L, "stream-silence")
    }

    private fun hardRecover() {
        if (Applic.isWearable || !ownsConnection() || recovering || hardRecoveryUsed) return
        hardRecoveryUsed = true
        recovering = true
        libre2Diag("hard-recovery", "reason=soft-recovery-no-complete-packet delayMs=${Policy.HARD_RECOVERY_DELAY_MS}")
        recoveryWakeLock = acquireWakeLock("Libre2Recovery", 15_000L)
        try {
            endAttempt("hard-recovery")
            try {
                super.disconnect()
            } finally {
                closeTransport("hard-recovery")
            }
            Natives.resetGen1Bluetooth(dataptr)
        } catch (error: RuntimeException) {
            Log.stack(TAG, "recovery failed", error)
        } finally {
            recoveryDeadline.arm(Any(), Policy.HARD_RECOVERY_DELAY_MS)
        }
    }

    private fun releaseRecoveryWakeLock() {
        Applic.releasewakelock(recoveryWakeLock)
        recoveryWakeLock = null
    }

    private fun cancelRecovery() {
        escalationDeadline.cancel()
        recoveryDeadline.cancel()
        softRecoveryTried = false
        recovering = false
        failures = 0
        packetGapAt = -1L
        releaseRecoveryWakeLock()
    }

    private fun endAttempt(reason: String) {
        if (attemptStartedAt < 0L) return
        val operationMs = when (phase) {
            Phase.DISCOVERING, Phase.LOGIN, Phase.SUBSCRIBING -> operationElapsedMs()
            Phase.IDLE, Phase.STREAMING -> -1L
        }
        val requestedDisconnect = if (disconnectingGatt != null) disconnectReason else "none"
        libre2Diag(
            "attempt-summary",
            "end=$reason lastCompleted=$lastCompleted lastGattResult=$lastResult phase=$phase " +
                "operationMs=$operationMs loginSubmit=$loginSubmission loginCallback=$loginCompletion disconnectRequest=$requestedDisconnect lastParams=$lastConnectionParams",
        )
        attemptStartedAt = -1L
    }

    private fun libre2Diag(stage: String, detail: String, gatt: BluetoothGatt? = mBluetoothGatt) {
        if (!Log.doLog && stage != "hard-recovery") return
        val now = SystemClock.elapsedRealtime()
        fun age(timestamp: Long) = if (timestamp < 0L) -1L else now - timestamp
        val gattId = gatt?.let { System.identityHashCode(it).toUInt().toString(16) } ?: "none"
        Log.i(TAG, "${LogPrivacy.sensorAlias(SerialNumber)} LIBRE2_DIAG link=$linkId attempt=$attempt gatt=$gattId " +
            "gen=1 driver=kotlin-gen1 profile=${profile.name} stage=$stage packets=$packets linkAgeMs=${age(linkStartedAt)} " +
            "packetAgeMs=${age(lastFrameAt)} attemptAgeMs=${age(attemptStartedAt)} " +
            "gapMs=${age(packetGapAt)} failedAttempts=$failures softRecovery=$softRecoveryTried " +
            "hardRecoveryUsed=$hardRecoveryUsed $detail")
    }

    private fun operationElapsedMs(): Long = SystemClock.elapsedRealtime() - operationStartedAt

    private fun reportGen1Step(step: String?, result: String, operationMs: Long? = null) {
        if (step != null) lastCompleted = step
        lastResult = result
        val timing = operationMs?.let { " operationMs=$it" }.orEmpty()
        libre2Diag("gen1-operation", "result=$result$timing")
    }

    private fun acquireWakeLock(name: String, timeout: Long): PowerManager.WakeLock? =
        runCatching {
            val power = Applic.app.getSystemService(Context.POWER_SERVICE) as PowerManager
            power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Juggluco::$name").apply {
                setReferenceCounted(false)
                acquire(timeout)
            }
        }.getOrNull()

    private val checkpoints = Libre2Gen1CheckpointSchedule()

    private data class Temperature(val celsius: Float, val elapsedMs: Long)
    @Volatile private var temperature: Temperature? = null

    fun currentTemperatureCelsius(): Float? = temperature?.takeIf {
        SystemClock.elapsedRealtime() - it.elapsedMs in 0L until 330_000L
    }?.celsius

    private fun processFrame(gatt: BluetoothGatt, frameSize: Int, frame: Libre2Gen1BleFrame) {
        lastFrameAt = SystemClock.elapsedRealtime()
        packetGapAt = lastFrameAt
        packets++
        if (packets == 1) libre2Diag("first-complete-frame", "source=ble")
        softRecoveryTried = false
        hardRecoveryUsed = false
        failures = 0
        escalationDeadline.cancel()
        streamDeadline.arm(gatt, Policy.STREAM_SILENCE_MS)
        clearLossOfSignalState()
        lastCompleted = "frame-decoded"
        val now = System.currentTimeMillis()
        val lock = if (Natives.hasRootcheck()) acquireWakeLock("Libre2Frame", Applic.GLUCOSE_WAKELOCK_TIMEOUT_MS) else null
        try {
            val result = frame.persist(dataptr, if (firstReadingPending) frameStats else null, checkpoints, lastFrameAt)
            if (result != 1L) {
                temperature = if (result == 0L) null else frame.temperatureCelsius?.let { Temperature(it, lastFrameAt) }
            }
            if (firstReadingPending) historyRows += frameStats[1]
            val outcome = when (result) {
                0L -> "no-result"
                1L -> "duplicate"
                else -> {
                    lastCompleted = "live-reading"
                    checkpoints.onReadingAccepted(lastFrameAt)
                    if (firstReadingPending) {
                        firstReadingPending = false
                        // Keep connection parameter changes out of service discovery and login.
                        runCatching { setpriority(gatt) }
                            .onFailure { Log.stack(TAG, "connection priority request failed", it) }
                        val prior = frameStats[0] * 1_000L
                        val gap = if (prior in 1L..now) now - prior else -1L
                        val processAge = SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()
                        libre2Diag("first-live-reading", "readingGapMs=$gap sinceProcessStartMs=$processAge historyRowsSaved=$historyRows")
                        historyRows = 0L
                    }
                    "handled"
                }
            }
            libre2Diag("ble-frame", "bytes=$frameSize outcome=$outcome")
            if (result != 1L) handleGlucoseResult(result, now)
        } finally {
            Applic.releasewakelock(lock)
        }
    }

    private val linkId = nextLinkId.incrementAndGet()

    private fun discoverLibreServices(gatt: BluetoothGatt): Boolean {
        clearSession()
        phase = Phase.DISCOVERING
        operationStartedAt = SystemClock.elapsedRealtime()
        val queued = gatt.discoverServices()
        if (queued) handshakeDeadline.arm(gatt, Policy.HANDSHAKE_TIMEOUT_MS)
        return queued
    }

    @Synchronized
    override fun onConnectionParamsUpdated(gatt: BluetoothGatt, interval: Int, latency: Int, timeout: Int, status: Int) {
        if (!Log.doLog || gatt !== mBluetoothGatt) return
        lastConnectionParams = "$interval/$latency/$timeout/$status"
        libre2Diag(
            "connection-params",
            "interval1250us=$interval latency=$latency timeout10ms=$timeout status=$status phase=$phase",
            gatt,
        )
    }

    @Synchronized
    override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
        val accepted = acceptGattCallback(gatt) && phase == Phase.DISCOVERING
        if (Log.doLog) {
            val current = gatt === mBluetoothGatt
            val elapsed = if (current && phase == Phase.DISCOVERING) operationElapsedMs() else -1L
            libre2Diag(
                "service-discovery-callback",
                "status=$status accepted=$accepted currentGatt=$current phase=$phase operationMs=$elapsed",
                gatt,
            )
        }
        if (!accepted) return
        if (status != BluetoothGatt.GATT_SUCCESS) {
            fail(gatt, "service-discovery-$status", status, operationElapsedMs())
            return
        }
        reportGen1Step("services-discovered", "service-discovery-$status", operationElapsedMs())
        val service = gatt.getService(getService())
        val login = service?.getCharacteristic(mCharacteristicUUID_BLELogin)
        rawCharacteristic = service?.getCharacteristic(mCharacteristicUUID_CompositeRawData)
        if (login == null || rawCharacteristic == null) {
            fail(gatt, "characteristics-unavailable")
            return
        }
        val uid = ByteArray(8)
        val unlock = Natives.reserveLibre2Gen1Unlock(dataptr, uid, Libre2Gen1Login::class.java)
        if (unlock == null) {
            fail(gatt, "unlock-unavailable")
            return
        }
        frameUid = uid
        phase = Phase.LOGIN
        writeLogin(gatt, login, unlock, retryCount = 0)
    }

    private fun writeLogin(gatt: BluetoothGatt, login: BluetoothGattCharacteristic, unlock: ByteArray, retryCount: Int) {
        operationStartedAt = SystemClock.elapsedRealtime()
        val result = gatt.writeCharacteristic(login, unlock, login.writeType)
        loginSubmission = result.toString()
        reportGen1Step(null, "login-write-$result")
        when {
            result == BluetoothStatusCodes.SUCCESS -> Unit
            result == BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY && Policy.retryBusyWrite(retryCount) -> {
                val retry = retryCount + 1
                libre2Diag("login-write-retry", "reason=gatt-busy retry=$retry")
                // The busy submission was rejected. Reuse this attempt's reserved unlock bytes.
                retryLoginWrite = { writeLogin(gatt, login, unlock, retry) }
                loginRetryDeadline.arm(gatt, Policy.LOGIN_BUSY_RETRY_MS)
            }
            else -> fail(gatt, "login-write-$result")
        }
    }

    @Synchronized
    override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
        if (!acceptGattCallback(gatt) || phase != Phase.LOGIN || characteristic.uuid != mCharacteristicUUID_BLELogin) return
        loginCompletion = status.toString()
        if (status != BluetoothGatt.GATT_SUCCESS) {
            fail(gatt, "characteristic-write-$status", status, operationElapsedMs())
            return
        }
        reportGen1Step("characteristic-written", "characteristic-write-$status", operationElapsedMs())
        val raw = rawCharacteristic ?: return
        val descriptor = raw.getDescriptor(mCharacteristicConfigDescriptor)
        if (descriptor == null || !gatt.setCharacteristicNotification(raw, true)) {
            fail(gatt, "notification-unavailable")
            return
        }
        phase = Phase.SUBSCRIBING
        operationStartedAt = SystemClock.elapsedRealtime()
        val result = gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        reportGen1Step(null, "stream-subscribe-$result")
        if (result != BluetoothStatusCodes.SUCCESS) {
            fail(gatt, "stream-subscribe-$result")
            return
        }
        subscriptionQueued = true
        wrotepass[0] = System.currentTimeMillis()
    }

    @Synchronized
    override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
        if (!acceptGattCallback(gatt) || phase != Phase.SUBSCRIBING ||
            descriptor.uuid != mCharacteristicConfigDescriptor ||
            descriptor.characteristic.uuid != mCharacteristicUUID_CompositeRawData
        ) return
        if (status != BluetoothGatt.GATT_SUCCESS) {
            fail(gatt, "descriptor-write-$status", status, operationElapsedMs())
            return
        }
        phase = Phase.STREAMING
        handshakeDeadline.cancel()
        reportGen1Step("stream-subscribed", "descriptor-write-$status", operationElapsedMs())
    }

    @Synchronized
    override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
        if (!acceptGattCallback(gatt) || characteristic.uuid != mCharacteristicUUID_CompositeRawData ||
            (phase != Phase.SUBSCRIBING && phase != Phase.STREAMING)
        ) return
        libre2Diag("stream-fragment", "bytes=${value.size}")
        val frame = frames.append(value) ?: return
        val uid = frameUid ?: return
        val decoded = Libre2Gen1BleFrame.decode(uid, frame)
        if (decoded == null) {
            libre2Diag("ble-frame", "bytes=${frame.size} outcome=kotlin-checksum-failed")
            return
        }
        subscriptionQueued = false
        // A checksum-valid notification proves that the sensor has started streaming,
        // even if Android never delivers the CCCD callback for this link.
        if (phase == Phase.SUBSCRIBING) {
            phase = Phase.STREAMING
            handshakeDeadline.cancel()
            reportGen1Step("stream-subscribed", "valid-notification-before-descriptor", operationElapsedMs())
        }
        streamingGatt = gatt
        processFrame(gatt, frame.size, decoded)
    }

    override fun isRssiLinkConnected(gatt: BluetoothGatt): Boolean =
        streamingGatt === gatt && super.isRssiLinkConnected(gatt)

    override fun onClosingGattTransport() {
        temperature = null
        val reason = closeReason ?: "transport-close-requested"
        closeReason = null
        libre2Diag("transport-close", "reason=$reason")
        endAttempt(reason)
        if (linkStartedAt >= 0L) closedLinkAt = SystemClock.elapsedRealtime()
        linkStartedAt = -1L
        disconnectingGatt = null
        retryDelayMs = 0L
        disconnectDeadline.cancel()
        streamDeadline.cancel()
        readrssi = 9999
        clearSession()
    }

    @Synchronized
    override fun disconnect() {
        cancelRecovery()
        val gatt = mBluetoothGatt
        if (gatt == null) super.disconnect() else requestDisconnect(gatt, 0L, "disconnect-requested")
    }

    @Synchronized
    override fun setPause(pause: Boolean) = applyPause(pause, "unspecified")

    @Synchronized
    override fun setPause(pause: Boolean, reason: LifecycleReason) =
        applyPause(pause, reason.logName())

    private fun applyPause(pause: Boolean, reason: String) {
        val changed = stop != pause
        super.setPause(pause)
        if (changed) libre2Diag(if (pause) "pause" else "resume", "reason=$reason")
        if (pause) {
            cancelRecovery()
            endAttempt("paused reason=$reason")
            closeTransport(reason)
        }
    }

    private fun closeTransport(reason: String) {
        closeReason = reason
        try {
            closeGattTransport()
        } finally {
            closeReason = null
        }
    }

    @Synchronized
    override fun close() {
        cancelRecovery()
        val reason = closeReason ?: "driver-close-requested"
        endAttempt(reason)
        closeTransport(reason)
    }

    @Synchronized
    override fun free() = freeDriver("driver-freed")

    @Synchronized
    override fun free(reason: LifecycleReason) = freeDriver(reason.logName())

    private fun freeDriver(reason: String) {
        libre2Diag("driver-free", "reason=$reason")
        closeReason = reason
        try {
            super.free()
            LossOfSensorAlarm.cancelalarm()
        } finally {
            closeReason = null
        }
    }

    private fun LifecycleReason.logName(): String = name.lowercase(java.util.Locale.ROOT).replace('_', '-')

    override fun getService(): UUID = SERVICE

    override fun matchDeviceName(deviceName: String?, address: String?): Boolean =
        deviceName?.startsWith("ABBOTT") == true && deviceName.substring(6) == SerialNumber

    private fun clearSession() {
        loginRetryDeadline.cancel()
        retryLoginWrite = null
        handshakeDeadline.cancel()
        phase = Phase.IDLE
        subscriptionQueued = false
        streamingGatt = null
        rawCharacteristic = null
        frameUid = null
        frames.reset()
    }

    private fun fail(
        gatt: BluetoothGatt,
        result: String,
        status: Int? = null,
        operationMs: Long? = null,
    ) {
        handshakeDeadline.cancel()
        handshake = result
        wrotepass[1] = System.currentTimeMillis()
        reportGen1Step(null, result, operationMs)
        status?.let { setConStatus(it, false) }
        requestDisconnect(gatt, 0L, result)
    }

    private companion object {
        const val TAG = "Libre2GattCallback"
        val SERVICE: UUID = UUID.fromString("0000fde3-0000-1000-8000-00805f9b34fb")
        val nextLinkId = AtomicInteger()
    }
}

