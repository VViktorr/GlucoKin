package tk.glucodata.ui

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import tk.glucodata.Applic

internal object GlucoseChartDots {
    private const val KEY = "dashboard_glucose_chart_dots"
    private const val SIZE_KEY = "dashboard_glucose_chart_dot_scale"
    private const val DEFAULT_SCALE = 1f
    val scaleRange = 0.5f..2f

    private val preferences by lazy {
        Applic.app.getSharedPreferences("tk.glucodata_preferences", Context.MODE_PRIVATE)
    }
    private const val STREAM_KEY = "dashboard_glucose_chart_stream_dots"
    private const val HISTORY_KEY = "dashboard_glucose_chart_history_dots"
    private val streamState by lazy { mutableStateOf(preferences.getBoolean(STREAM_KEY, preferences.getBoolean(KEY, false))) }
    private val historyState by lazy { mutableStateOf(preferences.getBoolean(HISTORY_KEY, preferences.getBoolean(KEY, false))) }
    private val scaleState by lazy {
        mutableStateOf(preferences.getFloat(SIZE_KEY, DEFAULT_SCALE).coerceIn(scaleRange))
    }
    val streamEnabled: Boolean get() = streamState.value
    val historyEnabled: Boolean get() = historyState.value
    val enabled: Boolean get() = streamEnabled || historyEnabled

    fun forLane(isSensorHistory: Boolean): Boolean =
        if (isSensorHistory) historyEnabled else streamEnabled
    val scale: Float get() = scaleState.value

    private val widthState by lazy { mutableStateOf(preferences.getFloat("chart_line_width", 1f).coerceIn(scaleRange)) }
    private val gridState by lazy { mutableStateOf(preferences.getFloat("chart_grid_contrast", 1f).coerceIn(scaleRange)) }
    val lineWidth get() = widthState.value
    val gridContrast get() = gridState.value

    fun setWidth(value: Float) {
        widthState.value = value.coerceIn(scaleRange)
        preferences.edit().putFloat("chart_line_width", lineWidth).apply()
    }

    fun setGrid(value: Float) {
        gridState.value = value.coerceIn(scaleRange)
        preferences.edit().putFloat("chart_grid_contrast", gridContrast).apply()
    }

    fun setStream(enabled: Boolean) {
        preferences.edit().putBoolean(STREAM_KEY, enabled).apply()
        streamState.value = enabled
    }

    fun setHistory(enabled: Boolean) {
        preferences.edit().putBoolean(HISTORY_KEY, enabled).apply()
        historyState.value = enabled
    }

    fun setScale(scale: Float) {
        val clamped = scale.coerceIn(scaleRange)
        preferences.edit().putFloat(SIZE_KEY, clamped).apply()
        scaleState.value = clamped
    }
}
