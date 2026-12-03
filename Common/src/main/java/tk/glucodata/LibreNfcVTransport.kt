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
import android.os.SystemClock

internal object LibreNfcVTransport {
    private const val TAG = "AlgNfcV"
    private const val READ_TIMEOUT_MS = 5_000L

    @JvmStatic
    fun command(tag: Tag, command: ByteArray, attempts: Int): ByteArray? {
        repeat(attempts) {
            val nfc = NfcV.get(tag) ?: return null
            try {
                nfc.connect()
                return transceive(nfc, command, attempts)
            } catch (error: Exception) {
                if (Log.doLog) Log.i(TAG, "NfcV connect: ${error.javaClass.simpleName}")
            } finally {
                close(nfc)
            }
        }
        return null
    }

    @JvmStatic
    @JvmOverloads
    fun transceive(nfc: NfcV, command: ByteArray, attempts: Int = 5): ByteArray? {
        val deadline = SystemClock.elapsedRealtime() + READ_TIMEOUT_MS
        repeat(attempts) {
            try {
                val response = nfc.transceive(command)
                if (response != null && response.isNotEmpty() && (response[0].toInt() and 1) == 0) {
                    return response
                }
            } catch (error: Exception) {
                if (SystemClock.elapsedRealtime() > deadline) {
                    if (Log.doLog) Log.i(TAG, "NfcV transceive timeout")
                    return null
                }
            }
        }
        return null
    }

    fun close(nfc: NfcV) {
        try {
            nfc.close()
        } catch (error: Exception) {
            Log.stack(TAG, "Error closing tag", error)
        }
    }
}
