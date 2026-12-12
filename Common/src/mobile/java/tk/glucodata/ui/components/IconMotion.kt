package tk.glucodata.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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

// A change of state plays once. Do not animate initial composition or recycled rows.
@Composable
internal fun Modifier.iconMotion(name: String, trigger: Any?, tint: Color): Modifier {
    val controls = effectControls()
    if (trigger == null || controls.iconMotion == 0) return this
    val detailed = controls.iconMotion == 2
    val glyph = remember(name) { name.removeSuffix("Filled") }
    val progress = remember(name, detailed) { Animatable(1f) }
    val last = remember(name, detailed) { mutableStateOf(trigger) }
    LaunchedEffect(trigger, progress) {
        if (last.value == trigger) return@LaunchedEffect
        last.value = trigger
        progress.snapTo(0f)
        progress.animateTo(1f, tween(48000 / controls.iconSpeed, easing = LinearEasing))
    }
    return graphicsLayer {
        val t = progress.value
        val wave = if (t >= 1f) 0f else sin(PI * t).toFloat()
        scaleX = 1f + .10f * wave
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
            "Bluetooth", "Sensors" -> alpha = 1f - .35f * wave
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
            "Bluetooth", "Sensors" -> {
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
