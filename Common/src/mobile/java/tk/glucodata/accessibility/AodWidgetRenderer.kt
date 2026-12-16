package tk.glucodata.accessibility

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.roundToInt
import tk.glucodata.NotificationChartDrawer
import tk.glucodata.WidgetAppearance
import tk.glucodata.widget.ChartWidgetSizing
import tk.glucodata.widgets.*

internal object AodWidgetRenderer {
    val revision = WidgetConfigStore.revision

    private fun kind(style: String) = when (style) {
        "RANGE" -> WidgetSettingsKind.RANGE
        "CLOCK_WEATHER" -> WidgetSettingsKind.CLOCK_WEATHER
        "CHART" -> WidgetSettingsKind.CHART
        else -> null
    }

    fun supports(style: String) = kind(style) != null

    // Fetch separately so a slow weather connection never delays a glucose update.
    fun refreshWeather(context: Context, style: String): Boolean {
        val selected = kind(style) ?: return false
        if (!selected.hasWeather || !WidgetConfigStore.renderConfig(context, selected).showWeather ||
            !WidgetWeatherSource.needsRefresh(context)) return false
        val before = WidgetWeatherSource.cached(context)?.observedAt ?: 0L
        return (WidgetWeatherSource.load(context)?.observedAt ?: 0L) > before
    }

    fun render(app: Context, style: String, light: Boolean): Bitmap? {
        val selected = kind(style) ?: return null
        val config = WidgetConfigStore.renderConfig(app, selected)
        val night = light || config.renderSkin == "AMOLED"
        val context = app.createConfigurationContext(Configuration(app.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                (if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
        })
        val metrics = context.resources.displayMetrics
        val px = metrics.density.coerceAtLeast(1f)
        val width = (metrics.widthPixels / px - 32f).coerceIn(120f, 440f)
        val window = selected.widgetKind?.let { WidgetUpdater.historyWindow(it, config) }
            ?: config.graphHours * 3_600_000L
        val page = WidgetDataSource.forSensor(app, window, null)
        val weather = if (selected.hasWeather && config.showWeather) WidgetWeatherSource.cached(app) else null
        val renderer = WidgetRenderer(context)
        if (selected == WidgetSettingsKind.RANGE) {
            return renderer.render(WidgetKind.RANGE, config, page, width, WidgetKind.RANGE.defaultHeightDp, px)
        }
        if (selected == WidgetSettingsKind.CLOCK_WEATHER) {
            return renderer.renderClockHeader(config, page, width, WidgetKind.CLOCK_WEATHER.defaultHeightDp,
                px, weather, true, page.valueText, false)
        }

        val height = 224f
        val headerHeight = ChartWidgetSizing.headerHeightDp(height, config, context.resources.configuration.fontScale)
        val chartHeight = ChartWidgetSizing.chartHeightDp(height, headerHeight)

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
            WidgetBackground.RANGE -> if (!page.hasFreshReading) null else NotificationChartDrawer.getGlucoseColor(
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
                context, page.history, w, (chartHeight * px).roundToInt().coerceAtLeast(1),
                page.isMmol, page.viewMode, config.showTargetBand, page.hasCalibration,
                page.sensorSerial, config.graphHours * 3_600_000L
            )
            if (chart != null) {
                val area = RectF(0f, h - chartHeight * px, w.toFloat(), h.toFloat())
                canvas.clipPath(Path().apply { addRoundRect(area, radius, radius, Path.Direction.CW) })
                canvas.drawBitmap(chart, null, area, paint)
            }
        }

        return bitmap
    }
}
