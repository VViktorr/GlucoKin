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
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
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
internal fun Modifier.iconMotion(name: String, trigger: Any?, tint: Color, controlMark: Boolean = false): Modifier {
    val controls = effectControls()
    if (controls.iconMotion == 0) return this
    val detailed = controls.iconMotion == 2
    val speed = if (controlMark) controls.controlSpeed else controls.iconSpeed
    val glyph = remember(name) { name.removeSuffix("Filled") }
    val progress = remember(name) { Animatable(1f) }
    var tap by remember(name) { mutableIntStateOf(0) }
    val observed = if (trigger != null) this else pointerInput(name) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            tap++
        }
    }
    LaunchedEffect(progress, trigger, tap, detailed, speed) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(58000 / speed, easing = LinearEasing))
    }
    val motion = remember(glyph) { motionFor(glyph) }
    val divider = remember(motion) {
        when (motion) {
            GlyphMotion.Exchange, GlyphMotion.Vertical, GlyphMotion.Tray, GlyphMotion.Page,
            GlyphMotion.External, GlyphMotion.Phone, GlyphMotion.Cloud, GlyphMotion.Hands,
            GlyphMotion.Details, GlyphMotion.Actions, GlyphMotion.Marks, GlyphMotion.Connections,
            GlyphMotion.Custom, GlyphMotion.Gauge, GlyphMotion.Lid -> Path()
            else -> null
        }
    }
    return observed.graphicsLayer {
        val t = progress.value
        val wave = if (t >= 1f) 0f else sin(PI * t).toFloat()
        scaleX = if (detailed) 1f else 1f + .12f * wave
        scaleY = scaleX
        translationX = 0f
        translationY = 0f
        rotationZ = 0f
        compositingStrategy = if (detailed && t < 1f &&
            (motion == GlyphMotion.Draw || motion == GlyphMotion.Scan || motion == GlyphMotion.Reveal))
            androidx.compose.ui.graphics.CompositingStrategy.Offscreen else androidx.compose.ui.graphics.CompositingStrategy.Auto
        alpha = 1f
        val dx = size.width * wave
        val dy = size.height * wave
        if (detailed) when (motion) {
            GlyphMotion.Forward -> translationX = .22f * dx
            GlyphMotion.Back -> translationX = -.22f * dx
            GlyphMotion.Up -> translationY = -.20f * dy
            GlyphMotion.Down -> translationY = .20f * dy
            GlyphMotion.Rise, GlyphMotion.Fall -> {
                translationX = .16f * dx
                translationY = (if (motion == GlyphMotion.Rise) -.16f else .16f) * dy
            }
            GlyphMotion.Spin -> rotationZ = 360f * t * t * (3f - 2f * t)
            GlyphMotion.Ring -> {
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(.5f, .22f)
                rotationZ = 22f * wave * sin(PI * 4 * t).toFloat()
            }
            GlyphMotion.Vibrate -> translationX = dx * .10f * sin(PI * 8 * t).toFloat()
            GlyphMotion.Lift -> if (glyph != "Vaccines") translationY = -.10f * dy
            GlyphMotion.Drop -> {
                translationY = .15f * dy
                scaleY = 1f + .10f * wave
                scaleX = 1f - .10f * wave
            }
            GlyphMotion.Lens -> {
                translationX = dx * .18f * sin(PI * 2 * t).toFloat()
                translationY = -.14f * dy
            }
            GlyphMotion.Pen -> {
                translationX = size.width * .15f * sin(PI * 2 * t).toFloat()
                translationY = -.12f * dy * sin(PI * 6 * t).toFloat()
            }
            GlyphMotion.Blink -> scaleY = 1f - .87f * wave * wave * wave
            GlyphMotion.Time -> rotationZ = 360f * t
            GlyphMotion.Grow -> {
                scaleX = 1f + .22f * wave
                scaleY = scaleX
            }
            GlyphMotion.Diagonal -> {
                scaleX = 1f + .18f * wave
                scaleY = scaleX
            }
            GlyphMotion.Split -> scaleX = 1f - .28f * wave
            GlyphMotion.Expand -> {
                scaleX = 1f + .15f * wave
                scaleY = 1f + .15f * wave
                translationY = -.07f * dy
            }
            else -> Unit // Parts animated in the drawing pass below.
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

        // Slice along gaps in the glyph. The original vector, tint and hit area stay intact.
        when (motion) {
            GlyphMotion.Connections -> return@drawWithContent drawConnection(glyph, t, pulse, tint, requireNotNull(divider))
            GlyphMotion.Custom -> return@drawWithContent drawCustomGlyph(glyph, t, pulse, tint, requireNotNull(divider))
            GlyphMotion.Details -> return@drawWithContent drawSymbolDetails(glyph, t, pulse, tint, requireNotNull(divider))
            GlyphMotion.Actions -> return@drawWithContent drawSymbolAction(glyph, t, pulse, tint, requireNotNull(divider))
            GlyphMotion.Marks -> return@drawWithContent drawSymbolMark(glyph, name.endsWith("Filled"), t, pulse, tint, requireNotNull(divider))
            GlyphMotion.Tray, GlyphMotion.Page, GlyphMotion.External, GlyphMotion.Phone,
            GlyphMotion.Cloud, GlyphMotion.Hands, GlyphMotion.Gauge, GlyphMotion.Lid -> {
                drawMovingPart(motion, glyph, pulse, requireNotNull(divider))
                return@drawWithContent
            }
            GlyphMotion.Exchange, GlyphMotion.Vertical -> {
                // Both arrowheads extend beyond the centre line. Keep each with its shaft.
                val horizontal = motion == GlyphMotion.Exchange
                val mask = requireNotNull(divider)
                mask.reset()
                mask.moveTo(0f, 0f)
                mask.lineTo(w, 0f)
                when {
                    horizontal -> {
                        mask.lineTo(w, h * .58f)
                        mask.lineTo(w * .5f, h * .58f)
                        mask.lineTo(w * .5f, h * .42f)
                        mask.lineTo(0f, h * .42f)
                    }
                    glyph == "UnfoldMore" -> {
                        mask.lineTo(w, h * .5f)
                        mask.lineTo(0f, h * .5f)
                    }
                    else -> {
                        mask.lineTo(w, h * .42f)
                        mask.lineTo(w * .50f, h * .42f)
                        mask.lineTo(w * .50f, h * .58f)
                        mask.lineTo(0f, h * .58f)
                    }
                }
                mask.close()
                for (i in 0..1) {
                    val shift = if (i == 0) .09f * pulse else -.09f * pulse
                    translate(if (horizontal) w * shift else 0f, if (horizontal) 0f else -h * shift) {
                        clipPath(mask, if (i == 0) ClipOp.Intersect else ClipOp.Difference) {
                            this@drawWithContent.drawContent()
                        }
                    }
                }
                return@drawWithContent
            }
            GlyphMotion.Rows, GlyphMotion.Pair -> {
                val rows = if (motion == GlyphMotion.Rows) 3 else 2
                val gap = 1f / 6f
                for (i in 0 until rows) {
                    val top = if (i == 0) 0f else h * (.5f + (i - rows * .5f) * gap)
                    val bottom = if (i == rows - 1) h else h * (.5f + (i + 1 - rows * .5f) * gap)
                    val phase = ((t - .13f * i) / .74f).coerceIn(0f, 1f)
                    val offset = -sin(2 * PI * phase).toFloat()
                    clipRect(top = top, bottom = bottom) {
                        translate(left = offset * w * .115f) { this@drawWithContent.drawContent() }
                    }
                }
                return@drawWithContent
            }
            GlyphMotion.Bars, GlyphMotion.Equalizer, GlyphMotion.Dots -> {
                val count = when (motion) {
                    GlyphMotion.Equalizer -> 5
                    else -> 3
                }
                val spacing = if (count == 5) w / 6f else w / 4f
                for (i in 0 until count) {
                    val left = if (i == 0) 0f else w * .5f + (i - count * .5f) * spacing
                    val right = if (i == count - 1) w else w * .5f + (i + 1 - count * .5f) * spacing
                    val phase = ((t - .08f * i) / .68f).coerceIn(0f, 1f)
                    val beat = sin(PI * phase).toFloat()
                    clipRect(left = left, right = right) {
                        when (motion) {
                            GlyphMotion.Bars, GlyphMotion.Equalizer ->
                                scale(1f, 1f - .70f * beat, Offset(w / 2, if (count == 5) h / 2 else h * 5 / 6)) {
                                    this@drawWithContent.drawContent()
                                }
                            else -> translate(top = -h * beat * .14f) {
                                this@drawWithContent.drawContent()
                            }
                        }
                    }
                }
                return@drawWithContent
            }
            GlyphMotion.Draw, GlyphMotion.Reveal, GlyphMotion.Scan -> {
                val horizontal = motion == GlyphMotion.Draw
                val edge = t * t * (3f - 2f * t)
                clipRect(right = if (horizontal) w * edge else w, bottom = if (horizontal) h else h * edge) {
                    this@drawWithContent.drawContent()
                }
                clipRect(left = if (horizontal) w * edge else 0f, top = if (horizontal) 0f else h * edge) {
                    this@drawWithContent.drawContent()
                    drawRect(tint.copy(alpha = .65f * pulse), blendMode = androidx.compose.ui.graphics.BlendMode.DstOut)
                }
                if (motion == GlyphMotion.Scan)
                    drawLine(tint.copy(alpha = tint.alpha * pulse), Offset(.08f * w, h * edge),
                        Offset(.92f * w, h * edge), w / 16f, StrokeCap.Round)
                return@drawWithContent
            }
            else -> Unit
        }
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
            "Sensors", "Radio", "RecordVoiceOver", "Headphones" -> {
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
