package tk.glucodata.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.widget.RemoteViews
import java.util.concurrent.Executors
import tk.glucodata.GlucoseUpdateBroadcaster
import tk.glucodata.Log
import tk.glucodata.R

class LockGlucoseWidget : LockWidgetProvider(false)
class LockGlucoseChartWidget : LockWidgetProvider(true)

abstract class LockWidgetProvider(private val wide: Boolean) : AppWidgetProvider() {
    private companion object {
        val worker = Executors.newSingleThreadExecutor()
        const val WINDOW = 60 * 60_000L
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != GlucoseUpdateBroadcaster.ACTION_GLUCOSE_UPDATE) {
            super.onReceive(context, intent)
            return
        }
        val manager = AppWidgetManager.getInstance(context)
        onUpdate(context, manager, manager.getAppWidgetIds(ComponentName(context, javaClass)))
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return
        val pending = goAsync()
        val app = context.applicationContext
        worker.execute {
            try {
                val data = WidgetDataSource.forSensor(app, WINDOW, null)
                val renderer = WidgetRenderer(app)
                val views = RemoteViews(app.packageName, R.layout.lock_glucose)
                views.setImageViewBitmap(R.id.lock_glucose_image, render(renderer, data))
                views.setContentDescription(R.id.lock_glucose_image,
                    if (data.hasFreshReading) renderer.describe(data) else "—")
                manager.updateAppWidget(ids, views)
            } catch (e: Exception) {
                Log.stack("LockWidget", "refresh", e)
                // Never retain an old number after a failed read.
                runCatching { manager.updateAppWidget(ids, RemoteViews(app.packageName, R.layout.lock_glucose)) }
            } finally {
                pending?.finish()
            }
        }
    }

    private fun render(renderer: WidgetRenderer, data: WidgetSnapshot): Bitmap {
        val image = Bitmap.createBitmap(if (wide) 448 else 200, 200, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            setShadowLayer(5f, 0f, 2f, Color.BLACK)
        }
        fun label(text: String, x: Float, y: Float, width: Float, size: Float) {
            pen.textSize = size
            val measured = pen.measureText(text)
            if (measured > width) pen.textSize = size * width / measured
            canvas.drawText(text, x, y - (pen.ascent() + pen.descent()) / 2f, pen)
        }
        if (!data.hasFreshReading) {
            label("—", image.width / 2f, 100f, 180f, 84f)
            return image
        }
        val arrow = data.rate.isFinite()
        val delta = if (wide) data.delta else null
        label(data.valueText, 100f, if (arrow || delta != null) 65f else 100f, 184f, 90f)
        if (arrow) renderer.drawTrendArrow(canvas, if (delta == null) 100f else 40f,
            151f, 70f, data.rate, Color.WHITE, data.isMmol)
        if (delta != null) label(renderer.deltaText(delta, data.isMmol),
            if (arrow) 138f else 100f, 151f, 114f, 48f)
        if (wide) drawHistory(canvas, pen, data)
        return image
    }

    private fun drawHistory(canvas: Canvas, pen: Paint, data: WidgetSnapshot) {
        val start = data.now - WINDOW
        val points = data.history.filter {
            it.timestamp in start..data.now && it.value.isFinite() && it.value > 0f
        }.sortedBy { it.timestamp }
        if (points.size < 2) return
        val low = minOf(data.range.low, points.minOf { it.value })
        val high = maxOf(data.range.high, points.maxOf { it.value })
        val span = (high - low).coerceAtLeast(0.1f)
        fun x(time: Long) = 220f + 212f * (time - start) / WINDOW
        fun y(value: Float) = 168f - 136f * (value - low) / span
        pen.strokeWidth = 8f
        pen.strokeCap = Paint.Cap.ROUND
        points.zipWithNext { a, b ->
            if (b.timestamp - a.timestamp in 1L..600_000L) {
                canvas.drawLine(x(a.timestamp), y(a.value), x(b.timestamp), y(b.value), pen)
            }
        }
    }
}
