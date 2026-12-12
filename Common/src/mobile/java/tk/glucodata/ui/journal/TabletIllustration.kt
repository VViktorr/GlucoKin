package tk.glucodata.ui.journal

import android.animation.ValueAnimator
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import tk.glucodata.R
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun TabletIllustration(height: Dp = 160.dp) {
    val colors = MaterialTheme.colorScheme
    val scene = remember(colors) { MedicineScene(colors) }
    val clock = remember { Animatable(0f) }
    val hop = remember { Animatable(0f) }
    var replay by remember { mutableIntStateOf(0) }
    LaunchedEffect(replay) {
        hop.snapTo(0f)
        if (!ValueAnimator.areAnimatorsEnabled()) {
            clock.snapTo(1f)
            return@LaunchedEffect
        }
        clock.snapTo(0f)
        clock.animateTo(1f, tween(3800, easing = LinearEasing))
        while (ValueAnimator.areAnimatorsEnabled()) {
            hop.snapTo(0f)
            hop.animateTo(1f, tween(800, easing = LinearEasing))
            delay(1400)
        }
    }
    Canvas(Modifier.fillMaxWidth().height(height)
        .clickable(onClickLabel = stringResource(R.string.medication_replay)) { replay++ }) {
        val canvas = drawContext.canvas.nativeCanvas
        val scale = minOf(size.width / 260f, size.height / 118f)
        canvas.save()
        canvas.translate(center.x, center.y)
        canvas.scale(scale, scale)
        canvas.translate(-130f, -59f)
        scene.draw(canvas, clock.value, hop.value)
        canvas.restore()
    }
}

private fun Float.phase(start: Float, end: Float) = ((this - start) / (end - start)).coerceIn(0f, 1f)
private fun Float.smooth() = this * this * (3f - 2f * this)
private fun arc(t: Float) = 4f * t * (1f - t)

private class MedicineScene(colors: ColorScheme) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val accent = colors.primary
    private val ink = colors.onPrimary
    private val light = colors.onSurface
    private val shade = colors.surface
    private fun cylinder(width: Float, tint: Color) = LinearGradient(
        -width, 0f, width, 0f,
        intArrayOf(lerp(tint, shade, .35f).toArgb(), lerp(tint, Color.White, .42f).toArgb(),
            tint.toArgb(), lerp(tint, shade, .42f).toArgb()),
        floatArrayOf(0f, .24f, .61f, 1f), Shader.TileMode.CLAMP)
    private val glass = cylinder(23f, accent)
    private val paper = cylinder(23f, light)
    private val plastic = cylinder(18f, light)
    private val tablet = cylinder(8f, light)

    private fun solid(color: Color, opacity: Float = 1f): Paint {
        paint.shader = null
        paint.color = color.copy(alpha = opacity).toArgb()
        return paint
    }

    private fun gradient(shader: Shader): Paint {
        paint.alpha = 255
        paint.shader = shader
        return paint
    }

    private val reflection = android.graphics.RadialGradient(
        0f, 0f, 1f, 0xffffffff.toInt(), 0x00ffffff, Shader.TileMode.CLAMP)

    fun draw(c: AndroidCanvas, time: Float, hop: Float) {
        val tilt = time.phase(.13f, .39f)
        val degrees = 100f * tilt * tilt + 4f * arc(time.phase(.39f, .46f))
        val radians = Math.toRadians(degrees.toDouble())
        val s = sin(radians).toFloat()
        val k = cos(radians).toFloat()
        // Roll about the bottom edge, then rest on the shoulder.
        val support = maxOf(37f * k + 23f * s, -30f * k + 23f * s, -43f * k + 15f * s)
        val x = 68f + 23f * (1f - k) + 32f * s
        val y = 104f - support
        val width = 28f + 15f * s
        c.drawOval(x - width, 100f, x + width, 109f, solid(Color.Black, .23f))
        c.save()
        c.translate(x, y)
        c.rotate(degrees)
        bottle(c)
        c.restore()
        cap(c, time)
        // These decorative tablets never represent a prescribed dose.
        for (i in 0..2) {
            val start = .46f + i * .082f
            if (time >= start) {
                pill(c, time.phase(start, start + .235f), x + 43f * s, y - 43f * k, i, if (i == 1) hop else 0f)
            }
        }
    }

    private fun bottle(c: AndroidCanvas) {
        c.drawRoundRect(-15f,-42f,15f,-21f,4f,4f,gradient(glass))
        c.drawRoundRect(-23f,-30f,23f,37f,8f,8f,gradient(glass))
        c.drawRoundRect(-17f,-43f,17f,-37f,3f,3f,gradient(glass))
        c.drawOval(-15f,-45f,15f,-40f,solid(ink,.85f))
        c.drawRoundRect(-23f,-17f,23f,23f,2f,2f,gradient(paper))
        c.save()
        c.translate(0f,1f)
        c.rotate(-38f)
        c.drawRoundRect(-12f,-5f,12f,5f,5f,5f,solid(ink))
        c.drawRoundRect(-10f,-3f,10f,3f,3f,3f,solid(accent))
        c.drawRect(-1f,-4f,1f,4f,solid(ink))
        c.restore()
        c.drawRoundRect(-16f,-25f,-13f,28f,2f,2f,solid(Color.White,.32f))
        c.drawOval(-18f,29f,18f,35f,solid(ink,.15f))
    }

    private fun cap(c: AndroidCanvas, time: Float) {
        val t = time.phase(.035f, .36f)
        val x = 68f - 46f * t.phase(0f,.59f).smooth()
        val angle = -116f * t
        val radians = Math.toRadians(angle.toDouble())
        val extent = 18f * kotlin.math.abs(sin(radians)).toFloat() + 8f * kotlin.math.abs(cos(radians)).toFloat()
        val y = (22f + 63f * t * t - 9f * arc(t.phase(0f,.5f)) - 6f * arc(time.phase(.36f,.43f)))
            .coerceIn(extent + 1f, 105f - extent)
        c.drawOval(x-18f,101f,x+18f,107f,solid(Color.Black,.16f*t))
        c.save()
        c.translate(x,y)
        c.rotate(angle)
        c.drawRoundRect(-18f,-8f,18f,8f,3f,3f,gradient(plastic))
        for (i in -4..4) c.drawRect(i*3.5f,-6f,i*3.5f+1f,5f,solid(shade,.27f))
        c.restore()
    }

    private fun pill(c: AndroidCanvas, t: Float, mouthX: Float, mouthY: Float, index: Int, hop: Float) {
        val distance = 70f - index * 23f
        val x = mouthX + distance * t * (2f - t)
        val floor = 99f + index * 2f
        val fall = t.phase(0f,.32f)
        val y = mouthY + (floor - mouthY) * fall * fall -
            (9f - index * 2f) * arc(t.phase(.32f,.66f)) - 2f * arc(t.phase(.66f,.84f))
        val appear = t.phase(0f,.075f)
        val spin = hop.phase(0f, .76f)
        val lift = arc(spin) + .1f * arc(hop.phase(.76f, 1f))
        val shadow = 9f - 3f * lift
        c.drawOval(x-shadow, floor+2f, x+shadow, floor+6f, solid(Color.Black, (.24f-.15f*lift)*fall))
        c.save()
        c.translate(x,y - 22f * lift)
        c.scale(appear,appear)
        c.rotate((180f - index * 12f) * t * (2f - t) + 360f * spin)
        c.drawOval(-8f,-3f,8f,5f,solid(accent))
        c.drawOval(-8f,-5f,8f,3f,gradient(tablet))
        c.drawRect(-.65f,-4.8f,.65f,2.7f,solid(shade,.46f))
        val sweep = spin.phase(.25f, .75f)
        if (sweep > 0f && sweep < 1f) {
            c.translate(-4f + 8f * sweep, -1.6f)
            c.scale(2.9f, 1.65f)
            gradient(reflection).alpha = (240f * arc(sweep)).toInt()
            c.drawCircle(0f, 0f, 1f, paint)
        }
        c.restore()
    }
}
