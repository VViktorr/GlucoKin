package tk.glucodata.drivers

import android.content.Context
import tk.glucodata.Applic

object ManagedSensorViewModeStore {
    private const val PREFS_NAME = "managed_sensor_view_modes"
    private const val KEY_PREFIX = "view_mode_"
    private const val LAST_LIBRE2_GEN1_MODE = "last_libre2_gen1_mode"

    fun sanitize(mode: Int): Int = mode.coerceIn(0, 3)

    fun read(context: Context? = Applic.app, sensorId: String?, fallback: Int = 0): Int {
        val key = keyFor(sensorId) ?: return sanitize(fallback)
        val prefs = prefs(context) ?: return sanitize(fallback)
        return sanitize(if (prefs.contains(key)) prefs.getInt(key, fallback) else fallback)
    }

    fun readOrNull(context: Context? = Applic.app, sensorId: String?): Int? {
        val key = keyFor(sensorId) ?: return null
        val prefs = prefs(context) ?: return null
        if (!prefs.contains(key)) return null
        return sanitize(prefs.getInt(key, 0))
    }

    fun write(context: Context? = Applic.app, sensorId: String?, mode: Int) {
        val key = keyFor(sensorId) ?: return
        val prefs = prefs(context) ?: return
        prefs.edit().putInt(key, sanitize(mode)).apply()
    }

    @Synchronized
    fun writeLibre2Gen1(context: Context?, sensorId: String?, mode: Int) {
        val key = keyFor(sensorId) ?: return
        val prefs = prefs(context) ?: return
        val value = sanitize(mode)
        prefs.edit().putInt(key, value).putInt(LAST_LIBRE2_GEN1_MODE, value).apply()
    }

    /** Restore the current serial first. Only a newly registered serial inherits the family mode. */
    @Synchronized
    fun restoreLibre2Gen1(
        context: Context?,
        sensorId: String?,
        newlyRegistered: Boolean,
        applyNativeMode: (Int) -> Boolean,
    ) {
        val key = keyFor(sensorId) ?: return
        val prefs = prefs(context) ?: return
        val values = prefs.all
        val savedMode = values[key] as? Int
        val mode = savedMode ?: (values[LAST_LIBRE2_GEN1_MODE] as? Int)
            ?.takeIf { newlyRegistered }
            ?: return
        if (mode !in 0..3 || !applyNativeMode(mode)) return

        // Keep the inherited choice with that sensor. A later selection for
        // another sensor must not change this one on its next startup.
        if (savedMode == null) prefs.edit().putInt(key, mode).apply()
    }

    fun clear(context: Context? = Applic.app, sensorId: String?) {
        val key = keyFor(sensorId) ?: return
        val prefs = prefs(context) ?: return
        prefs.edit().remove(key).apply()
    }

    private fun prefs(context: Context?) =
        context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun keyFor(sensorId: String?): String? {
        val id = sensorId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return KEY_PREFIX + id
    }
}
