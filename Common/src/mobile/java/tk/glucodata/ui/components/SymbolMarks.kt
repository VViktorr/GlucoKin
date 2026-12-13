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

// A difference clip moves negative-space marks without guessing the card background.
internal fun ContentDrawScope.drawSymbolMark(
    glyph: String, filled: Boolean, t: Float, pulse: Float, tint: Color, mask: Path
) {
    val x = size.width / 960f
    val y = size.height / 960f
    fun pt(a: Float, b: Float) = Offset(a*x, b*y)
    fun disc(a: Float, b: Float, r: Float) = mask.addOval(Rect((a-r)*x, (b-r)*y, (a+r)*x, (b+r)*y))
    fun bar(a: Float, b: Float, c: Float, r: Float) {
        disc(a, b, r)
        disc(c, b, r)
        mask.addRect(Rect(a*x, (b-r)*y, c*x, (b+r)*y))
    }
    fun cut() = clipPath(mask, ClipOp.Difference) { this@drawSymbolMark.drawContent() }
    fun line(a: Float, b: Float, c: Float, d: Float, r: Float) {
        if (r > 0f) drawLine(tint, pt(a, b), pt(c, d), r*x, StrokeCap.Round)
    }
    mask.reset()
    when (glyph) {
        "Info", "Error", "Help" -> {
            val a = if (glyph == "Help") 478f else 480f
            val b = when (glyph) { "Help" -> 670f; "Info" -> 320f; else -> 640f }
            val r = if (glyph == "Help") 50f else 40f
            val shift = if (glyph == "Info") -68f else 54f
            if (filled) {
                disc(a, b, r+36f*pulse)
                cut()
                return
            }
            disc(a, b, r+2f)
            cut()
            translate(0f, shift*y*pulse) {
                clipPath(mask) { this@drawSymbolMark.drawContent() }
            }
        }
        "Warning", "WarningAmber" -> {
            disc(480f, 680f, 40f+34f*pulse)
            cut()
            for (sign in -1..1 step 2) {
                line(480f+sign*190f, 215f, 480f+sign*(190f+85f*pulse), 215f-84f*pulse, 44f*pulse)
            }
        }
        "Shield", "Security", "HealthAndSafety" -> {
            val a = 183f+565f*t
            mask.moveTo((a-98f*pulse)*x, 120f*y)
            mask.lineTo(a*x, 120f*y)
            mask.lineTo((a-150f)*x, 840f*y)
            mask.lineTo((a-150f-98f*pulse)*x, 840f*y)
            mask.close()
            cut()
        }
        "MedicalServices" -> {
            disc(480f, 560f, 167f+42f*pulse)
            cut()
            scale(1f+.24f*pulse, pt(480f, 560f)) {
                clipPath(mask) { this@drawSymbolMark.drawContent() }
            }
        }
        "LocationOn" -> {
            disc(480f, 400f, 80f+69f*pulse)
            cut()
            if (pulse > .01f) drawCircle(tint, 44f*x*pulse, pt(480f, 400f))
        }
        "Check" -> {
            val first = (t*3f).coerceAtMost(1f)
            val second = ((t-.33f)/.67f).coerceIn(0f, 1f)
            line(210f, 468f, 210f+172f*first, 468f+196f*first, 80f)
            if (second > 0f) line(382f, 664f, 382f+367f*second, 664f-369f*second, 80f)
        }
        "CheckCircle", "NewReleases" -> {
            drawContent()
            val u = (t/.82f).coerceAtMost(1f)
            val edge = 240f+500f*u
            if (edge < 740f) clipRect(left = edge*x) { drawCircle(tint, 244f*x, center) }
        }
        "Save" -> {
            disc(480f, 600f, 120f+54f*pulse)
            cut()
            line(280f, 320f, 280f+280f*pulse, 320f, 86f*pulse)
        }
        "Badge" -> {
            bar(590f, 510f, 690f+75f*pulse, 30f)
            bar(590f, 630f, 690f+98f*pulse*pulse, 30f)
            cut()
        }
        "Smartphone", "PhoneAndroid" -> {
            val direction = if (glyph == "Smartphone") 1f else -1f
            val b = 480f+direction*(t-.5f)*380f
            if (pulse > .01f) bar(480f-136f*pulse, b, 480f+136f*pulse, 32f*pulse)
            cut()
        }
        "ScreenLockPortrait" -> {
            val width = 110f*pulse
            if (width > 0f) {
                bar(310f-width/2, 724f, 310f+width/2, 22f*pulse)
                bar(650f-width/2, 724f, 650f+width/2, 22f*pulse)
            }
            cut()
        }
        "Label" -> {
            if (pulse > .01f) disc(236f, 480f, 78f*pulse)
            translate(84f*x*pulse, 0f) { cut() }
        }
        "DoNotDisturbOn" -> {
            bar(320f-100f*pulse, 480f, 640f+100f*pulse, 40f+12f*pulse)
            cut()
        }
        "RadioButtonUnchecked" -> {
            drawContent()
            if (pulse > .01f) drawCircle(tint, 188f*x*pulse*pulse)
        }
        "TouchApp" -> {
            drawContent()
            if (pulse > .01f) drawCircle(tint.copy(alpha = tint.alpha*pulse), x*(76f+160f*t),
                pt(340f, 240f), style = Stroke(46f*x))
        }
        "SettingsEthernet" -> {
            drawContent()
            for (i in 0..2) {
                val u = ((t-.16f*i)/.66f).coerceIn(0f, 1f)
                drawCircle(tint, (40f+28f*sin(PI*u).toFloat())*x, pt(320f+i*160f, 480f))
            }
        }
        "Stop" -> {
            // Four corners converge on the stop button.
            drawContent()
            for (i in 0..3) {
                val a = if (i%2 == 0) -1f else 1f
                val b = if (i < 2) -1f else 1f
                val distance = 376f-96f*t
                val u = 480f+a*distance
                val v = 480f+b*distance
                line(u, v, u-a*92f, v, 42f*pulse)
                line(u, v, u, v-b*92f, 42f*pulse)
            }
        }
        "FlashOn" -> {
            drawContent()
            val u = (t*2f).coerceAtMost(1f)
            val v = (t*2f-1f).coerceAtLeast(0f)
            line(180f, 310f, 180f-100f*u, 310f-112f*u, 60f*pulse)
            line(737f, 620f, 737f+110f*v, 620f+86f*v, 60f*pulse)
        }
        "NotificationsPaused" -> {
            // Move the clapper without rotating the pause mark.
            clipRect(bottom = 780f*y) { this@drawSymbolMark.drawContent() }
            translate(104f*x*pulse*sin(4*PI*t).toFloat(), 0f) {
                clipRect(top = 780f*y) { this@drawSymbolMark.drawContent() }
            }
        }
        "Block" -> {
            // Emphasise the diagonal while keeping the prohibition sign legible.
            drawContent()
            line(254f, 254f, 706f, 706f, 124f*pulse)
        }
        "FlashOff", "BluetoothDisabled", "AlarmOff", "VolumeOff", "SignalWifiOff", "LinkOff", "KeyOff" -> {
            drawContent()
            // Follow the slash of the muted state. Its endpoints vary with the artwork.
            val start = when (glyph) {
                "AlarmOff" -> 85f
                "SignalWifiOff" -> 58f
                "KeyOff" -> 80f
                else -> 112f
            }
            val run = when (glyph) {
                "AlarmOff" -> 734f
                "SignalWifiOff" -> 760f
                else -> 680f
            }
            val a = start+run*t
            val b = a+56f
            val half = 66f*pulse
            line(a-half, b-half, a+half, b+half, 136f*pulse)
        }
        else -> drawContent()
    }
}
