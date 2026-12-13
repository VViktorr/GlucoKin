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

internal fun ContentDrawScope.drawSymbolAction(
    glyph: String, t: Float, pulse: Float, tint: Color, mask: Path
) {
    val x = size.width / 960f
    val y = size.height / 960f
    fun pt(a: Float, b: Float) = Offset(a*x, b*y)
    fun beat(delay: Float = 0f, length: Float = .62f) =
        sin(PI * ((t-delay)/length).coerceIn(0f, 1f)).toFloat()
    fun line(a: Float, b: Float, c: Float, d: Float, width: Float) =
        drawLine(tint, pt(a, b), pt(c, d), width*x, StrokeCap.Round)
    fun slice(l: Int, top: Int, r: Int, bottom: Int) {
        clipRect(l*x, top*y, r*x, bottom*y) { this@drawSymbolAction.drawContent() }
    }
    fun cut() = clipPath(mask, ClipOp.Difference) { this@drawSymbolAction.drawContent() }
    fun inside() = clipPath(mask) { this@drawSymbolAction.drawContent() }
    fun box(l: Int, top: Int, r: Int, bottom: Int) = mask.addRect(Rect(l*x, top*y, r*x, bottom*y))
    fun disc(a: Float, b: Float, r: Float) = mask.addOval(Rect((a-r)*x, (b-r)*y, (a+r)*x, (b+r)*y))
    fun sparkle(a: Float, b: Float, r: Float) {
        if (r <= 0f) return
        mask.reset()
        mask.moveTo(a*x, (b-r)*y)
        for (i in 1..7) {
            val angle = i*PI/4
            val radius = if (i%2 == 0) r else r*.28f
            mask.lineTo((a+radius*sin(angle).toFloat())*x, (b-radius*kotlin.math.cos(angle).toFloat())*y)
        }
        mask.close()
        drawPath(mask, tint)
    }
    mask.reset()
    when (glyph) {
        "Bluetooth" -> {
            // Trace the continuous rune in stroke order.
            fun segment(i: Int, a: Float, b: Float, c: Float, d: Float) {
                val u = (t*6f-i).coerceIn(0f, 1f)
                if (u > 0f) line(a, b, a+(c-a)*u, b+(d-b)*u, 80f)
            }
            segment(0, 256f, 256f, 480f, 480f)
            segment(1, 480f, 480f, 652f, 652f)
            segment(2, 652f, 652f, 480f, 824f)
            segment(3, 480f, 824f, 480f, 136f)
            segment(4, 480f, 136f, 652f, 308f)
            segment(5, 652f, 308f, 256f, 704f)
        }
        "VolumeUp" -> {
            // Separate the cone from both wave fronts along their radial gap.
            disc(480f, 480f, 230f)
            slice(0, 0, 520, 960)
            clipRect(left = 520f*x) {
                scale(1f-.45f*beat(), pt(480f, 480f)) { inside() }
                scale(1f+.18f*beat(.28f), pt(480f, 480f)) { cut() }
            }
        }
        "Fullscreen" -> for (i in 0..3) {
            val a = i%2
            val b = i/2
            translate((2*a-1)*90f*x*pulse, (2*b-1)*90f*y*pulse) {
                slice(a*480, b*480, a*480+480, b*480+480)
            }
        }
        "Person" -> {
            slice(0, 500, 960, 960)
            translate(0f, -70f*y*pulse) { slice(0, 0, 960, 500) }
        }
        "PersonAdd", "BookmarkAdd" -> {
            val person = glyph == "PersonAdd"
            val pivot = if (person) pt(760f, 400f) else pt(720f, 240f)
            if (person) box(560, 200, 960, 565) else box(570, 80, 900, 390)
            cut()
            rotate(90f*t, pivot) { scale(1f-.5f*pulse, pivot) { inside() } }
        }
        "Group", "PeopleAlt" -> {
            slice(0, 500, 960, 960)
            for (i in 0..1) {
                val dy = if (glyph == "Group") -80f*beat(i*.30f) else -42f*beat((1-i)*.30f)
                translate(0f, dy*y) { slice(if (i == 0) 0 else 532, 0, if (i == 0) 532 else 960, 500) }
            }
        }
        "ChildCare" -> {
            drawContent()
            val blink = pulse*pulse*pulse*pulse
            for (i in 0..1) {
                val a = 380f+i*200f
                if (blink > .01f) {
                    line(a-35f, 370f, a+35f, 370f, 88f*blink)
                    line(a-35f, 470f, a+35f, 470f, 88f*blink)
                }
            }
        }
        "AccountCircle" -> {
            box(300, 215, 660, 535)
            cut()
            scale(1f+.09f*pulse, pt(480f, 380f)) { inside() }
        }
        "AutoAwesome" -> {
            for (i in 0..2) {
                val pivot = when(i) { 0 -> pt(360f, 480f); 1 -> pt(760f, 200f); else -> pt(760f, 760f) }
                scale(1f-.78f*beat(.17f*i), pivot) {
                    when(i) { 0 -> { slice(0, 0, 613, 960); slice(613, 355, 640, 605) }; 1 -> slice(613, 0, 960, 355); else -> slice(613, 605, 960, 960) }
                }
            }
        }
        "DarkMode", "Bedtime" -> {
            drawContent()
            sparkle(610f, 240f, 120f*beat())
            sparkle(795f, 390f, 77f*beat(.32f))
        }
        "MusicNote" -> {
            rotate(14f*sin(4*PI*t).toFloat()*pulse, pt(400f, 680f)) { this@drawSymbolAction.drawContent() }
            sparkle(190f, 480f-260f*t, 82f*beat(.14f))
        }
        "Cloud", "CloudQueue" -> {
            val drift = if (glyph == "Cloud") 1f else -1f
            translate(drift*35f*x*pulse, -80f*y*pulse) { this@drawSymbolAction.drawContent() }
            for (i in 0..1) {
                val v = beat(.26f*i)
                if (v > 0f) line(480f-235f*v, 810f+86f*i, 480f+235f*v, 810f+86f*i, 46f*v)
            }
        }
        "Timer", "Watch" -> {
            val watch = glyph == "Watch"
            val pivot = if (watch) center else pt(480f, 520f)
            if (watch) disc(480f, 480f, 201f) else disc(480f, 520f, 215f)
            cut()
            if (watch) {
                if (pulse <= 0f) return
                drawArc(tint, -90f, t*360f, false, pt(330f, 330f),
                    androidx.compose.ui.geometry.Size(300f*x, 300f*y), style = Stroke(48f*x*pulse, cap = StrokeCap.Round))
            } else rotate(t*360f, pivot) { inside() }
        }
        "Alarm" -> {
            disc(480f, 520f, 235f)
            rotate(10f*pulse*sin(8*PI*t).toFloat()) { cut() }
            rotate(90f*pulse, pt(480f, 520f)) { inside() }
        }
        "EditNote" -> {
            box(490, 420, 940, 920)
            cut()
            translate(-120f*x*pulse, 48f*y*sin(6*PI*t).toFloat()*pulse) { inside() }
        }
        "SettingsAccessibility" -> {
            slice(0, 0, 960, 820)
            for (i in 0..2) drawCircle(tint, 40f*x, pt(320f+160f*i, 920f-96f*beat(.16f*i)))
        }
        "BugReport" -> {
            box(0, 230, 226, 740)
            box(734, 230, 960, 740)
            cut()
            rotate(8f*sin(6*PI*t).toFloat()*pulse) { inside() }
        }
        "PictureInPicture" -> {
            box(420, 265, 778, 536)
            cut()
            translate(-215f*x*pulse, 128f*y*pulse) { inside() }
        }
        "Devices" -> {
            box(520, 300, 960, 960)
            cut()
            translate(0f, -84f*y*pulse) { inside() }
        }
        "ContentCopy" -> {
            box(265, 60, 840, 735)
            cut()
            translate(86f*x*pulse, -62f*y*pulse) { inside() }
        }
        else -> drawContent()
    }
}
