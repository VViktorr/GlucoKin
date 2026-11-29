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

package tk.glucodata;

import android.app.Activity;
import android.content.Context;
import android.media.AudioAttributes;
import android.nfc.Tag;
import android.os.VibrationAttributes;
import android.os.Vibrator;


import static tk.glucodata.Applic.isWearable;

public class ScanNfcV {
    public static void failure(Vibrator vibrator) {
        NfcScanVibration.failure(vibrator);
    }

    static boolean mayEnablestreaming(Tag tag, byte[] uid, byte[] info) {
        return LibreNfcScanResult.enableStreaming(tag, uid, info);
    }

    static void requestBleResetAfterNfc(String serial) {
        LibreNfcScanResult.resetBle(serial);
    }

    static void requestBluetoothPermissionAfterScan() {
        LibreNfcScanner.requestBluetoothPermission();
    }

    static final AudioAttributes audioattributes = NfcScanVibration.alarmAudioAttributes();
    static final VibrationAttributes vibrationattributes = NfcScanVibration.alarmVibrationAttributes();

    static void vibrates(Vibrator vibrator, long[] pattern, int[] amplitudes) {
        NfcScanVibration.vibrate(vibrator, pattern, amplitudes);
    }

    public static Vibrator getvibrator(Context context) {
        return NfcScanVibration.getVibrator(context);
    }

    public static void startvibration(Vibrator vibrator) {
        NfcScanVibration.start(vibrator);
    }

    static void dismissMenusBeforeScan(MainActivity activity) {
        if (!isWearable && LegacyScreensAccess.getMenusOn()) {
            Applic.RunOnUiThread(() -> {
                activity.doonback();
                LegacyScreensAccess.setMenusOn(true);
            });
        }
    }

    static public synchronized void scan(GlucoseCurve curve, Tag tag) {
        LibreNfcScanner.scan(curve, tag);
    }

    /** Set by {@code Natives.nfcdata} (g.cpp {@code restartBleFlag}), after the shift by 16. */
    static final int RESTART_BLE_FLAG = 0x40;

    static boolean shouldSyncDecodedHistory(int resultCode, int glucoseValue) {
        return glucoseValue > 0 || (resultCode & 0x7F) <= 9;
    }

    static boolean askcalendar = true;

    static int calendar(Activity activity, int status, String serial, long accountId) {
        return NfcSensorCalendar.show(activity, status, serial, accountId);
    }
}
