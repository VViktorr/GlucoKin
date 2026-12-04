/*      This file is part of Juggluco, an Android app to receive and display         */
/*      glucose values from Freestyle Libre 2 and 3 sensors.                         */
/*                                                                                   */
/*      Copyright (C) 2021 Jaap Korthals Altes <jaapkorthalsaltes@gmail.com>         */
/*                                                                                   */
/*      Juggluco is free software: you can redistribute it and/or modify             */
/*      it under the terms of the GNU General Public License as published            */
/*      by the Free Software Foundation, either version 3 of the License, or         */
/*      (at your option) any later version.                                          */
/*                                                                                   */
/*      Juggluco is distributed in the hope that it will be useful, but              */
/*      WITHOUT ANY WARRANTY; without even the implied warranty of                   */
/*      MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.                         */
/*      See the GNU General Public License for more details.                         */
/*                                                                                   */
/*      You should have received a copy of the GNU General Public License            */
/*      along with Juggluco. If not, see <https://www.gnu.org/licenses/>.            */
/*                                                                                   */
/*      Fri Jan 27 15:31:05 CET 2023                                                 */


package tk.glucodata

import android.nfc.Tag
import android.nfc.tech.NfcV
import android.os.Build
import android.os.SystemClock
import java.io.IOException
import tk.glucodata.drivers.libre2.Libre2Gen1Checkpoint
import tk.glucodata.drivers.libre2.Libre2Gen1Crypto
import tk.glucodata.drivers.libre2.Libre2Gen1FramReader
import tk.glucodata.drivers.libre2.Libre2Gen1RecordLifecycle
import tk.glucodata.drivers.libre2.Libre2Gen1RawHistoryFile
import tk.glucodata.drivers.libre2.Libre2Gen1ScanInput
import tk.glucodata.drivers.libre2.Libre2WearEstimates

internal object Libre2Gen1Nfc {
    private const val TAG = "Libre2Gen1Nfc"
    private const val SCAN = "NFC_GEN1_SCAN"
    private const val ENABLE = "NFC_GEN1_ENABLE"
    private const val COMMAND_ATTEMPTS = 10

    private var pendingActivationUid: ByteArray? = null

    @JvmStatic
    fun activateAndEnableStreaming(tag: Tag, info: ByteArray, uid: ByteArray): Boolean {
        val probe = byteArrayOf(38, 1, 0)
        return LibreNfcVTransport.command(tag, probe, COMMAND_ATTEMPTS) != null &&
            activate(tag, uid) && enableStreaming(tag, info)
    }

    private fun activate(tag: Tag, uid: ByteArray): Boolean {
        val startedAt = SystemClock.elapsedRealtime()
        val payload = if (uid.size == 8) Libre2Gen1Crypto.activationPayload(uid) else null
        val activated = payload != null && signedCommand(tag, payload) != null
        logStage(ENABLE, "activate", if (activated) "accepted" else "failed", startedAt)
        return activated
    }

    @JvmStatic
    fun enableStreaming(tag: Tag, info: ByteArray): Boolean {
        val startedAt = SystemClock.elapsedRealtime()
        val uid = tag.id
        if (uid.size != 8 || info.size != 6) {
            logStage(ENABLE, "reserve", "invalid-tag", startedAt)
            return false
        }
        val result = Libre2Gen1RecordLifecycle.enableStreaming(
            uid, info,
            timestamp = { System.currentTimeMillis() / 1000 },
            prepare = { serial, enabledAt, wearMinutes, create ->
                Natives.writeLibre2Gen1StreamingRecord(
                    uid, info, enabledAt, serial, wearMinutes, create, Libre2Gen1Checkpoint::class.java,
                )
            },
            exchange = { signedCommand(tag, it) },
            finish = { serial, enabledAt, enabled, address ->
                Natives.finishLibre2Gen1StreamingRecord(serial, enabledAt, enabled, address, Libre2Gen1Checkpoint::class.java)
            },
            rollback = { serial, enabledAt ->
                Natives.rollbackLibre2Gen1StreamingRecord(serial, enabledAt, Libre2Gen1Checkpoint::class.java)
            },
            storeAddress = { Build.VERSION.SDK_INT >= 26 || !Applic.mayscan() },
        )
        val (stage, outcome) = when (result) {
            Libre2Gen1RecordLifecycle.StreamingResult.UNSUPPORTED -> "reserve" to "invalid-tag"
            Libre2Gen1RecordLifecycle.StreamingResult.RECORD_UNAVAILABLE -> "reserve" to "unavailable"
            Libre2Gen1RecordLifecycle.StreamingResult.COMMAND_FAILED -> "command" to "failed"
            Libre2Gen1RecordLifecycle.StreamingResult.RECORD_NOT_SAVED -> "record" to "not-saved"
            Libre2Gen1RecordLifecycle.StreamingResult.ENABLED -> "command" to "accepted"
        }
        logStage(ENABLE, stage, outcome, startedAt) { sensorDetails(uid, info) }
        return result == Libre2Gen1RecordLifecycle.StreamingResult.ENABLED
    }

    @JvmStatic
    fun readFram(tag: Tag): ByteArray? {
        val startedAt = SystemClock.elapsedRealtime()
        val nfc = NfcV.get(tag)
        if (nfc == null) {
            logStage(SCAN, "connect", "no-nfcv", startedAt)
            return null
        }
        return try {
            nfc.connect()
            readFram(nfc)
        } catch (error: IOException) {
            Log.stack(TAG, error)
            logStage(SCAN, "connect", "io-error", startedAt)
            null
        } finally {
            LibreNfcVTransport.close(nfc)
        }
    }

    @JvmStatic
    fun readFram(nfc: NfcV): ByteArray? {
        val startedAt = SystemClock.elapsedRealtime()
        return when (val result = Libre2Gen1FramReader.read { LibreNfcVTransport.transceive(nfc, it) }) {
            is Libre2Gen1FramReader.Result.Complete -> {
                logStage(SCAN, "read-fram", "complete", startedAt)
                result.bytes
            }
            is Libre2Gen1FramReader.Result.Failed -> {
                logStage(SCAN, "read-fram", result.reason, startedAt) {
                    " block=${result.block} count=${result.count}"
                }
                null
            }
        }
    }

    @JvmStatic
    fun processScan(uid: ByteArray, info: ByteArray, fram: ByteArray, scanStartedAt: Long): Int {
        val scannedAt = System.currentTimeMillis()
        val input = Libre2Gen1ScanInput.prepare(uid, info, fram)
        val sample = input.wearSample(scannedAt)
        val nativeStartedAt = SystemClock.elapsedRealtime()
        val result = Natives.nfcdataGen1(uid, info, fram, input.decoded, input.records, input.divisors,
            input.processor, Libre2Gen1Checkpoint, Libre2Gen1RawHistoryFile, Libre2Gen1Checkpoint::class.java)
        if (sample != null) {
            val serial = Libre2Gen1RecordLifecycle.shortSensorSerial(uid, info)
            if (serial != null) {
                Libre2WearEstimates.recordScan(Applic.app, serial, sample)
                val records = input.records
                if (records != null && records[253].toInt() == 1) {
                    val reading = Libre2Gen1ScanReading.accept(serial, records, scannedAt, result and 0xffff)
                    if (reading != null) {
                        val main = SensorIdentity.resolveMainSensor()
                        if (main != null && SensorIdentity.matches(serial, main) &&
                            CurrentGlucoseSource.getFresh(Notify.glucosetimeout, main)?.source == Libre2Gen1ScanReading.SOURCE
                        ) {
                            // Only the visual loss status ends. The BLE driver's watchdog keeps running.
                            Notify.clearSignalLoss()
                        }
                        UiRefreshBus.requestDataRefresh()
                        WearSync2.pushScanReading(serial, reading)
                    }
                }
            }
        }
        logStage(SCAN, "native-scan", if ((result and 0xffff) != 0) "reading" else "no-reading", scanStartedAt) {
            val status = result ushr 16
            val nativeMs = SystemClock.elapsedRealtime() - nativeStartedAt
            "${sensorDetails(uid, info)} decoded=${input.decoded != null} nativeStatus=${status and 0xff}" +
                " nativeMs=$nativeMs restartBle=${(status and ScanNfcV.RESTART_BLE_FLAG) != 0}"
        }
        return result
    }

    @JvmStatic
    fun handleScanResult(uid: ByteArray, serial: String?, status: Int, glucose: Int): Int {
        val followUp = Libre2Gen1RecordLifecycle.planScanFollowUp(status, glucose)
        val scanStatus = followUp.status
        if (followUp.restartBle) {
            requestBleReset(serial, "state-rebuilt")
        }
        if (followUp.syncHistory) {
            HistorySyncAccess.mergeFullSyncForSensor(serial)
        }
        if (shouldResetAfterActivation(uid, scanStatus, glucose)) {
            requestBleReset(serial, "activation-rescan")
            clearPendingActivation()
        }
        return scanStatus
    }

    @JvmStatic
    fun rememberActivation(uid: ByteArray) {
        pendingActivationUid = uid.copyOf()
    }

    @JvmStatic
    fun shouldResetAfterActivation(uid: ByteArray, status: Int, glucose: Int): Boolean {
        val pending = pendingActivationUid
        return pending?.contentEquals(uid) == true &&
            Libre2Gen1RecordLifecycle.shouldResetAfterActivation(
                pending, uid, status, glucose, Applic.app.canusebluetooth())
    }

    @JvmStatic
    fun clearPendingActivation() {
        pendingActivationUid = null
    }

    @JvmStatic
    fun handleStreamingStatus(tag: Tag, info: ByteArray, serial: String?, status: Int): Int {
        val followUp = Libre2Gen1RecordLifecycle.planStreamingFollowUp(status)
        when (followUp.action) {
            Libre2Gen1RecordLifecycle.StreamingAction.ENABLE -> enableStreamingAfterScan(tag, info, serial)
            Libre2Gen1RecordLifecycle.StreamingAction.RESET_BLE -> requestBleReset(serial, "streaming-already-enabled")
            Libre2Gen1RecordLifecycle.StreamingAction.NONE -> Unit
        }
        return followUp.status
    }

    private fun enableStreamingAfterScan(tag: Tag, info: ByteArray, serial: String?) {
        if (!Natives.streamingAllowed()) {
            if (Log.doLog) Log.d(TAG, "Streaming disabled in settings")
            return
        }
        if (!enableStreaming(tag, info)) {
            if (Log.doLog) Log.d(TAG, "Enable streaming failed")
            return
        }
        requestBleReset(serial, "streaming-enabled")
    }

    private fun requestBleReset(serial: String?, reason: String) {
        val permissionNeeded = SensorBluetooth.resetDevice(serial)
        if (permissionNeeded) ScanNfcV.requestBluetoothPermissionAfterScan()
        if (Log.doLog) {
            val alias = LogPrivacy.sensorAlias(serial)
            Log.i(TAG, "$ENABLE stage=ble-reset-requested sensor=$alias reason=$reason permissionNeeded=$permissionNeeded")
        }
    }

    private fun sensorDetails(uid: ByteArray, info: ByteArray): String {
        val serial = Libre2Gen1RecordLifecycle.shortSensorSerial(uid, info) ?: return ""
        val alias = LogPrivacy.sensorAlias(serial)
        return " sensor=$alias"
    }

    private inline fun logStage(
        event: String, stage: String, outcome: String, startedAt: Long,
        details: () -> String = { "" },
    ) {
        if (!Log.doLog) return
        val elapsed = SystemClock.elapsedRealtime() - startedAt
        Log.i(TAG, "$event stage=$stage outcome=$outcome elapsedMs=$elapsed${details()}")
    }

    private fun signedCommand(tag: Tag, payload: ByteArray): ByteArray? {
        val command = byteArrayOf(2, 0xA1.toByte(), 7) + payload
        val response = LibreNfcVTransport.command(tag, command, COMMAND_ATTEMPTS) ?: return null
        return response.copyOfRange(1, response.size)
    }
}
