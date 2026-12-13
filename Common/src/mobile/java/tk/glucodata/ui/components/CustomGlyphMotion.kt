package tk.glucodata.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import kotlin.math.PI
import kotlin.math.sin

// Coordinates follow the 960-unit Material Symbols viewport after its Y translation.
internal fun ContentDrawScope.drawCustomGlyph(
    glyph: String, t: Float, pulse: Float, tint: Color, mask: Path
) {
    val x = size.width / 960f
    val y = size.height / 960f
    fun point(a: Float, b: Float) = Offset(a * x, b * y)
    fun beat(delay: Float) = sin(PI * ((t - delay) / .70f).coerceIn(0f, 1f)).toFloat()
    fun part(left: Int, top: Int, right: Int, bottom: Int) {
        clipRect(left * x, top * y, right * x, bottom * y) { this@drawCustomGlyph.drawContent() }
    }
    when (glyph) {
        "Restaurant" -> {
            rotate(-12f * beat(0f), point(320f, 760f)) { part(0, 0, 520, 960) }
            rotate(12f * beat(.20f), point(720f, 760f)) { part(520, 0, 960, 960) }
        }
        "Pause" -> {
            for (i in 0..1) {
                val lift = beat(.25f * i)
                translate((2 * i - 1) * 62f * x * lift, 0f) {
                    scale(1f, 1f - .42f * lift, center) { part(i * 480, 0, (i + 1) * 480, 960) }
                }
            }
        }
        "SpaceDashboard" -> {
            scale(1f, 1f - .36f * beat(0f), point(280f, 840f)) { part(0, 0, 480, 960) }
            translate(0f, 112f * y * beat(.15f)) { part(480, 0, 960, 440) }
            scale(1f, 1f - .4f * beat(.20f), point(680f, 840f)) { part(480, 440, 960, 960) }
        }
        "Tune" -> {
            // Each rail stops short of its handle on one side, just like TuneFilled.
            for (i in 0..2) {
                val row = 240f * (i + 1)
                val shift = beat(i * .14f)
                val handle = when (i) {
                    0 -> 640f - 280f * shift
                    1 -> 320f + 300f * shift
                    else -> 480f - 160f * shift
                }
                val gap = if (i == 1) 160f else 0f
                drawLine(tint, point(160f, row), point(handle - 160f + gap, row), 80f * x, StrokeCap.Round)
                drawLine(tint, point(handle + gap, row), point(800f, row), 80f * x, StrokeCap.Round)
                drawLine(tint, point(handle, row - 80f), point(handle, row + 80f), 80f * x, StrokeCap.Round)
            }
        }
        "Share" -> {
            drawContent()
            for (i in 0..1) {
                val u = ((t - .22f * i) / .78f).coerceIn(0f, 1f)
                drawCircle(tint, 90f * x * sin(PI * u).toFloat(),
                    point(200f + 480f * u, 480f + (2 * i - 1) * 280f * u))
            }
        }
        "ShowChart" -> {
            val cursor = when {
                t < .36f -> point(137f, 680f) + point(243f, -243f) * (t / .36f)
                t < .60f -> point(380f, 437f) + point(160f, 160f) * ((t - .36f) / .24f)
                else -> point(540f, 597f) + point(284f, -318f) * ((t - .60f) / .40f)
            }
            clipRect(right = cursor.x + 42f * x) { this@drawCustomGlyph.drawContent() }
            drawCircle(tint, x * (40f + 52f * pulse), cursor)
        }
        "Key" -> translate(70f * x * pulse, 0f) {
            rotate(-17f * pulse * pulse, point(800f, 480f)) { this@drawCustomGlyph.drawContent() }
        }
        "Lock" -> {
            part(0, 320, 960, 960)
            rotate(-25f * pulse, point(320f, 320f)) { part(0, 0, 960, 320) }
        }
        "LightMode", "History" -> {
            mask.reset()
            val radius = if (glyph == "History") 232f else 252f
            mask.addOval(Rect((480f - radius) * x, (480f - radius) * y, (480f + radius) * x, (480f + radius) * y))
            clipPath(mask, ClipOp.Difference) { this@drawCustomGlyph.drawContent() }
            if (glyph == "History") {
                rotate(-360f * t * t * (3f - 2f * t)) {
                    clipPath(mask) { this@drawCustomGlyph.drawContent() }
                }
            } else {
                scale(1f - .38f * pulse) {
                    clipPath(mask) { this@drawCustomGlyph.drawContent() }
                }
            }
        }
        else -> drawContent()
    }
}
