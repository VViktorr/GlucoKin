package tk.glucodata

import android.content.Context

internal object LiveGlucoseSpeech {
    @Volatile
    private var lastHealthRecreateMs = 0L

    @JvmStatic
    fun initAlarmSpeech() {
        if (Applic.DontTalk) return

        Talker.getvalues()
        if (!Talker.shouldtalk()) return

        // Reuse the shared engine during repeated sensor-loss alarms. Profile switches
        // still need to apply their voice settings when the engine is kept.
        val current = SuperGattCallback.talker
        if (current == null) {
            createTalker(null)
        } else if (!recreateForHealth(current)) {
            current.setvalues()
            current.setvoice()
            if (Log.doLog) Log.i(TAG, "initAlarmTalk: talker already active, applied values")
        }
    }

    @JvmStatic
    fun createTalker(context: Context?) {
        if (Applic.DontTalk) return
        SuperGattCallback.talker?.destruct()
        SuperGattCallback.talker = Talker(context)
    }

    @JvmStatic
    fun stopTalker() {
        if (Applic.DontTalk) return
        SuperGattCallback.dotalk = false
        SuperGattCallback.talker?.destruct()
        SuperGattCallback.talker = null
    }

    private fun recreateForHealth(current: Talker): Boolean {
        if (!current.needsReinit()) return false
        val now = System.currentTimeMillis()
        if (!SpeakHealth.recreateAllowed(lastHealthRecreateMs, now)) {
            if (Log.doLog) Log.i(TAG, "talker needsReinit but recreate floor not elapsed, keeping it")
            return false
        }
        lastHealthRecreateMs = now
        createTalker(null)
        return true
    }

    @JvmStatic
    fun announce(reading: notGlucose, alarmSpeechStarted: Boolean) {
        if (Applic.DontTalk) return
        val autoVoiceActive = VoiceAudioTrigger.refreshAndCheckReadingSpeech(Applic.app)
        if (VoiceAudioTrigger.isSessionPaused(Applic.app) ||
            (!SuperGattCallback.dotalk && !autoVoiceActive) || alarmSpeechStarted
        ) return

        val talker = SuperGattCallback.talker
        if (talker == null) {
            Log.e(TAG, "periodic-speak-gate: dotalk set but no talker - creating")
            createTalker(null)
            return
        }
        if (recreateForHealth(talker)) {
            // The replacement binds asynchronously and can speak on the next reading.
            Log.e(TAG, "periodic-speak-gate: talker needsReinit, recreated and skipping speak this cycle")
            return
        }
        val current = CurrentDisplaySource.resolveCurrent(Notify.glucosetimeout)
        val message = if (current != null) GlucoseSpeech.format(Applic.app, current)
        else GlucoseSpeech.format(Applic.app, reading.value, reading.rate)
        talker.selspeak(message, current?.timeMillis ?: reading.time)
    }

    private const val TAG = "SuperGattCallback"
}
