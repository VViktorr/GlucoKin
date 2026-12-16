package tk.glucodata.accessibility

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.flow.emptyFlow

// The phone widget renderers aren't packaged in Wear OS.
internal object AodWidgetRenderer {
    val revision = emptyFlow<Long>()
    fun supports(style: String) = false
    fun render(context: Context, style: String, light: Boolean): Bitmap? = null
    fun refreshWeather(context: Context, style: String) = false
}
