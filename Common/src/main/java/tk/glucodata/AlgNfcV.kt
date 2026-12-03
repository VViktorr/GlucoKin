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
import java.io.IOException

object AlgNfcV {
    private const val TAG = "AlgNfcV"

    private fun log(message: String) {
        if (Log.doLog) Log.d(TAG, message)
    }

    @JvmStatic
    fun goodnfc(data: ByteArray?): Boolean =
        data != null && data.isNotEmpty() && (data[0].toInt() and 1) == 0

    @JvmStatic
    fun nfctry(tag: Tag): Boolean {
        log("nfctry")
        return nfccmd(tag, byteArrayOf(38, 1, 0)) != null
    }

    @JvmStatic
    fun enableStreaming(tag: Tag, info: ByteArray): Boolean = enableStreaming(tag, info, false)

    private fun enableStreaming(tag: Tag, info: ByteArray, newSensor: Boolean): Boolean {
        val version = Gen2.getversion(info)
        if (version == 2) return Gen2.gen2enablestreaming(tag, info, newSensor)
        if (EUenableStreaming(tag, info, version == 0)) return true

        // Some regional variants report an unknown generation but need Gen2 NFC auth.
        if (version == 0) {
            if (Log.doLog) Log.i(TAG, "Unknown Libre generation, trying Gen2 BLE enable fallback")
            return Gen2.gen2enablestreaming(tag, info, newSensor)
        }
        return false
    }

    @JvmStatic
    fun EUenableStreaming(tag: Tag, info: ByteArray, unknownGeneration: Boolean): Boolean {
        if (!unknownGeneration && Gen2.getversion(info) == 1) {
            return Libre2Gen1Nfc.enableStreaming(tag, info)
        }
        val uid = tag.id
        val payload = Natives.bluetoothOnKey(uid, info)
        if (payload != null) {
            val address = enableStreaming2(tag, payload)
            if (address != null) {
                val storedAddress = if (Build.VERSION.SDK_INT < 26 && Applic.mayscan()) null else address
                Natives.enabledStreaming(uid, info, 1, storedAddress)
                return true
            }
            Natives.bluetoothback(uid, info)
            return false
        }

        // Keep unknown generations eligible for another BLE bootstrap attempt.
        if (!unknownGeneration) Natives.enabledStreaming(uid, info, 2, null)
        log("payload==null")
        return false
    }

    @JvmStatic
    fun enableStreaming2(tag: Tag, payload: ByteArray): ByteArray? =
        nfccmd(tag, byteArrayOf(2, -95, 7) + payload)

    @JvmStatic
    fun activate(tag: Tag, info: ByteArray, uid: ByteArray): Boolean {
        log("start activate")
        val version = Gen2.getversion(info)
        if (version == 1) return Libre2Gen1Nfc.activateAndEnableStreaming(tag, info, uid)
        if (!nfctry(tag)) return false

        if (version == 2) {
            if (Log.doLog) Log.i(TAG, "US libre 2")
            if (!Gen2.activate(tag)) return false
        } else {
            val activationCommand = Natives.activationcommand(info)
            log("command=" + activationCommand)
            val payload = Natives.activationpayload(uid, info, 0)
            if (Log.doLog) Log.i(TAG, "Non US libre 2")
            val command = byteArrayOf(2, activationCommand, 7) + payload
            log("activate cmd")
            if (nfccmd(tag, command) == null) {
                log("activation failed")
                return false
            }
        }
        val enabled = enableStreaming(tag, info, true)
        log(if (enabled) "Streaming enabled" else "Enable streaming failed")
        return enabled
    }

    @JvmStatic
    fun wholenfccmd(tag: Tag, cmd: ByteArray): ByteArray? = LibreNfcVTransport.command(tag, cmd, 10)

    private fun nfccmd(tag: Tag, cmd: ByteArray, attempts: Int = 10): ByteArray? {
        val response = LibreNfcVTransport.command(tag, cmd, attempts) ?: return null
        return response.copyOfRange(1, response.size)
    }

    @JvmStatic
    fun nfcinfotimes(tag: Tag, times: Int): ByteArray? {
        log("nfcinfotimes")
        return nfccmd(tag, byteArrayOf(2, -95, 7), times)
    }

    @JvmStatic
    fun nfcinfo(tag: Tag): ByteArray? {
        log("nfcinfo")
        return nfccmd(tag, byteArrayOf(2, -95, 7))
    }

    @JvmStatic
    fun issuenfc(nfc: NfcV, cmd: ByteArray): ByteArray? = LibreNfcVTransport.transceive(nfc, cmd)

    @JvmStatic
    fun readNfcTag(tag: Tag, uid: ByteArray, info: ByteArray): ByteArray? {
        if (Gen2.getversion(info) == 1) return Libre2Gen1Nfc.readFram(tag)
        log("readNfcTag")
        return try {
            val nfc = NfcV.get(tag)!!
            nfc.connect()
            val result = readpatchdata(nfc, uid, info)
            nfc.close()
            result
        } catch (error: IOException) {
            Log.stack(TAG, error)
            null
        }
    }

    @JvmStatic
    fun readpatchdata(nfc: NfcV, uid: ByteArray, info: ByteArray): ByteArray? =
        when (Gen2.getversion(info)) {
            1 -> Libre2Gen1Nfc.readFram(nfc)
            2 -> Gen2.getuspatch(nfc, uid, 0, 344)
            else -> readoncedata(nfc, 0, 344)
        }

    private fun readoncedata(nfc: NfcV, start: Int, length: Int): ByteArray? {
        if (Log.doLog) Log.i(TAG, "readoncedata $start $length")
        val firstBlock = start / 8
        val offset = start % 8
        val totalLength = length + offset
        val blocks = (totalLength + 7) / 8
        val buffer = ByteArray(blocks * 8)
        var index = 0
        while (index < blocks) {
            val block = firstBlock + index
            val count = minOf(3, blocks - index)
            val response = issuenfc(nfc, byteArrayOf(2, 35, block.toByte(), (count - 1).toByte()))
                ?: return null
            if (!goodnfc(response) || response.size < count * 8 + 1) return null
            val destination = index * 8
            val copyLength = minOf(response.size - 1, buffer.size - destination)
            if (Log.doLog) Log.i(TAG, "destpos=$destination len=$copyLength")
            response.copyInto(buffer, destination, 1, 1 + copyLength)
            index += count
        }
        return buffer.copyOfRange(offset, totalLength)
    }
}
