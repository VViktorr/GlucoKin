package tk.glucodata

import kotlinx.coroutines.*
import tk.glucodata.drivers.VirtualGlucoseSensorBridge
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.sin

/** Debug producer. The virtual sensor bridge owns storage and live delivery. */
internal object DemoGlucoseSource {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val devices = ConcurrentHashMap<Int, Job>()
    val selectedSensor: Int?
        get() = devices.keys.firstOrNull { serial(it) == SensorIdentity.resolveMainSensor() }

    fun serial(family: Int) = "DEMO-${family + 1}"
    fun registeredFamilies(): List<Int> = devices.keys.sorted()

    fun addFamily(family: Int, wearDays: Int = when (family) { 1 -> 14; 2 -> 10; else -> 7 }) {
        if (!BuildConfig.SENSOR_DEMO || family in registeredFamilies()) return
        devices[family] = scope.launch(start = CoroutineStart.LAZY) {
            val name = serial(family)
            val now = System.currentTimeMillis()
            val duration = wearDays
            try {
                withContext(Dispatchers.IO) {
                    Natives.setSensorRemovedByFullName(name, false)
                    val history = List((duration.coerceAtMost(14) - 1) * 288) { index ->
                        val minutesAgo = ((duration.coerceAtMost(14) - 1) * 288 - index) * 5L
                        reading(family, now - minutesAgo * 60_000L)
                    }
                    VirtualGlucoseSensorBridge.importHistory(name, history, "Demo sensor", mirrorToNative = true)
                    Natives.setSensorWearDays(name, duration)
                    SensorTraceRing.add('I', "DemoSensor", "$name · Demo sensor connected · history ready")
                }
                select(family)
                while (isActive) {
                    withContext(Dispatchers.IO) {
                        val sample = reading(family, System.currentTimeMillis())
                        VirtualGlucoseSensorBridge.publishCurrent(name, sample, 0, "Demo sensor", mirrorToNative = true)
                        SensorTraceRing.add('I', "DemoSensor", "$name · Demo reading accepted")
                    }
                    delay(60_000L)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.stack("DemoSensor", name, failure)
            } finally {
                UiRefreshBus.requestImmediateDataRefresh()
            }
        }
        devices[family]?.start()
    }

    fun select(family: Int?) {
        if (!BuildConfig.SENSOR_DEMO) return
        if (family != null && family !in registeredFamilies()) {
            addFamily(family)
            return
        }
        if (family != null) SensorBluetooth.setCurrentSensorSelection(serial(family))
        UiRefreshBus.requestImmediateDataRefresh()
    }

    fun removeFamily(family: Int) {
        if (!BuildConfig.SENSOR_DEMO) return
        val job = devices.remove(family) ?: return
        scope.launch {
            job.cancelAndJoin()
            Natives.setSensorRemovedByFullName(serial(family), true)
            SensorTraceRing.add('I', "DemoSensor", "${serial(family)} · Demo sensor stopped")
            UiRefreshBus.requestImmediateDataRefresh()
        }
    }

    private fun reading(family: Int, time: Long): VirtualGlucoseSensorBridge.Reading {
        val phase = (time / 60_000L) * .042 + family
        val value = (105 + (family % 12) * 7 + 46 * sin(phase)).toFloat()
        return VirtualGlucoseSensorBridge.Reading(time, value, rawMgdl = value)
    }
}
