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

import android.app.Activity
import android.content.Context
import android.nfc.Tag
import android.os.Vibrator

object ScanNfcV {
    @JvmStatic fun failure(vibrator: Vibrator) = NfcScanVibration.failure(vibrator)
    @JvmStatic fun mayEnablestreaming(tag: Tag, uid: ByteArray, info: ByteArray): Boolean =
        LibreNfcScanResult.enableStreaming(tag, uid, info)
    @JvmStatic fun requestBleResetAfterNfc(serial: String?) = LibreNfcScanResult.resetBle(serial)
    @JvmStatic fun requestBluetoothPermissionAfterScan() = LibreNfcScanner.requestBluetoothPermission()

    @JvmField val audioattributes = NfcScanVibration.alarmAudioAttributes()
    @JvmField val vibrationattributes = NfcScanVibration.alarmVibrationAttributes()

    @JvmStatic fun vibrates(vibrator: Vibrator, pattern: LongArray, amplitudes: IntArray) =
        NfcScanVibration.vibrate(vibrator, pattern, amplitudes)
    @JvmStatic fun getvibrator(context: Context): Vibrator? = NfcScanVibration.getVibrator(context)
    @JvmStatic fun startvibration(vibrator: Vibrator) = NfcScanVibration.start(vibrator)

    @JvmStatic
    fun dismissMenusBeforeScan(@Suppress("UNUSED_PARAMETER") activity: MainActivity) {
        if (!Applic.isWearable && LegacyScreensAccess.menusOn) {
            Applic.RunOnUiThread {
                MainActivity.doonback()
                LegacyScreensAccess.menusOn = true
            }
        }
    }

    @JvmStatic
    @Synchronized
    fun scan(curve: GlucoseCurve, tag: Tag) = LibreNfcScanner.scan(curve, tag)

    /** Set by Natives.nfcdata (restartBleFlag in g.cpp), after the shift by 16. */
    const val RESTART_BLE_FLAG = 0x40

    @JvmStatic
    fun shouldSyncDecodedHistory(resultCode: Int, glucoseValue: Int): Boolean =
        glucoseValue > 0 || (resultCode and 0x7F) <= 9

    @JvmField var askcalendar = true

    @JvmStatic
    fun calendar(activity: Activity, status: Int, serial: String?, accountId: Long): Int =
        NfcSensorCalendar.show(activity, status, serial, accountId)
}
