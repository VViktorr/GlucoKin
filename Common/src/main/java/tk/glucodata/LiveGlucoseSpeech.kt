package tk.glucodata

internal object LiveGlucoseSpeech {
    @JvmStatic
    fun announce(reading: notGlucose, alarmSpeechStarted: Boolean) {
        if (Applic.DontTalk || !SuperGattCallback.dotalk || alarmSpeechStarted) return

        val talker = SuperGattCallback.talker
        if (talker == null) {
            Log.e(TAG, "periodic-speak-gate: dotalk set but no talker - creating")
            SuperGattCallback.newtalker(null)
            return
        }
        if (SuperGattCallback.recreateForHealth(talker)) {
            // The replacement binds asynchronously and can speak on the next reading.
            Log.e(TAG, "periodic-speak-gate: talker needsReinit, recreated and skipping speak this cycle")
            return
        }
        val current = CurrentDisplaySource.resolveCurrent(Notify.glucosetimeout)
        val message = if (current != null) GlucoseSpeech.format(Applic.app, current)
        else GlucoseSpeech.format(Applic.app, reading.value, reading.rate)
        talker.selspeak(message)
    }

    private const val TAG = "SuperGattCallback"
}
