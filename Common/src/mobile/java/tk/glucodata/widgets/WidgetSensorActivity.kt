package tk.glucodata.widgets

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tk.glucodata.R
import tk.glucodata.SensorIdentity
import tk.glucodata.SensorVisuals
import tk.glucodata.widget.ExpressiveAppWidget
import tk.glucodata.widget.ExpressiveWidgetReceiver

// Launcher IDs are local to this installation. Never copy them with appearance settings.
internal object WidgetSensorSelection {
    private fun prefs(context: Context) =
        context.getSharedPreferences("widget_sensor_instances", Context.MODE_PRIVATE)

    fun get(context: Context, id: Int): String? = prefs(context).getString(id.toString(), null)

    fun save(context: Context, id: Int, serial: String?) {
        prefs(context).edit().putString(id.toString(), serial).apply()
        WidgetConfigStore.invalidateWidgetState()
    }

    fun remove(context: Context, id: Int) {
        prefs(context).edit().remove(id.toString()).apply()
    }
}

class WidgetSensorActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(RESULT_CANCELED, result)
        val manager = AppWidgetManager.getInstance(this)
        val provider = manager.getAppWidgetInfo(id)?.provider
        val chart = provider == ComponentName(this, ExpressiveWidgetReceiver::class.java)
        if (!chart && provider != ComponentName(this, ClockWeatherWidget::class.java)) {
            finish()
            return
        }

        setTitle(R.string.widget_sensor_pick)
        val list = ListView(this).apply { choiceMode = ListView.CHOICE_MODE_SINGLE }
        setContentView(list)
        val app = applicationContext
        lifecycleScope.launch {
            val sensors = withContext(Dispatchers.IO) { WidgetDataSource.sensorOrder() }
            val colors = SensorVisuals.distinctColorArgbs(sensors)
            val labels = mutableListOf<CharSequence>(getString(R.string.widget_sensor_follow))
            sensors.forEachIndexed { index, serial ->
                labels.add(SpannableString("●  $serial").apply {
                    setSpan(ForegroundColorSpan(colors[index]), 0, 1, 0)
                })
            }
            list.adapter = ArrayAdapter(this@WidgetSensorActivity,
                android.R.layout.simple_list_item_single_choice, labels)
            val previous = WidgetSensorSelection.get(app, id)
            val selected = if (previous == null) 0 else
                sensors.indexOfFirst { SensorIdentity.matches(it, previous) }.let { if (it < 0) -1 else it + 1 }
            if (selected >= 0) list.setItemChecked(selected, true)
            list.setOnItemClickListener { _, _, position, _ ->
                if (!list.isEnabled) return@setOnItemClickListener
                list.isEnabled = false
                WidgetSensorSelection.save(app, id, sensors.getOrNull(position - 1))
                if (chart) {
                    lifecycleScope.launch {
                        try {
                            val glanceId = GlanceAppWidgetManager(app).getGlanceIdBy(id)
                            ExpressiveAppWidget().update(app, glanceId)
                            setResult(RESULT_OK, result)
                            finish()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            WidgetSensorSelection.save(app, id, previous)
                            tk.glucodata.Log.stack("WidgetSensor", "update", error)
                            list.clearChoices()
                            if (selected >= 0) list.setItemChecked(selected, true)
                            list.isEnabled = true
                            Toast.makeText(app, R.string.widget_sensor_error, Toast.LENGTH_SHORT).show()
                        }
                    }
                } else {
                    WidgetUpdater.update(app, WidgetKind.CLOCK_WEATHER, intArrayOf(id)) {
                        runOnUiThread {
                            setResult(RESULT_OK, result)
                            finish()
                        }
                    }
                }
            }
        }
    }
}
