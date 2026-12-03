package tk.glucodata

import tk.glucodata.share.DexcomShareSettings
import tk.glucodata.share.DexcomShareUploader

internal object LiveReadingOutputs {
    private val policy = ExchangeOutputPolicy()

    @JvmStatic
    fun emit(
        serial: String?,
        glucose: Float,
        rate: Float,
        alarm: Int,
        timestampMillis: Long,
        sensorStartMillis: Long,
        timeSeconds: Long,
        sensorGeneration: Int,
        primaryText: String?,
        pushToPeer: Boolean,
    ) {
        val app = Applic.app ?: return
        val phone = !Applic.isWearable
        val minuteUpdate = timeSeconds > SuperGattCallback.nexttime
        val outboundEnabled = OutboundApiSettings.isEnabled(app)
        val shareEnabled = phone && DexcomShareSettings.isEnabled(app)
        val followerEnabled = phone && XdripFollowerSend.isEnabled(app)
        val loopEnabled = Natives.getxbroadcast() || (phone && Natives.getlibrelinkused())
        val resolvePayload = Natives.getJugglucobroadcast() || outboundEnabled || shareEnabled ||
            (minuteUpdate && (loopEnabled || followerEnabled || SuperGattCallback.doWearInt || SuperGattCallback.doGadgetbridge))
        val payload = if (resolvePayload) {
            ExchangeGlucosePayload.resolve(serial, glucose.toDouble(), rate, timestampMillis, sensorGeneration, primaryText)
        } else {
            null
        }

        val decision = policy.decide(
            sensorId = payload?.getSensorId(),
            payloadTimeMs = payload?.getTimeMillis() ?: 0L,
            intervalMinutes = DataSmoothing.exchangeThrottleIntervalMinutes(app),
            shouldBroadcastMinuteUpdate = minuteUpdate,
            jugglucoEnabled = Natives.getJugglucobroadcast(),
            outboundApiEnabled = outboundEnabled,
            wearIntEnabled = phone && SuperGattCallback.doWearInt,
            gadgetbridgeEnabled = phone && SuperGattCallback.doGadgetbridge,
            loopFeedEnabled = loopEnabled,
            dexcomShareEnabled = shareEnabled,
            xdripFollowerEnabled = followerEnabled,
        )
        val loopPayload = payload.takeIf { decision.sendLoopFeed }

        if (payload != null) {
            if (decision.sendJuggluco) JugglucoSend.broadcastglucose(serial, payload, alarm)
            if (decision.sendOutboundApi) sendOutbound(payload, alarm)
            if (decision.sendDexcomShare) {
                DexcomShareUploader.onLiveReading(
                    payload.getSensorId(), payload.getPrimaryMgdl(), payload.getTrendIndex(), payload.getTimeMillis(),
                )
            }
        }
        // A reading received from the peer is not sent straight back.
        if (pushToPeer) WearSync2.pushTail()
        if (phone) {
            app.numdata.sendglucose(
                requireNotNull(serial), timeSeconds, glucose, Natives.thresholdchange(rate), alarm or 0x10,
            )
            GlucoseWidget.update()
            JournalIobAccess.pushWatchserver(System.currentTimeMillis())
        }

        if (!minuteUpdate) return
        SuperGattCallback.nexttime = timeSeconds + SuperGattCallback.mininterval
        if (phone) {
            if (Natives.getlibrelinkused() && loopPayload != null) {
                XInfuus.sendGlucoseBroadcast(
                    loopPayload.getSensorId(), loopPayload.getPrimaryMgdl().toDouble(), loopPayload.getRate(),
                    loopPayload.getTimeMillis(), sensorStartMillis,
                )
            }
            if (decision.sendXdripFollower && payload != null) XdripFollowerSend.broadcastGlucose(app, payload)
        }
        if (Natives.getxbroadcast() && loopPayload != null) {
            if (Log.doLog) {
                Log.i(
                    "SuperGattCallback",
                    "xdrip send intervalMin=${DataSmoothing.exchangeThrottleIntervalMinutes(app)}" +
                        " smoothMin=${DataSmoothing.getMinutes(app)} targets=${DataSmoothing.targets(app)}" +
                        " payloadAgeMs=${System.currentTimeMillis() - loopPayload.getTimeMillis()}",
                )
            }
            SendLikexDrip.broadcastglucose(loopPayload, sensorStartMillis)
            XdripBackfill.recordLiveSent(
                loopPayload.getSensorId(), loopPayload.getTimeMillis(), loopPayload.getSensorGen(), sensorStartMillis,
            )
        }
        if (phone && payload != null) {
            if (decision.sendWearInt) WearInt.sendglucose(payload, alarm)
            if (decision.sendGadgetbridge) Gadgetbridge.sendglucose(payload)
        }
    }

    private fun sendOutbound(payload: ExchangeGlucosePayload, alarm: Int) {
        OutboundApi.enqueueGlucose(
            payload.getSensorId(),
            payload.getPrimaryText(),
            payload.getPrimaryDisplayValue(),
            payload.getPrimaryMgdl(),
            payload.getRate(),
            payload.getTimeMillis(),
            payload.getSensorGen(),
            payload.getAutoValue(),
            payload.getAutoMgdl(),
            payload.getRawValue(),
            payload.getTrendIndex(),
            payload.getTrendName(),
            payload.getTrendRate(),
            alarm,
        )
    }
}
