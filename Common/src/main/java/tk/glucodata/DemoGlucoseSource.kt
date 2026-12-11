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

    val cycleOptions = listOf(10, 30, 60, 150, 300)
    private data class Wave(val minutes: Int, val anchor: Long, val phase: Double) {
        fun phaseAt(time: Long) = phase + 2.0 * Math.PI * (time - anchor) / (minutes * 60_000.0)
    }
    private val preferences by lazy { Applic.app.getSharedPreferences("demo_wave", 0) }
    @Volatile private var waveState: Wave? = null
    @Synchronized private fun wave(): Wave = waveState ?: Wave(
        preferences.getInt("minutes",150).takeIf { it in cycleOptions } ?: 150,
        preferences.getLong("anchor",0L),
        Double.fromBits(preferences.getLong("phase",0L))
    ).also { waveState = it }
    val cycleMinutes: Int get() = wave().minutes
    @Synchronized fun setCycleMinutes(minutes: Int) {
        require(minutes in cycleOptions)
        val now = System.currentTimeMillis()
        val updated = Wave(minutes, now, wave().phaseAt(now) % (2.0 * Math.PI))
        preferences.edit().putInt("minutes",minutes).putLong("anchor",now)
            .putLong("phase",updated.phase.toBits()).apply()
        waveState = updated
    }
    private fun reading(family: Int, time: Long): VirtualGlucoseSensorBridge.Reading {
        val phase = wave().phaseAt(time) + family
        val value = (175.0 + 125.0 * sin(phase)).toFloat()
        return VirtualGlucoseSensorBridge.Reading(time, value, rawMgdl = value)
    }
}
