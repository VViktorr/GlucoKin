package tk.glucodata.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.LayoutDirection

// Bounds follow Symbols' 960-unit viewport, translated to positive Y by its vector group.
// Move the original pixels so filled, outlined and tinted versions keep the same edges.
internal fun ContentDrawScope.drawMovingPart(
    motion: GlyphMotion, glyph: String, pulse: Float, mask: Path
) {
    val x = size.width / 960f
    val y = size.height / 960f
    val rtl = layoutDirection == LayoutDirection.Rtl
    mask.reset()
    fun box(left: Int, top: Int, right: Int, bottom: Int) {
        mask.addRect(Rect(left * x, top * y, right * x, bottom * y))
    }
    fun fixed() = clipPath(mask, ClipOp.Difference) { this@drawMovingPart.drawContent() }
    fun moving() = clipPath(mask) { this@drawMovingPart.drawContent() }
    fun shift(dx: Float, dy: Float) {
        fixed()
        translate(dx * x * pulse, dy * y * pulse) { moving() }
    }
    when (motion) {
        GlyphMotion.Tray -> {
            box(260, 0, 700, 680)
            shift(0f, if (glyph.endsWith("Download")) 76f else -112f)
        }
        GlyphMotion.Page -> {
            val left = glyph == "FirstPage" || rtl
            if (left) box(380, 0, 960, 960) else box(0, 0, 580, 960)
            shift(if (left) -105f else 105f, 0f)
        }
        GlyphMotion.External -> {
            if (glyph == "FileExport") {
                box(100, 615, 425, 960)
                shift(44f, -44f)
            } else {
                // Leave the upper and right edges of the window in place.
                fun px(value: Int) = (if (rtl) 960 - value else value) * x
                mask.moveTo(px(320), 660 * y)
                mask.lineTo(px(320), 270 * y)
                mask.lineTo(px(510), 270 * y)
                mask.lineTo(px(510), 0f)
                mask.lineTo(px(960), 0f)
                mask.lineTo(px(960), 445 * y)
                mask.lineTo(px(675), 445 * y)
                mask.lineTo(px(675), 660 * y)
                mask.close()
                shift(if (rtl) -90f else 90f, -90f)
            }
        }
        GlyphMotion.Phone -> {
            // The arrow is a cutout. Move only the opaque interior around it.
            box(265, 190, 695, 775)
            fixed()
            val diagonal = glyph == "MobileArrowUpRight"
            clipPath(mask) {
                translate(if (diagonal) 60 * x * pulse else 0f, (if (diagonal) -60 else 110) * y * pulse) {
                    this@drawMovingPart.drawContent()
                }
            }
        }
        GlyphMotion.Cloud -> {
            val down = glyph == "CloudDownload"
            val anchor = if (down) 290f else 690f
            box(310, 290, 650, if (down) 742 else 690)
            fixed()
            clipPath(mask) {
                scale(1f, 1f + .22f * pulse, Offset(480 * x, anchor * y)) {
                    this@drawMovingPart.drawContent()
                }
            }
        }
        GlyphMotion.Hands -> {
            mask.addOval(Rect(220 * x, 220 * y, 740 * x, 740 * y))
            fixed()
            rotate(100f * pulse, center) { moving() }
        }
        GlyphMotion.Gauge -> {
            mask.addOval(Rect(161 * x, 241 * y, 799 * x, 879 * y))
            clipRect(bottom = 676 * y) {
                fixed()
                rotate(-90f * pulse, Offset(480 * x, 560 * y)) {
                    clipRect(bottom = 676 * y) { moving() }
                }
            }
            clipRect(top = 676 * y) { this@drawMovingPart.drawContent() }
        }
        GlyphMotion.Lid -> {
            box(0, 0, 960, 240)
            fixed()
            rotate(-9f * pulse, Offset(200 * x, 240 * y)) { moving() }
        }
        else -> drawContent()
    }
}
