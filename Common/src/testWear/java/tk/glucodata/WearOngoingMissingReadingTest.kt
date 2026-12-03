package tk.glucodata

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WearOngoingMissingReadingTest {
    @Test
    fun lossReplacesThePostedIconInEachModeAndDoesNotRecreateADismissedNotification() {
        val app = RuntimeEnvironment.getApplication()
        val manager = app.getSystemService(NotificationManager::class.java)!!
        val channel = "wear-glucose"
        manager.createNotificationChannel(NotificationChannel(channel, "Glucose", NotificationManager.IMPORTANCE_LOW))
        val id = 42

        for (mode in WearOngoingActivity.MODE_NORMAL..WearOngoingActivity.MODE_VALUE_AND_TREND) {
            WearOngoingActivity.iconPreferences(app).edit().putInt("mode", mode).apply()
            manager.notify(id, Notification.Builder(app, channel)
                .setSmallIcon(android.R.drawable.ic_menu_info_details)
                .build())

            assertTrue(WearOngoingActivity.updateStatusText(app, id, "—"))
            val active = manager.activeNotifications.single { it.id == id }.notification
            val expected = if (mode == WearOngoingActivity.MODE_NORMAL) {
                R.drawable.novalue
            } else {
                R.drawable.wear_ongoing_unknown
            }
            assertEquals(expected, active.smallIcon.resId)
            assertEquals(channel, active.channelId)
        }

        manager.cancel(id)
        assertFalse(WearOngoingActivity.updateStatusText(app, id, "—"))
        assertTrue(manager.activeNotifications.none { it.id == id })
    }
}
