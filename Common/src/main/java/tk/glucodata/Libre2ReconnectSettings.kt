package tk.glucodata

import android.content.Context
import tk.glucodata.drivers.libre2.Libre2Gen1ConnectionPolicy.Profile

internal object Libre2ReconnectSettings {
    private fun prefs() = Applic.app.getSharedPreferences("libre2_reconnect", Context.MODE_PRIVATE)
    private fun key(serial: String) = SensorIdentity.canonicalSensorId(serial) ?: serial

    fun get(serial: String): Profile {
        val saved = prefs().getString(key(serial), null)
        return Profile.entries.firstOrNull { it.name == saved } ?: Profile.GLUCOKIN
    }

    fun set(serial: String, profile: Profile) {
        prefs().edit().putString(key(serial), profile.name).apply()
        Applic.scheduler.execute {
            SensorBluetooth.mygatts()?.filterIsInstance<Libre2Gen1KotlinGattCallback>()
                ?.firstOrNull { SensorIdentity.matches(it.SerialNumber, serial) }?.applySelectedProfile()
        }
    }
}
