package tk.glucodata

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

internal object NfcScanVibration {
    private val audio = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
    private val vibration = if (Build.VERSION.SDK_INT >= 33) {
        VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM)
    } else {
        null
    }

    @JvmStatic fun alarmAudioAttributes(): AudioAttributes = audio
    @JvmStatic fun alarmVibrationAttributes(): VibrationAttributes? = vibration

    @JvmStatic
    fun getVibrator(context: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)!!.defaultVibrator
        } else {
            context.getSystemService(Vibrator::class.java)
        }

    @JvmStatic
    fun failure(vibrator: Vibrator) {
        vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500), -1))
    }

    @JvmStatic
    fun start(vibrator: Vibrator) {
        vibrate(vibrator, longArrayOf(0, 70, 50, 50, 50, 50, 50), intArrayOf(0, 255, 150, 0, 255, 50, 0))
    }

    @JvmStatic
    @Suppress("DEPRECATION")
    fun vibrate(vibrator: Vibrator, pattern: LongArray, amplitudes: IntArray) {
        val effect = VibrationEffect.createWaveform(pattern, amplitudes, 1)
        if (Build.VERSION.SDK_INT >= 33) vibrator.vibrate(effect, checkNotNull(vibration))
        else vibrator.vibrate(effect, audio)
    }
}
