package tk.glucodata

import android.app.NotificationManager
import android.content.Context
import android.media.*
import android.net.Uri
import android.os.*
import tk.glucodata.alerts.*

// Only fixed event names and timings. Never include a medication, dose or plan ID.
internal fun logReminderTiming(message: String) {
    if (!BuildConfig.DEBUG) return
    // Keep timing in minified debug builds where R8 strips Log.i.
    android.util.Log.println(android.util.Log.INFO, "BasalReminder", message)
    if (Log.doLog) Log.i("BasalReminder", message)
}

/** Effects for a scheduled reminder, with no ownership of glucose alarm acknowledgement. */
internal object BasalAlarmEffects {
    private val handler = Handler(Looper.getMainLooper())
    private var owner: String? = null
    private var player: MediaPlayer? = null
    private var boost: AlertSoundBoost? = null
    private var flashing = false
    private var motor: Vibrator? = null

    fun stop(key: String) {
        handler.post { if (owner == key) release() }
    }

    private fun release() {
        handler.removeCallbacksAndMessages(null)
        boost?.close()
        boost = null
        player?.release()
        player = null
        if (!glucoseAlertActive()) {
            motor?.cancel()
            if (flashing) Flash.stop()
        }
        motor = null
        flashing = false
        owner = null
    }

    fun glucoseAlertActive() = listOf(AlertType.LOW, AlertType.VERY_LOW, AlertType.HIGH, AlertType.VERY_HIGH)
        .any { AlertStateTracker.isEpisodeActive(it) && !AlertStateTracker.isDismissed(it) }

    fun play(c: Context,key: String,config: AlertConfig) {
        handler.post {
            if (glucoseAlertActive()) return@post
            release()
            owner = key
            val nm = c.getSystemService(NotificationManager::class.java)
            val blocked = nm?.currentInterruptionFilter in setOf(NotificationManager.INTERRUPTION_FILTER_PRIORITY,
                NotificationManager.INTERRUPTION_FILTER_NONE, NotificationManager.INTERRUPTION_FILTER_ALARMS) && !config.overrideDND
            val delay = if (config.soundDelayEnabled && config.soundEnabled && config.vibrationEnabled)
                config.soundDelaySeconds.coerceIn(0,300)*1000L else 0L
            val length = config.alarmDurationSeconds.coerceIn(1,60)*1000L + delay
            val attributes = AudioAttributes.Builder().setUsage(if (config.overrideDND) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            if (!blocked && config.vibrationEnabled) {
                val strength = (255 * AlertVibrationPattern.profileScale(config.hapticProfile.name)).toInt().coerceIn(1,255)
                val pattern = AlertVibrationPattern.buildFinite(longArrayOf(0,350,450),intArrayOf(0,strength,0),
                    config.alarmDurationSeconds,(delay/1000).toInt())
                if (config.hapticProfile == HapticProfile.ESCALATING) {
                    for (i in pattern.amplitudes.indices) if (pattern.amplitudes[i] > 0) {
                        pattern.amplitudes[i] = (70 + 185 * (i + 1) / pattern.amplitudes.size).coerceIn(1,255)
                    }
                }
                motor = c.getSystemService(VibratorManager::class.java)?.defaultVibrator
                motor?.vibrate(VibrationEffect.createWaveform(pattern.timings,pattern.amplitudes,-1),attributes)
            }
            if (config.flashEnabled && Flash.hasFlash(c)) {
                Flash.start(c,500L,(length/500).toInt().coerceAtLeast(1))
                flashing = true
            }
            if (!blocked && config.soundEnabled) handler.postDelayed({
                if (!glucoseAlertActive()) runCatching {
                    val uri = when (config.customSoundUri) {
                        null -> Uri.parse(AlertSoundDefaults.uri(c.packageName,AlertType.AMOUNT.id))
                        "SYSTEM_DEFAULT" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                        else -> Uri.parse(config.customSoundUri)
                    }
                    val audio = MediaPlayer()
                    player = audio
                    audio.setAudioAttributes(attributes)
                    audio.setDataSource(c,uri)
                    audio.isLooping = true
                    audio.setOnPreparedListener {
                        if (player === it && !glucoseAlertActive()) {
                            val volume = AlertSoundVolume.gain(config.soundVolumePercent,config.hapticProfile.name)
                            it.setVolume(volume,volume)
                            boost = AlertSoundBoost.attach(it.audioSessionId,config.soundVolumePercent)
                            it.start()
                            logReminderTiming("sound started at=${java.time.OffsetDateTime.now()} configuredDelay=${delay}ms")
                        }
                    }
                    audio.prepareAsync()
                }
            },delay)
            handler.postDelayed({ release() },length)
        }
    }
}
