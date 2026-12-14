package tk.glucodata.ui.designsystem

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import tk.glucodata.R
@Composable
internal fun ContrastNotice() {
    val c = MaterialTheme.colorScheme
    val ratio = minOf(contrastRatio(c.onSurface, c.surface), contrastRatio(c.onPrimary, c.primary),
        contrastRatio(c.onPrimaryContainer, c.primaryContainer.compositeOver(c.surface)),
        contrastRatio(c.onSurface, c.surfaceContainerHigh.compositeOver(c.surface)))
    if (ratio < 4.5f) Text(stringResource(R.string.design_contrast_warning, ratio),
        color = c.error, style = MaterialTheme.typography.bodyMedium)
}

internal fun contrastRatio(a: Color, b: Color): Float {
    val first = a.luminance()
    val second = b.luminance()
    return (maxOf(first, second) + .05f) / (minOf(first, second) + .05f)
}
