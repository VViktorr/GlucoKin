package tk.glucodata.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.*
import kotlin.math.PI
import kotlin.math.sin

// Keep all masks in the same 960-unit coordinate space as Symbols.kt.
// The path is remembered by iconMotion and only used during the detailed animation.
internal fun ContentDrawScope.drawSymbolDetails(
    glyph: String, t: Float, pulse: Float, tint: Color, mask: Path
) {
    val x = size.width / 960f
    val y = size.height / 960f
    fun pt(a: Float, b: Float) = Offset(a * x, b * y)
    fun beat(delay: Float = 0f, length: Float = .62f) =
        sin(PI * ((t - delay) / length).coerceIn(0f, 1f)).toFloat()
    fun line(a: Float, b: Float, c: Float, d: Float, width: Float) =
        drawLine(tint, pt(a, b), pt(c, d), width * x, StrokeCap.Round)
    fun slice(l: Int, top: Int, r: Int, bottom: Int) {
        clipRect(l*x, top*y, r*x, bottom*y) { this@drawSymbolDetails.drawContent() }
    }
    fun cut() = clipPath(mask, ClipOp.Difference) { this@drawSymbolDetails.drawContent() }
    fun inside() = clipPath(mask) { this@drawSymbolDetails.drawContent() }
    fun box(l: Int, top: Int, r: Int, bottom: Int) = mask.addRect(Rect(l*x, top*y, r*x, bottom*y))
    fun disc(a: Float, b: Float, radius: Float) {
        mask.addOval(Rect((a-radius)*x, (b-radius)*y, (a+radius)*x, (b+radius)*y))
    }
    mask.reset()
    when (glyph) {
        "DateRange" -> {
            slice(0, 0, 960, 470)
            slice(0, 570, 960, 960)
            slice(0, 470, 240, 570)
            slice(720, 470, 960, 570)
            for (i in 0..2) drawCircle(tint, x*(40f+34f*beat(.17f*i)), pt(320f+160f*i, 520f))
        }
        "Event" -> {
            box(450, 490, 710, 750)
            cut()
            translate(-200f*x*pulse, 0f) { inside() }
        }
        "EventBusy" -> {
            box(320, 440, 640, 760)
            cut()
            rotate(90f*t, pt(480f, 600f)) { inside() }
        }
        "FolderOpen" -> {
            box(160, 380, 960, 820)
            cut()
            scale(1f, 1f-.62f*pulse, pt(160f, 800f)) { inside() }
        }
        "PhotoCamera" -> {
            disc(480f, 520f, 181f)
            cut()
            val iris = 1f - .92f * pulse * pulse * pulse
            val aperture = 100f + 80f*iris
            drawCircle(tint, (181f+aperture)*x/2f, pt(480f, 520f), style = Stroke((182f-aperture)*x))
            drawCircle(tint, 100f*x, pt(480f, 520f))
        }
        "Calculate" -> {
            drawContent()
            // Simulate pressing one printed key at a time by filling its cutout.
            for (i in 0..3) {
                val a = if (i%2 == 0) 350f else 620f
                val b = if (i < 2) 338f else 610f
                val amount = beat(.19f*i, .40f)
                if (amount > 0f) drawCircle(tint.copy(alpha = tint.alpha*.9f*amount), 128f*x, pt(a, b))
            }
        }
        "Sms" -> {
            for (i in 0..2) disc(320f+i*160f, 400f, 40f+30f*beat(i*.18f))
            cut()
        }
        "Message" -> {
            drawContent()
            for (i in 0..2) {
                val end = if (i == 2) 520f else 680f
                val amount = beat(i*.16f)
                if (amount > 0f) line(end-(end-280f)*amount, 280f+i*120f, end, 280f+i*120f, 80f)
            }
        }
        "Password" -> {
            slice(0, 650, 960, 960)
            for (i in 0..2) {
                val v = beat(.18f*i)
                rotate(60f*v, pt(160f+i*320f, 400f)) {
                    scale(1f-.52f*v, pt(160f+i*320f, 400f)) { slice(i*320, 0, i*320+320, 640) }
                }
            }
        }
        "BatterySaver" -> {
            val level = 790f-540f*t
            mask.addRect(Rect(320*x, level*y, 645*x, (level+62f*pulse)*y))
            clipPath(mask, ClipOp.Difference) {
                slice(0, 0, 960, 550)
                slice(0, 550, 500, 960)
            }
            rotate(90f*t, pt(680f, 720f)) { slice(500, 550, 960, 960) }
        }
        "MonitorWeight" -> {
            disc(480f, 360f, 115f)
            cut()
            rotate(58f*pulse, pt(480f, 360f)) { inside() }
        }
        "Science" -> {
            for (i in 0..2) {
                val u = ((t-.15f*i)/.68f).coerceIn(0f, 1f)
                disc(480f+(i-1)*100f*(1f-u), 735f-360f*u, 1f+38f*beat(.15f*i, .68f))
            }
            cut()
        }
        "Straighten" -> {
            scale(1f-.34f*pulse, 1f, pt(80f, 480f)) { this@drawSymbolDetails.drawContent() }
            val end = 80f+800f*(1f-.34f*pulse)
            if (pulse > .01f) {
                line(80f, 817f, end, 817f, 32f*pulse)
                line(end, 774f, end, 860f, 32f*pulse)
            }
        }
        "DeleteSweep" -> {
            slice(0, 0, 580, 960)
            for (i in 0..2) scale(1f-.87f*beat(i*.18f), 1f, pt(600f, 480f)) {
                slice(580, 280+i*160, 960, 440+i*160)
            }
        }
        "DeleteForever" -> {
            rotate(-13f*beat(), pt(160f, 240f)) { slice(0, 0, 960, 240) }
            scale(1f, 1f-.27f*beat(.28f), pt(480f, 840f)) { slice(0, 240, 960, 960) }
        }
        "Storefront" -> {
            box(200, 490, 760, 760)
            cut()
            val opening = 220f*pulse
            slice(200, 490, (480f-opening).toInt(), 760)
            slice((480f+opening).toInt(), 490, 760, 760)
        }
        else -> drawContent()
    }
}
