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
import tk.glucodata.drivers.libre2.Libre2Gen1Crypto

internal object Libre2Gen1Nfc {
    private const val TAG = "Libre2Gen1Nfc"
    private const val COMMAND_ATTEMPTS = 10
    private const val BLOCK_SIZE = 8
    private const val MAX_BLOCKS_PER_READ = 3
    private const val FRAM_SIZE = Libre2Gen1Crypto.FRAM_SIZE

    @JvmStatic
    fun activate(tag: Tag, uid: ByteArray): Boolean {
        if (uid.size != 8) return false
        val payload = Libre2Gen1Crypto.activationPayload(uid) ?: return false
        return signedCommand(tag, payload) != null
    }

    @JvmStatic
    fun enableStreaming(tag: Tag, info: ByteArray): Boolean {
        val uid = tag.id
        if (uid.size != 8 || info.size != 6) return false
        val enableTime = Natives.reserveLibre2Gen1NfcEnableTime(uid, info)
        if (enableTime < 0) {
            Natives.enabledStreaming(uid, info, 2, null)
            return false
        }

        val payload = Libre2Gen1Crypto.enableStreamingPayload(uid, info, enableTime.toInt())
        val address = payload?.let { signedCommand(tag, it) }
        if (address == null) {
            Natives.bluetoothback(uid, info)
            return false
        }

        val savedAddress = if (Build.VERSION.SDK_INT < 26 && Applic.mayscan()) null else address
        Natives.enabledStreaming(uid, info, 1, savedAddress)
        return true
    }

    @JvmStatic
    fun readFram(tag: Tag): ByteArray? {
        val nfc = NfcV.get(tag) ?: return null
        return try {
            nfc.connect()
            readFram(nfc)
        } catch (error: IOException) {
            Log.stack(TAG, error)
            null
        } finally {
            LibreNfcVTransport.close(nfc)
        }
    }

    @JvmStatic
    fun readFram(nfc: NfcV): ByteArray? {
        val fram = ByteArray(FRAM_SIZE)
        val blockCount = FRAM_SIZE / BLOCK_SIZE
        var block = 0
        while (block < blockCount) {
            val count = minOf(MAX_BLOCKS_PER_READ, blockCount - block)
            val command = byteArrayOf(2, 0x23, block.toByte(), (count - 1).toByte())
            val response = LibreNfcVTransport.transceive(nfc, command) ?: return null
            val size = count * BLOCK_SIZE
            if (response.size < size + 1) return null
            response.copyInto(fram, block * BLOCK_SIZE, startIndex = 1, endIndex = size + 1)
            block += count
        }
        return fram
    }

    @JvmStatic
    fun processScan(uid: ByteArray, info: ByteArray, fram: ByteArray): Int {
        val decoded = Libre2Gen1Crypto.decryptFram(uid, info, fram)
        return Natives.nfcdataGen1(uid, info, fram, decoded)
    }

    private fun signedCommand(tag: Tag, payload: ByteArray): ByteArray? {
        val command = byteArrayOf(2, 0xA1.toByte(), 7) + payload
        val response = LibreNfcVTransport.command(tag, command, COMMAND_ATTEMPTS) ?: return null
        return response.copyOfRange(1, response.size)
    }
}
