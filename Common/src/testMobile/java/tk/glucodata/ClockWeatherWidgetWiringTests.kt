package tk.glucodata

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockWeatherWidgetWiringTests {
    private val root = generateSequence(File(System.getProperty("user.dir") ?: ".").absoluteFile) { it.parentFile }
        .map { if (File(it, "src/mobile").isDirectory) it else File(it, "Common") }
        .first { File(it, "src/mobile/java/tk/glucodata/widgets/WidgetRenderer.kt").isFile }

    private fun mobile(path: String) = File(root, "src/mobile/$path").readText()

    @Test
    fun clockAndChartWidgetsShareTheBitmapHeader() {
        val header = mobile("java/tk/glucodata/widgets/ClockWeatherWidgetViews.kt")
        val renderer = mobile("java/tk/glucodata/widgets/WidgetRenderer.kt")
        val updater = mobile("java/tk/glucodata/widgets/WidgetUpdater.kt")
        val chart = mobile("java/tk/glucodata/widget/ExpressiveAppWidget.kt")
        assertTrue(header.contains("R.layout.home_widget"))
        assertTrue(header.contains("renderer.renderClockHeader"))
        assertTrue(renderer.contains("EEEE, d MMMM"))
        assertTrue(updater.contains("ClockWeatherWidgetViews.create"))
        assertTrue(chart.contains("ClockWeatherWidgetViews.create"))
    }

    @Test
    fun weatherIsNearClockAndGlucoseIsOnRight() {
        val renderer = mobile("java/tk/glucodata/widgets/WidgetRenderer.kt")
        assertTrue(renderer.contains("weatherCenterX = w * .44f - c.weatherShiftDp * pxPerDp"))
        assertTrue(renderer.contains("rightStart = if (hasWeather) w * .68f + 8f * pxPerDp else w * .50f"))
        assertTrue(renderer.contains("text(value, rightStart, w - endPadding"))
        val start = renderer.indexOf("private fun drawClockWeather")
        val end = renderer.indexOf("private fun drawRange", start)
        assertTrue(start >= 0 && end > start)
        val body = renderer.substring(start, end)
        assertTrue(!body.contains("SimpleDateFormat"))
        assertTrue(!body.contains("timeText"))
    }

    @Test
    fun clockGlucoseAndWeatherSizingControlsAreAvailable() {
        val config = mobile("java/tk/glucodata/widgets/WidgetConfig.kt")
        val screen = mobile("java/tk/glucodata/widgets/WidgetSettingsScreen.kt")
        assertTrue(config.contains("timeScale"))
        assertTrue(config.contains("glucoseScale"))
        assertTrue(config.contains("weatherScale"))
        assertTrue(config.contains("weatherShiftDp"))
        assertTrue(screen.contains("widget_clock_glucose_size_value"))
        assertTrue(screen.contains("widget_clock_detail_size_value"))
        assertTrue(screen.contains("widget_glucose_size_value"))
        assertTrue(screen.contains("widget_weather_size_value"))
        assertTrue(screen.contains("widget_weather_shift_value"))
    }
}
