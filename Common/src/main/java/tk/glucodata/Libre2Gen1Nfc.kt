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
import tk.glucodata.drivers.libre2.Libre2Gen1RecordLifecycle
import tk.glucodata.drivers.libre2.Libre2Gen1RawHistoryFile
import tk.glucodata.drivers.libre2.Libre2Gen1Samples
import tk.glucodata.drivers.libre2.Libre2WearEstimates
import tk.glucodata.drivers.libre2.Libre2WearSample

internal object Libre2Gen1Nfc {
    private const val TAG = "Libre2Gen1Nfc"
    private const val SCAN = "NFC_GEN1_SCAN"
    private const val ENABLE = "NFC_GEN1_ENABLE"
    private const val COMMAND_ATTEMPTS = 10
    private const val BLOCK_SIZE = 8
    private const val MAX_BLOCKS_PER_READ = 3
    private const val FRAM_SIZE = Libre2Gen1Crypto.FRAM_SIZE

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
        val recordName = Libre2Gen1RecordLifecycle.sensorSerial(uid, info) ?: return false
        val enabledAt = System.currentTimeMillis() / 1000
        val prepared = Libre2Gen1RecordLifecycle.prepareStreaming(uid, info, enabledAt) { serial, wearMinutes, create ->
            Natives.writeLibre2Gen1StreamingRecord(uid, info, enabledAt, serial, wearMinutes, create, Libre2Gen1Checkpoint.bluetoothBackupWriter)
        }
        if (!prepared) {
            Natives.finishLibre2Gen1StreamingRecord(recordName, enabledAt, false, null)
            logStage(ENABLE, "reserve", "unavailable", startedAt) { sensorDetails(uid, info) }
            return false
        }

        val protocolTime = Libre2Gen1Crypto.protocolSeconds(enabledAt)
        val payload = Libre2Gen1Crypto.enableStreamingPayload(uid, info, protocolTime)
        val address = payload?.let { signedCommand(tag, it) }
        if (address == null) {
            Natives.rollbackLibre2Gen1StreamingRecord(recordName, enabledAt, Libre2Gen1Checkpoint.bluetoothBackupReader)
            logStage(ENABLE, "command", "failed", startedAt) {
                "${sensorDetails(uid, info)} rollbackRequested=true"
            }
            return false
        }

        val savedAddress = if (Build.VERSION.SDK_INT < 26 && Applic.mayscan()) null else Libre2Gen1RecordLifecycle.bluetoothAddress(address)
        if (!Natives.finishLibre2Gen1StreamingRecord(recordName, enabledAt, true, savedAddress)) {
            logStage(ENABLE, "record", "not-saved", startedAt) { sensorDetails(uid, info) }
            return false
        }
        logStage(ENABLE, "command", "accepted", startedAt) { sensorDetails(uid, info) }
        return true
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
        val fram = ByteArray(FRAM_SIZE)
        val blockCount = FRAM_SIZE / BLOCK_SIZE
        var block = 0
        while (block < blockCount) {
            val count = minOf(MAX_BLOCKS_PER_READ, blockCount - block)
            val command = byteArrayOf(2, 0x23, block.toByte(), (count - 1).toByte())
            val response = LibreNfcVTransport.transceive(nfc, command)
            val size = count * BLOCK_SIZE
            if (response == null || response.size < size + 1) {
                val result = if (response == null) "no-valid-response" else "short-response"
                logStage(SCAN, "read-fram", result, startedAt) { " block=$block count=$count" }
                return null
            }
            response.copyInto(fram, block * BLOCK_SIZE, startIndex = 1, endIndex = size + 1)
            block += count
        }
        logStage(SCAN, "read-fram", "complete", startedAt)
        return fram
    }

    @JvmStatic
    fun processScan(uid: ByteArray, info: ByteArray, fram: ByteArray, scanStartedAt: Long): Int {
        val scannedAt = System.currentTimeMillis()
        val decoded = Libre2Gen1Crypto.decryptFram(uid, info, fram)
        val sample = decoded?.let { Libre2WearSample.fromFram(it, scannedAt) }
        val nativeStartedAt = SystemClock.elapsedRealtime()
        val records = decoded?.let(Libre2Gen1Samples::prepareFram)
        val divisors = records?.let(Libre2Gen1Samples::factoryDivisors)
        val processor = if (records != null && divisors != null) Libre2Gen1Samples.nfcProcessor(records, divisors) else null
        val result = Natives.nfcdataGen1(uid, info, fram, decoded, records, divisors, processor, Libre2Gen1Checkpoint, Libre2Gen1RawHistoryFile)
        if (sample != null) {
            val serial = Libre2Gen1RecordLifecycle.shortSensorSerial(uid, info)
            if (serial != null) Libre2WearEstimates.recordScan(Applic.app, serial, sample)
        }
        logStage(SCAN, "native-scan", if ((result and 0xffff) != 0) "reading" else "no-reading", scanStartedAt) {
            val status = result ushr 16
            val nativeMs = SystemClock.elapsedRealtime() - nativeStartedAt
            "${sensorDetails(uid, info)} decoded=${decoded != null} nativeStatus=${status and 0xff}" +
                " nativeMs=$nativeMs restartBle=${(status and ScanNfcV.RESTART_BLE_FLAG) != 0}"
        }
        return result
    }

    @JvmStatic
    fun handleScanResult(uid: ByteArray, serial: String?, status: Int, glucose: Int): Int {
        val restartBle = (status and ScanNfcV.RESTART_BLE_FLAG) != 0
        val scanStatus = status and ScanNfcV.RESTART_BLE_FLAG.inv()
        if (restartBle) {
            requestBleReset(serial, "state-rebuilt")
        }
        if (ScanNfcV.shouldSyncDecodedHistory(scanStatus, glucose)) {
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
        pendingActivationUid = uid
    }

    @JvmStatic
    fun shouldResetAfterActivation(uid: ByteArray, status: Int, glucose: Int): Boolean {
        val resultCode = status and 0xff
        return pendingActivationUid?.contentEquals(uid) == true && Applic.app.canusebluetooth() &&
            (glucose != 0 || resultCode == 5 || resultCode == 7)
    }

    @JvmStatic
    fun clearPendingActivation() {
        pendingActivationUid = null
    }

    @JvmStatic
    fun handleStreamingStatus(tag: Tag, info: ByteArray, serial: String?, status: Int): Int =
        when (status and 0xff) {
            8 -> {
                enableStreamingAfterScan(tag, info, serial)
                0
            }
            9 -> {
                requestBleReset(serial, "streaming-already-enabled")
                0
            }
            0x85, 0x87 -> {
                enableStreamingAfterScan(tag, info, serial)
                status and 0x80.inv()
            }
            else -> status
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
