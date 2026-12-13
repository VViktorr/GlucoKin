package tk.glucodata.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import tk.glucodata.ui.designsystem.effectControls
import kotlin.math.PI
import kotlin.math.sin

private val paintCenters = floatArrayOf(260f, 460f, 380f, 300f, 580f, 300f, 700f, 460f)

// Observe the initial pass without consuming the gesture from a button or a scrolling list.
@Composable
internal fun AppIcon(
    imageVector: ImageVector, contentDescription: String?, modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current
) {
    androidx.compose.material3.Icon(imageVector, contentDescription,
        modifier.iconMotion(imageVector.name, null, tint), tint)
}

@Composable
internal fun Modifier.iconMotion(name: String, trigger: Any?, tint: Color): Modifier {
    val controls = effectControls()
    if (controls.iconMotion == 0) return this
    val detailed = controls.iconMotion == 2
    val glyph = remember(name) { name.removeSuffix("Filled") }
    val progress = remember(name) { Animatable(1f) }
    var tap by remember(name) { mutableIntStateOf(0) }
    val observed = if (trigger != null) this else pointerInput(name) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            tap++
        }
    }
    LaunchedEffect(progress, trigger, tap, detailed, controls.iconSpeed) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(58000 / controls.iconSpeed, easing = LinearEasing))
    }
    val direction = if ((glyph.hashCode() and 1) == 0) 1f else -1f
    return observed.graphicsLayer {
        val t = progress.value
        val wave = if (t >= 1f) 0f else sin(PI * t).toFloat()
        scaleX = 1f + (if (detailed) .16f else .12f) * wave
        scaleY = scaleX
        translationX = 0f
        translationY = 0f
        rotationZ = 0f
        alpha = 1f
        if (detailed) when (glyph) {
            "AddAlert", "NotificationsActive", "Notifications", "Alarm" ->
                rotationZ = 24f * wave * sin(PI * 4 * t).toFloat()
            "Settings", "SettingsAccessibility", "Refresh" -> rotationZ = 42f * wave
            "Palette", "DarkMode", "LightMode" -> rotationZ = -25f * wave
            "Medication", "Pill" -> {
                translationY = -size.height * .09f * wave
                rotationZ = 18f * wave
            }
            "Vaccines" -> {
                scaleX = 1f - .16f * wave
                scaleY = scaleX
                translationY = -size.height * .08f * wave
            }
            "Bluetooth", "Sensors", "BluetoothConnected", "BluetoothSearching", "Wifi", "Nfc" ->
                alpha = 1f - .35f * wave
            "ArrowBack", "FirstPage", "KeyboardArrowLeft", "Backspace" -> translationX = -size.width * .20f * wave
            "ArrowForward", "ChevronRight", "LastPage", "KeyboardArrowRight", "Send", "ArrowRightAlt" ->
                translationX = size.width * .20f * wave
            "Download", "CloudDownload", "FileDownload", "ExpandMore", "ArrowDownward", "ArrowDropDown",
            "TrendingDown", "MobileArrowDown", "WaterDrop" -> translationY = size.height * .19f * wave
            "Upload", "CloudUpload", "FileUpload", "ExpandLess", "ArrowUpward", "ArrowDropUp",
            "TrendingUp", "Backup", "OpenInNew" -> translationY = -size.height * .19f * wave
            "Sync", "Autorenew", "Repeat", "RestartAlt", "Restore", "History", "Update" ->
                rotationZ = 75f * wave
            "Add", "AddCircle", "Close", "ClearAll" -> rotationZ = 45f * wave
            "Vibration", "VolumeUp", "NotificationsPaused", "AlarmOff", "Snooze", "Doorbell" ->
                translationX = size.width * .13f * wave * sin(PI * 8 * t).toFloat()
            "Edit", "EditNote", "Search", "ContentCopy", "Share" -> {
                translationX = size.width * .14f * wave
                translationY = -size.height * .14f * wave
                rotationZ = -12f * wave
            }
            "BarChart", "Analytics", "AreaChart", "Timeline", "ShowChart", "Insights" -> {
                scaleY = 1f - .32f * wave
                translationY = size.height * .16f * wave
            }
            "Check", "CheckCircle", "DoneAll", "Save", "VerifiedUser" -> {
                scaleX = 1f + .22f * wave
                scaleY = scaleX
            }
            else -> {
                translationY = -size.height * .11f * wave
                rotationZ = direction * 13f * wave * sin(PI * 2 * t).toFloat()
            }
        }
    }.drawWithContent {
        val t = progress.value
        if (!detailed || t >= 1f) {
            drawContent()
            return@drawWithContent
        }
        val pulse = sin(PI * t).toFloat()
        val w = size.width
        val h = size.height
        // Material Symbols use a 960-unit viewport. Only clip the needle,
        // keeping the syringe body and the vial on the right unchanged.
        if (glyph == "Vaccines") {
            val x = w * 280f / 960f
            val base = h * 680f / 960f
            val extension = (t / .46f).coerceIn(0f, 1f)
            val tip = base + h * (.16f + .07f * extension - .10f * sin(PI * extension).toFloat())
            clipRect(bottom = base) { this@drawWithContent.drawContent() }
            clipRect(left = w * .5f, top = base) { this@drawWithContent.drawContent() }
            drawLine(tint, Offset(x, base), Offset(x, tip - w / 24f), w / 12f, StrokeCap.Round)
            val fall = ((t - .40f) / .60f).coerceIn(0f, 1f)
            val radius = w * .066f * sin(PI * fall).toFloat()
            if (radius > 0f) {
                val y = tip + h * (.025f + .17f * fall * fall)
                val drop = Path().apply {
                    moveTo(x, y)
                    cubicTo(x + 2f * radius, y + 3f * radius, x - 2f * radius, y + 3f * radius, x, y)
                    close()
                }
                drawPath(drop, tint)
            }
            return@drawWithContent
        }
        drawContent()
        when (glyph) {
            "Palette" -> {
                for (i in 0..3) {
                    val phase = ((t - i * .08f) / .76f).coerceIn(0f, 1f)
                    if (phase > 0f && phase < 1f) {
                        val color = Color.hsv((i * 82f + phase * 110f) % 360f, .78f, .98f)
                        drawCircle(color, w * .064f * sin(PI * phase).toFloat(),
                            Offset(w * paintCenters[2 * i] / 960f, h * paintCenters[2 * i + 1] / 960f))
                    }
                }
            }
            "Medication", "Pill" -> {
                val pivot = Offset(w * .80f, h * (.78f - .42f * pulse))
                val r = w * .092f * pulse
                if (r > 0f) rotate(180f * t - 35f, pivot) {
                    drawRoundRect(tint, pivot - Offset(1.7f * r, r), Size(3.4f * r, 2f * r), CornerRadius(r))
                    drawLine(if (tint.red + tint.green + tint.blue > 1.5f) Color.Black else Color.White,
                        pivot - Offset(0f, r), pivot + Offset(0f, r), r * .32f)
                }
            }
            "Bluetooth", "Sensors", "BluetoothConnected", "BluetoothSearching", "Wifi", "Nfc" -> {
                for (i in 0..1) {
                    val phase = ((t - i * .24f) / .76f).coerceIn(0f, 1f)
                    if (phase > 0f && phase < 1f) {
                        val radius = w * (.28f + phase * .26f)
                        val ink = tint.copy(alpha = tint.alpha * sin(PI * phase).toFloat() * .8f)
                        for (side in 0..1) {
                            val start = side * 180f - 42f
                            drawArc(ink, start, 84f, false, center - Offset(radius, radius),
                                Size(radius * 2f, radius * 2f), style = Stroke(w * .045f, cap = StrokeCap.Round))
                        }
                    }
                }
            }
        }
    }
}
