package tk.glucodata

import tk.glucodata.glucosecomplication.GlucoseComplicationData
import java.util.concurrent.atomic.AtomicBoolean
import android.app.NotificationManager
import android.hardware.display.DisplayManager
import android.view.Display
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.Looper
import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status

object WearOngoingActivity : OngoingNotification {
    private const val LOG_ID = "WearOngoingActivity"
    private const val NO_READING = "—"

    const val MODE_NORMAL = 0
    const val MODE_VALUE = 1
    const val MODE_TREND = 2
    const val MODE_VALUE_AND_TREND = 3
    private const val PREFS = "wear_ongoing_icon"
    @Volatile private var currentNotificationId: Int? = null
    private val expiryHandler = Handler(Looper.getMainLooper())
    private val expiryLock = Any()
    private var expiryTask: Runnable? = null
    private data class Presentation(val notificationId: Int, val text: String, val iconResource: Int)
    private var postedPresentation: Presentation? = null

    private val refreshQueued = AtomicBoolean(false)
    private val wakeRefreshRegistered = AtomicBoolean(false)
    private val wakeRefreshReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            requestRefresh()
        }
    }

    private fun registerWakeRefresh(context: Context) {
        if (!wakeRefreshRegistered.compareAndSet(false, true)) return
        try {
            val filter = IntentFilter(Intent.ACTION_SCREEN_ON).apply {
                addAction(Intent.ACTION_TIME_CHANGED)
            }
            ContextCompat.registerReceiver(
                context.applicationContext, wakeRefreshReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } catch (th: Throwable) {
            wakeRefreshRegistered.set(false)
            Log.stack(LOG_ID, "registerWakeRefresh", th)
        }
    }

    /** Every data refresh reaches this path even while the watch app is closed. */
    @JvmStatic
    fun requestRefresh() {
        if (!refreshQueued.compareAndSet(false, true)) return
        expiryHandler.post {
            refreshQueued.set(false)
            val context = Applic.app ?: return@post
            val id = currentNotificationId ?: runCatching {
                OngoingActivity.recoverOngoingActivity(context)?.notificationId
            }.getOrNull()
            scheduleExpiry(currentReading())
            id?.let { updateStatus(context, it) }
            Notify.refreshWearNotificationIcon()
        }
    }

    internal fun iconPreferences(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun iconMode(context: Context): Int = iconPreferences(context).getInt("mode", MODE_VALUE).takeIf { it in MODE_NORMAL..MODE_VALUE_AND_TREND } ?: MODE_NORMAL

    override fun syncIconMode(context: Context, mode: Int) {
        expiryHandler.post { if (iconMode(context) != mode) setIconMode(context, mode) }
    }

    fun setIconMode(context: Context, mode: Int) {
        require(mode in MODE_NORMAL..MODE_VALUE_AND_TREND)
        iconPreferences(context).edit().putInt("mode", mode).apply()
        // The foreground notification may outlive this object after process recreation.
        val notificationId = currentNotificationId ?: runCatching {
            OngoingActivity.recoverOngoingActivity(context)?.notificationId
        }.getOrNull()
        Log.i(LOG_ID, "icon selection mode=$mode active=${notificationId != null}")
        notificationId?.let { updateStatus(context.applicationContext, it) }
        // Reading notifications use a different ID from the foreground service.
        Notify.refreshWearNotificationIcon()
    }

    override fun applySmallIcon(context: Context, notification: Notification): Notification {
        registerWakeRefresh(context)
        return try {
            val reading = currentReading()
            val updated = Notification.Builder.recoverBuilder(context, notification)
                .setSmallIcon(icon(context, reading, iconMode(context)))
                .build()
            scheduleExpiry(reading)
            updated
        } catch (th: Throwable) {
            Log.stack(LOG_ID, "applySmallIcon", th)
            notification
        }
    }

    @Synchronized
    override fun attach(context: Context, notification: Notification, notificationId: Int): Notification {
        registerWakeRefresh(context)
        postedPresentation = null
        return try {
            val reading = currentReading()
            scheduleExpiry(reading)
            buildNotification(context, notification, notificationId, reading)
        } catch (th: Throwable) {
            Log.stack(LOG_ID, "attach", th)
            notification
        }
    }

    private fun currentReading(): GlucoseComplicationData.Reading? =
        GlucoseComplicationData.currentReading()?.takeUnless { Notify.signalLossCovers(it.timeMillis) }

    private fun buildNotification(
        context: Context,
        notification: Notification,
        notificationId: Int,
        reading: GlucoseComplicationData.Reading?,
        statusText: String? = null,
        iconResource: Int = iconResource(context, reading, iconMode(context))
    ): Notification {
        val displayIcon = Icon.createWithResource(context, iconResource)
        val base = Notification.Builder.recoverBuilder(context, notification)
            .setSmallIcon(displayIcon)
            .build()
        val builder = NotificationCompat.Builder(context, base).setOnlyAlertOnce(true)
        val text = statusText ?: reading?.text?.takeIf { it.isNotBlank() } ?: NO_READING
        OngoingActivity.Builder(context, notificationId, builder)
            .setAnimatedIcon(displayIcon)
            .setStaticIcon(displayIcon)
            .setStatus(Status.forPart(Status.TextPart(text)))
            .setTouchIntent(mainPendingIntent(context))
            .setOngoingActivityId(notificationId)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setTitle(context.getString(R.string.app_display_name))
            .build()
            .apply(context)
        currentNotificationId = notificationId
        return builder.build().also { it.flags = it.flags or Notification.FLAG_ONGOING_EVENT }
    }

    override fun updateStatus(context: Context?, notificationId: Int) {
        context ?: return
        expiryHandler.post { refreshPostedNotification(context, notificationId) }
    }

    override fun updateStatusText(context: Context?, notificationId: Int, text: String): Boolean {
        if (context == null || text.isBlank()) return false
        // This is the signal-loss callback. Updating the status alone leaves the old icon in place.
        return refreshPostedNotification(context, notificationId, statusText = text)
    }

    @Synchronized
    private fun refreshPostedNotification(
        context: Context,
        notificationId: Int,
        statusText: String? = null
    ): Boolean {
        return try {
            val reading = if (statusText == null) currentReading() else null
            val resource = iconResource(context, reading, iconMode(context))
            val presentation = Presentation(notificationId, statusText ?: reading?.text ?: NO_READING, resource)
            if (statusText == null) {
                scheduleExpiry(reading)
                if (presentation == postedPresentation) return true
                // Keep ambient display updates and explicit loss alerts. Screen-on requests
                // read the latest value, so there is no queue of obsolete notifications.
                val display = context.getSystemService(DisplayManager::class.java)
                    ?.getDisplay(Display.DEFAULT_DISPLAY)
                if (wakeRefreshRegistered.get() && display?.state == Display.STATE_OFF) return true
            }
            val manager = context.getSystemService(NotificationManager::class.java) ?: return false
            val active = manager.activeNotifications.firstOrNull {
                it.id == notificationId && it.tag == null
            } ?: return false
            manager.notify(
                notificationId,
                buildNotification(context, active.notification, notificationId, reading, statusText, resource)
            )
            postedPresentation = presentation
            true
        } catch (th: Throwable) {
            Log.stack(LOG_ID, "refreshPostedNotification", th)
            false
        }
    }

    private fun icon(context: Context, reading: GlucoseComplicationData.Reading?, mode: Int): Icon =
        Icon.createWithResource(context, iconResource(context, reading, mode))

    private fun iconResource(context: Context, reading: GlucoseComplicationData.Reading?, mode: Int): Int =
        when {
            mode == MODE_NORMAL -> R.drawable.novalue
            reading == null -> R.drawable.wear_ongoing_unknown
            mode == MODE_VALUE -> WearOngoingIconResources.value(reading.text)
            mode == MODE_VALUE_AND_TREND -> WearOngoingIconResources.valueAndTrend(context, reading.text, reading.rate)
            else -> WearOngoingIconResources.trend(reading.rate)
        }

    private fun scheduleExpiry(reading: GlucoseComplicationData.Reading?) {
        synchronized(expiryLock) {
            expiryTask?.let { expiryHandler.removeCallbacks(it) }
            expiryTask = null
            if (reading == null) return
            val delay = (reading.expiresAt - System.currentTimeMillis() + 1L)
                .coerceAtLeast(1L)
            val task = Runnable { tk.glucodata.glucosecomplication.WearComplicationValue.updateall() }
            expiryTask = task
            expiryHandler.postDelayed(task, delay)
        }
    }

    private fun mainPendingIntent(context: Context): PendingIntent {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(context, 0, intent, flags)
    }
}
