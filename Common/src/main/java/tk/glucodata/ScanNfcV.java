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
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;


import static tk.glucodata.Applic.isWearable;
import static tk.glucodata.Log.doLog;

public class ScanNfcV {
    private static final String LOG_ID = "ScanNfcV";

    public static void failure(Vibrator vibrator) {
        final long[] vibrationPatternFailure = { 0, 500 }; // [ms]
        vibrator.vibrate(VibrationEffect.createWaveform(vibrationPatternFailure, -1));
    }

    static boolean mayEnablestreaming(Tag tag, byte[] uid, byte[] info) {
        if (!Natives.streamingAllowed()) {
            {
                if (doLog) {
                    Log.d(LOG_ID, "!Natives.streamingAllowed()");
                }
                ;
            }
            ;
            return false;
        }
        if (!AlgNfcV.enableStreaming(tag, info)) {
            {
                if (doLog) {
                    Log.d(LOG_ID, "Enable streaming failed");
                }
                ;
            }
            ;
            return false;
        }

        String sensorident = Natives.getserial(uid, info);
        {
            if (doLog) {
                Log.d(LOG_ID, "Streaming enabled, resetDevice " + sensorident);
            }
            ;
        }
        ;
        requestBleResetAfterNfc(sensorident);
        return true;
    }

    static void requestBleResetAfterNfc(String sensorident) {
        if (SensorBluetooth.resetDevice(sensorident))
            requestBluetoothPermissionAfterScan();
    }

    static void requestBluetoothPermissionAfterScan() {
        LibreNfcScanner.requestBluetoothPermission();
    }

    static final AudioAttributes audioattributes =
            new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build();
    static final VibrationAttributes vibrationattributes = android.os.Build.VERSION.SDK_INT >= 33
            ? VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM)
            : null;

    @SuppressWarnings("deprecation") // The alarm usage still needs AudioAttributes before API 33.
    static void vibrates(Vibrator vibrator, long[] pattern, int[] amplitudes) {
        VibrationEffect effect = VibrationEffect.createWaveform(pattern, amplitudes, 1);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            vibrator.vibrate(effect, vibrationattributes);
        } else {
            vibrator.vibrate(effect, audioattributes);
        }
    }

    public static Vibrator getvibrator(Context context) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            return context.getSystemService(VibratorManager.class).getDefaultVibrator();
        } else
            return context.getSystemService(Vibrator.class);

    }

    public static void startvibration(Vibrator vibrator) {
        final long[] pattern = { 0, 70, 50, 50, 50, 50, 50 };
        final int[] amplitudes = { 0, 255, 150, 0, 255, 50, 0 };
        vibrates(vibrator, pattern, amplitudes);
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
