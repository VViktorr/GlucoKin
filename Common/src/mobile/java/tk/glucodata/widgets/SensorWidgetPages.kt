package tk.glucodata.widgets

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.TypedValue
import android.widget.RemoteViews
import kotlin.math.roundToInt
import tk.glucodata.MainActivity
import tk.glucodata.NotificationChartDrawer
import tk.glucodata.R
import tk.glucodata.WidgetAppearance

/** Each launcher widget scrolls its own list without layering sensor readings. */
internal object SensorWidgetPages {
    fun scrollable(
        context: Context,
        pages: List<WidgetSnapshot>,
        heightDp: Float,
        render: (WidgetSnapshot) -> RemoteViews
    ): RemoteViews {
        val items = RemoteViews.RemoteCollectionItems.Builder()
            .setHasStableIds(true)
            .setViewTypeCount(1)
        for (page in pages) {
            val item = render(page)
            // ListView measures rows with unbounded height. Size the image in launcher
            // dp so bitmap downsampling cannot shrink the row or expose the next reading.
            item.setViewLayoutHeight(
                R.id.home_widget_image, heightDp.coerceAtLeast(1f), TypedValue.COMPLEX_UNIT_DIP
            )
            item.setOnClickFillInIntent(R.id.home_widget_root, Intent())
            val key = requireNotNull(page.sensorSerial).fold(17L) { h, ch -> 31L * h + ch.code }
            items.addItem(key, item)
        }
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val tap = PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE)
        return RemoteViews(context.packageName, R.layout.sensor_widget_pages).apply {
            setPendingIntentTemplate(R.id.sensor_widget_pages, tap)
            setRemoteAdapter(R.id.sensor_widget_pages, items.build())
        }
    }

    // One collection item owns both bitmaps so a swipe cannot leave the old chart in place.
    fun chartPage(
        context: Context, chartContext: Context, page: WidgetSnapshot, config: WidgetConfig,
        weather: WidgetWeather?, width: Float, height: Float, headerHeight: Float,
        chartHeight: Float, px: Float
    ): RemoteViews {
        val renderer = WidgetRenderer(context)
        val w = (width * px).roundToInt().coerceAtLeast(1)
        val h = (height * px).roundToInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val radius = config.cornerRadiusDp.coerceIn(0, 24) * px
        val bounds = RectF(0f, 0f, w.toFloat(), h.toFloat())
        canvas.clipPath(Path().apply { addRoundRect(bounds, radius, radius, Path.Direction.CW) })
        val background = when (config.background) {
            WidgetBackground.TRANSPARENT -> null
            WidgetBackground.SURFACE -> WidgetAppearance.surface(
                config.renderSkin, (context.resources.configuration.uiMode and 0x30) == 0x20
            )
            WidgetBackground.RANGE -> NotificationChartDrawer.getGlucoseColor(
                context, page.current?.primaryValue ?: 0f, page.isMmol
            )
        }
        if (background != null) {
            canvas.drawColor(Color.argb((config.opacity * 255f / 100f).roundToInt().coerceIn(0, 255),
                Color.red(background), Color.green(background), Color.blue(background)))
        }
        val header = renderer.renderClockHeader(config, page, width, headerHeight, px, weather,
            false, page.current?.fullFormatted ?: page.valueText, true)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(header, null, RectF(0f, 0f, w.toFloat(), headerHeight * px), paint)
        if (page.history.size >= 2 && chartHeight >= 60f) {
            val chart = NotificationChartDrawer.drawWidgetChart(
                chartContext, page.history, w, (chartHeight * px).roundToInt().coerceAtLeast(1),
                page.isMmol, page.viewMode, config.showTargetBand, page.hasCalibration,
                page.sensorSerial, config.graphHours * 3_600_000L
            )
            if (chart != null) {
                val area = RectF(0f, h - chartHeight * px, w.toFloat(), h.toFloat())
                canvas.clipPath(Path().apply { addRoundRect(area, radius, radius, Path.Direction.CW) })
                canvas.drawBitmap(chart, null, area, paint)
            }
        }
        return RemoteViews(context.packageName, R.layout.home_widget).apply {
            setImageViewBitmap(R.id.home_widget_image, bitmap)
            setContentDescription(R.id.home_widget_image, renderer.describe(page))
        }
    }
}
