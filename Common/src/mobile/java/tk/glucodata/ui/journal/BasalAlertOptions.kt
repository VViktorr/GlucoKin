package tk.glucodata.ui.journal

import android.content.Context
import tk.glucodata.alerts.*

internal object BasalAlertOptions {
    val defaults = AlertConfig(type = AlertType.AMOUNT, enabled = true)
    private fun prefs(c: Context,id: Long) = c.getSharedPreferences("basal_alert_$id",Context.MODE_PRIVATE)
    fun read(c: Context,id: Long): AlertConfig {
        val p = prefs(c,id)
        return defaults.copy(
            soundEnabled = p.getBoolean("soundEnabled",defaults.soundEnabled),
            vibrationEnabled = p.getBoolean("vibrationEnabled",defaults.vibrationEnabled),
            flashEnabled = p.getBoolean("flashEnabled",defaults.flashEnabled),
            overrideDND = p.getBoolean("overrideDND",defaults.overrideDND),
            soundDelayEnabled = p.getBoolean("soundDelayEnabled",defaults.soundDelayEnabled),
            timeRangeEnabled = p.getBoolean("timeRangeEnabled",defaults.timeRangeEnabled),
            retryEnabled = p.getBoolean("retryEnabled",defaults.retryEnabled),
            soundVolumePercent = p.getInt("soundVolumePercent",defaults.soundVolumePercent),
            soundDelaySeconds = p.getInt("soundDelaySeconds",defaults.soundDelaySeconds),
            alarmDurationSeconds = p.getInt("alarmDurationSeconds",defaults.alarmDurationSeconds),
            defaultSnoozeMinutes = p.getInt("defaultSnoozeMinutes",defaults.defaultSnoozeMinutes),
            retryIntervalMinutes = p.getInt("retryIntervalMinutes",defaults.retryIntervalMinutes),
            retryCount = p.getInt("retryCount",defaults.retryCount),
            activeStartHour = p.getInt("activeStartHour",-1).takeIf { it >= 0 },
            activeStartMinute = p.getInt("activeStartMinute",-1).takeIf { it >= 0 },
            activeEndHour = p.getInt("activeEndHour",-1).takeIf { it >= 0 },
            activeEndMinute = p.getInt("activeEndMinute",-1).takeIf { it >= 0 },
            deliveryMode = AlertDeliveryMode.entries.firstOrNull { it.name == p.getString("deliveryMode",null) } ?: defaults.deliveryMode,
            hapticProfile = HapticProfile.entries.firstOrNull { it.name == p.getString("hapticProfile",null) } ?: defaults.hapticProfile,
            customSoundUri = p.getString("customSoundUri",null)
        )
    }
    fun save(c: Context,id: Long,value: AlertConfig) {
        prefs(c,id).edit().apply {
            putBoolean("soundEnabled",value.soundEnabled)
            putBoolean("vibrationEnabled",value.vibrationEnabled)
            putBoolean("flashEnabled",value.flashEnabled)
            putBoolean("overrideDND",value.overrideDND)
            putBoolean("soundDelayEnabled",value.soundDelayEnabled)
            putBoolean("timeRangeEnabled",value.timeRangeEnabled)
            putBoolean("retryEnabled",value.retryEnabled)
            putInt("soundVolumePercent",value.soundVolumePercent)
            putInt("soundDelaySeconds",value.soundDelaySeconds)
            putInt("alarmDurationSeconds",value.alarmDurationSeconds)
            putInt("defaultSnoozeMinutes",value.defaultSnoozeMinutes)
            putInt("retryIntervalMinutes",value.retryIntervalMinutes)
            putInt("retryCount",value.retryCount)
            putInt("activeStartHour",value.activeStartHour ?: -1)
            putInt("activeStartMinute",value.activeStartMinute ?: -1)
            putInt("activeEndHour",value.activeEndHour ?: -1)
            putInt("activeEndMinute",value.activeEndMinute ?: -1)
            putString("deliveryMode",value.deliveryMode.name)
            putString("hapticProfile",value.hapticProfile.name)
            putString("customSoundUri",value.customSoundUri)
        }.apply()
    }
}
