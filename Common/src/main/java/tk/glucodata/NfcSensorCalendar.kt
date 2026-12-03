package tk.glucodata

import android.app.Activity
import android.content.Intent
import android.provider.CalendarContract
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.Toast
import tk.glucodata.settings.Settings

internal object NfcSensorCalendar {
    @JvmStatic
    fun show(activity: Activity, status: Int, serial: String?, accountId: Long): Int {
        if (!ScanNfcV.askcalendar) return status
        val waitMinutes = if ((status and 0xff) == 5) status shr 8 else 0
        val message = if (waitMinutes > 0) {
            "${activity.getString(R.string.sensor)} $serial${activity.getString(R.string.ready_in)}" +
                "$waitMinutes ${activity.getString(R.string.minutes)}"
        } else {
            activity.getString(R.string.ready_for_use)
        }
        val sensorEndData = Natives.getSensorEndData(serial)
        showSensor(activity, message, serial, accountId, (sensorEndData and 0xffffffffL) * 1_000L, sensorEndData shr 32 != 0L)
        return 0
    }

    fun showManaged(
        activity: Activity,
        serial: String,
        waitMinutes: Long,
        startTimeMs: Long,
        endTime: Long,
        accountId: Long,
        activated: Boolean
    ): Int {
        if (!ScanNfcV.askcalendar) return 0
        val message = if (waitMinutes > 0) {
            "${activity.getString(R.string.sensor)} $serial${activity.getString(R.string.ready_in)}" +
                "$waitMinutes ${activity.getString(R.string.minutes)}"
        } else {
            activity.getString(R.string.ready_for_use)
        }
        showSensor(activity, message, serial, accountId, endTime, activated, if (activated) startTimeMs / 1000L else null)
        return 0
    }

    private fun showSensor(
        activity: Activity,
        message: String,
        serial: String?,
        accountId: Long,
        endTime: Long,
        calendarChecked: Boolean,
        activationTime: Long? = Natives.laststarttime()
    ) {
        if (!Applic.isWearable && activationTime != null) {
            XInfuus.sendSensorActivateBroadcast(activity, serial, activationTime)
        }
        val padding = activity.resources.displayMetrics.widthPixels / 30
        if (Log.doLog) Log.i(TAG, "newsensor $serial")

        activity.runOnUiThread {
            val nameLabel = util.getlabel(activity, serial)
            nameLabel.setTextSize(TypedValue.COMPLEX_UNIT_PX, Applic.largefontsize)
            val messageLabel = util.getlabel(activity, message)
            if (!Applic.isWearable) messageLabel.setTextSize(TypedValue.COMPLEX_UNIT_PX, Applic.largefontsize)

            val stillInUse = endTime > System.currentTimeMillis()
            val calendarOption = CheckBox(activity).apply {
                setPadding(0, padding, 0, padding)
                isChecked = calendarChecked
                setText(R.string.addsensorenddate)
                if (!stillInUse) visibility = View.GONE
            }
            val ok = util.getbutton(activity, R.string.ok)
            val layout = Layout(
                activity,
                { _, width, height -> intArrayOf(width, height) },
                arrayOf<View>(nameLabel),
                arrayOf<View>(messageLabel),
                arrayOf<View>(calendarOption),
                arrayOf<View>(ok),
            )
            ok.setOnClickListener {
                Settings.removeContentView(layout)
                if (stillInUse && calendarOption.isChecked) {
                    openCalendar(activity, serial, endTime, accountId)
                } else {
                    ScanNfcV.askcalendar = false
                }
            }
            layout.setPadding(padding, padding, padding, padding)
            layout.setBackgroundColor(Applic.backgroundcolor)
            OverlayInsets.apply(layout, padding)
            val params = FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { gravity = Gravity.CENTER }
            activity.addContentView(layout, params)
        }
    }

    private fun openCalendar(activity: Activity, serial: String?, endTime: Long, accountId: Long) {
        try {
            val account = if (accountId > 0L) {
                "\n${activity.getString(R.string.libreview_account_id)}: $accountId"
            } else {
                ""
            }
            val description = "${activity.getString(R.string.sensor)} $serial${activity.getString(R.string.endstime)}$account"
            val intent = Intent(Intent.ACTION_INSERT)
                .putExtra(CalendarContract.Events.TITLE, "${activity.getString(R.string.enddatesensor)}$serial")
                .putExtra(CalendarContract.Events.DESCRIPTION, description)
                .setData(CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, endTime)
                .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endTime + 1_000L)
            if (Log.doLog) Log.i(TAG, "start calendar app")
            activity.startActivity(intent)
            ScanNfcV.askcalendar = false
        } catch (error: Throwable) {
            val message = error.message ?: "Exception"
            Log.stack(TAG, message, error)
            Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
        }
    }

    private const val TAG = "ScanNfcV"
}
