package tk.glucodata

import tk.glucodata.alerts.AlertRuntimeManager

internal object LiveGlucoseNotification {
    data class Result(val reading: notGlucose, val alarmSpeechStarted: Boolean, val exchangeAlarm: Int)

    @JvmStatic
    fun publish(
        serial: String?,
        reading: LiveReadingLanes,
        glucose: Float,
        rate: Float,
        alarm: Int,
        timeMillis: Long,
        freshnessMillis: Long,
        generation: Int,
    ): Result {
        SuperGattCallback.glucosealarms.setagealarm(timeMillis, freshnessMillis)
        GlucoseUpdateBroadcaster.armFreshnessDeadline(timeMillis)
        val evaluation = AlertRuntimeManager.onNewReading(serial, reading, rate, timeMillis, generation)
        val notification = notGlucose(
            timeMillis, String.format(Applic.usedlocale, Notify.pureglucoseformat, glucose), rate, generation,
        )
        SuperGattCallback.previousglucose = notification
        SuperGattCallback.previousglucosereading = reading
        SuperGattCallback.previousglucosevalue = glucose
        SuperGattCallback.previousglucosesensorid = serial
        val floatingView = Floating.floatview
        val alarmSpeech = evaluation.standardGlucoseAlertStarted && !Applic.DontTalk &&
            VoiceAudioTrigger.isAlarmSpeechEnabled(Applic.app)
        if (alarmSpeech) Talker.nexttime = 0L
        floatingView?.postInvalidate()

        var exchangeAlarm = alarm
        try {
            val standardAlarm = alarm in 4..7 || alarm in 16..19
            if (standardAlarm) {
                if (Log.doLog) Log.i(TAG, "Ignoring native standard glucose alarm code $alarm" +
                    "; AlertRuntimeManager owns glucose alert decisions")
                exchangeAlarm = 0
            }
            if (!evaluation.standardGlucoseAlertHandled) {
                Notify.onenot.normalglucose(notification, glucose, rate, alarm == 3)
            }
        } catch (error: Throwable) {
            Log.stack(TAG, serial, error)
        }
        return Result(notification, alarmSpeech, exchangeAlarm)
    }

    private const val TAG = "SuperGattCallback"
}
