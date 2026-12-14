package tk.glucodata.ui.components

import androidx.compose.material3.Checkbox
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.scale
import tk.glucodata.ui.designsystem.Design
import tk.glucodata.ui.designsystem.LocalPreviewControls

// Scale drawing only. Pointer coordinates, semantics and the slider's horizontal axis stay intact.
internal fun Modifier.scaleDrawing(x: Float, y: Float): Modifier =
    if (x == 1f && y == 1f) this else drawWithContent {
        scale(x, y) { this@drawWithContent.drawContent() }
    }

@Composable
internal fun Modifier.sliderDrawing(): Modifier =
    scaleDrawing(1f, (LocalPreviewControls.current ?: Design.controls).sliderPercent / 100f)

@Composable
private fun Modifier.choiceDrawing(): Modifier {
    val factor = (LocalPreviewControls.current ?: Design.controls).choicePercent / 100f
    return scaleDrawing(factor, factor)
}

@Composable
internal fun StyledRadioButton(selected: Boolean, onClick: (() -> Unit)?, modifier: Modifier = Modifier,
    enabled: Boolean = true) {
    RadioButton(selected = selected, onClick = onClick, modifier = modifier.choiceDrawing(), enabled = enabled)
}

@Composable
internal fun StyledCheckbox(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier,
    enabled: Boolean = true) {
    Checkbox(checked = checked, onCheckedChange = onCheckedChange, modifier = modifier.choiceDrawing(), enabled = enabled)
}
