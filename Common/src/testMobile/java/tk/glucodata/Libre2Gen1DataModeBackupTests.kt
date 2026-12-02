package tk.glucodata

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tk.glucodata.data.SettingsExporter
import tk.glucodata.drivers.ManagedSensorViewModeStore

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Libre2Gen1DataModeBackupTests.TestApplication::class)
class Libre2Gen1DataModeBackupTests {
    class TestApplication : Applic() {
        override fun onCreate() { /* No native initialization in the JVM harness. */ }
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val store = ManagedSensorViewModeStore
    private val preferences = context.getSharedPreferences("managed_sensor_view_modes", Context.MODE_PRIVATE)

    @Test
    fun settingsBackupRestoresAllModesAndPreservesTheInheritedChoice() {
        runBlocking {
            for (mode in 0..3) store.writeLibre2Gen1(context, "gen1-fixture-$mode", mode)
            store.write(context, "other-fixture", 1)
            assertTrue(preferences.edit().commit())

            val backup = SettingsExporter.buildExportPayload(context, includeJournalData = false)
            assertTrue(preferences.edit().clear().commit())
            assertNull(store.readOrNull(context, "gen1-fixture-3"))
            SettingsExporter.importPayload(context, backup).getOrThrow()

            for (mode in 0..3) {
                assertEquals(mode, appliedMode("gen1-fixture-$mode", newlyRegistered = true))
            }
            assertNull(appliedMode("existing-native-only", newlyRegistered = false))
            assertEquals(3, appliedMode("replacement", newlyRegistered = true))
            store.writeLibre2Gen1(context, "gen1-fixture-1", 1)
            assertEquals(3, appliedMode("replacement", newlyRegistered = false))
            assertEquals(1, appliedMode("next-replacement", newlyRegistered = true))
        }
    }

    @Test
    fun legacySettingsRestoreSavedSerialWithoutInventingAFamilyDefault() {
        store.write(context, "legacy-serial", 0)

        assertEquals(0, appliedMode("legacy-serial", newlyRegistered = false))
        assertNull(appliedMode("replacement", newlyRegistered = true))
    }

    @Test
    fun failedNativeWriteDoesNotPinTheInheritedMode() {
        store.writeLibre2Gen1(context, "old-sensor", 2)
        store.restoreLibre2Gen1(context, "replacement", newlyRegistered = true) { false }

        assertNull(store.readOrNull(context, "replacement"))
    }

    private fun appliedMode(sensorId: String, newlyRegistered: Boolean): Int? {
        var nativeMode: Int? = null
        store.restoreLibre2Gen1(context, sensorId, newlyRegistered) {
            nativeMode = it
            true
        }
        return nativeMode
    }
}
