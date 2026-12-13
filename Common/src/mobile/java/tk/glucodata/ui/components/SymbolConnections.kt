package tk.glucodata.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.sin

internal fun ContentDrawScope.drawConnection(
    glyph: String, t: Float, pulse: Float, tint: Color, mask: Path
) {
    val x = size.width / 960f
    val y = size.height / 960f
    fun pt(a: Float, b: Float) = Offset(a*x, b*y)
    fun beat(delay: Float) = sin(PI*((t-delay)/.6f).coerceIn(0f, 1f)).toFloat()
    fun slice(l: Int, top: Int, r: Int, bottom: Int) {
        clipRect(l*x, top*y, r*x, bottom*y) { this@drawConnection.drawContent() }
    }
    fun cut() = clipPath(mask, ClipOp.Difference) { this@drawConnection.drawContent() }
    fun inside() = clipPath(mask) { this@drawConnection.drawContent() }
    fun box(l: Int, top: Int, r: Int, bottom: Int) = mask.addRect(Rect(l*x, top*y, r*x, bottom*y))
    fun disc(a: Float, b: Float, r: Float) = mask.addOval(Rect((a-r)*x, (b-r)*y, (a+r)*x, (b+r)*y))
    mask.reset()
    when (glyph) {
        "BluetoothConnected" -> {
            disc(200f, 480f, 65f)
            disc(760f, 480f, 65f)
            cut()
            scale(1f-.35f*pulse, 1f, center) { inside() }
        }
        "BluetoothAudio", "BluetoothSearching" -> {
            val mirrored = glyph == "BluetoothSearching" && layoutDirection == LayoutDirection.Rtl
            if (mirrored) {
                box(262, 390, 392, 570)
                box(80, 260, 250, 700)
            } else {
                box(568, 390, 698, 570)
                box(710, 260, 880, 700)
            }
            cut()
            if (glyph == "BluetoothAudio") {
                scale(1f+.24f*pulse*sin(6*PI*t).toFloat(), 1f, pt(570f, 480f)) { inside() }
            } else {
                translate((if (mirrored) -82f else 82f)*x*pulse, 0f) { inside() }
            }
        }
        "Wifi" -> {
            // The concentric arcs overlap vertically, so split them by radius.
            val pivot = pt(480f, 740f)
            disc(480f, 740f, 458f)
            scale(1f-.16f*beat(.36f), pivot) { cut() }
            scale(1f-.18f*beat(.18f), pivot) {
                clipPath(mask) { slice(0, 0, 960, 615) }
            }
            scale(1f-.55f*beat(0f), pivot) { slice(0, 615, 960, 960) }
        }
        "Nfc" -> {
            box(260, 260, 700, 700)
            cut()
            scale(1f-.54f*pulse) { inside() }
        }
        "Api" -> {
            disc(480f, 480f, 100f)
            scale(1f-.30f*pulse) { cut() }
            scale(1f+.20f*pulse) { inside() }
        }
        "DonutLarge" -> {
            translate(-61f*x*beat(0f), 0f) { slice(0, 0, 480, 960) }
            translate(56f*x*beat(.16f), -56f*y*beat(.16f)) { slice(480, 0, 960, 480) }
            translate(56f*x*beat(.32f), 56f*y*beat(.32f)) { slice(480, 480, 960, 960) }
        }
        "Sync" -> {
            translate(0f, 118f*y*pulse) { slice(0, 0, 480, 960) }
            translate(0f, -118f*y*pulse) { slice(480, 0, 960, 960) }
        }
        "Repeat" -> {
            translate(110f*x*beat(0f), 0f) { slice(0, 0, 960, 480) }
            translate(-110f*x*beat(.32f), 0f) { slice(0, 480, 960, 960) }
        }
        "Restore", "Update" -> {
            disc(480f, 480f, 225f)
            cut()
            rotate((if (glyph == "Restore") -360f else 360f)*t) { inside() }
        }
        "SettingsBackupRestore" -> {
            disc(480f, 480f, 95f)
            rotate(-360f*t*t*(3f-2f*t)) { cut() }
            scale(1f+1.1f*pulse) { inside() }
        }
        "TrackChanges" -> {
            drawContent()
            val angle = 2*PI*t
            drawCircle(tint, 76f*x*pulse, pt(480f+266f*sin(angle).toFloat(), 480f-266f*kotlin.math.cos(angle).toFloat()))
        }
        "Language", "Public" -> {
            // A meridian sweeps inside the fixed outer edge of the globe.
            drawContent()
            if (pulse > .01f) {
                val span = 308f*sin(2*PI*t).toFloat()
                mask.moveTo(480f*x, 145f*y)
                mask.cubicTo((480f+span)*x, 230f*y, (480f+span)*x, 730f*y, 480f*x, 815f*y)
                drawPath(mask, tint, style = Stroke(46f*x*pulse, cap = StrokeCap.Round))
            }
        }
        else -> drawContent()
    }
}
