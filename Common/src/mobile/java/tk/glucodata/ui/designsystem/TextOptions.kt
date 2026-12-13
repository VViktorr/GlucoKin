package tk.glucodata.ui.designsystem

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight

// Apply once to the original font styles. Keep the system font scale and fixed-size readouts.
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
internal fun Typography.withTextOptions(options: Controls): Typography {
    if (options.textPercent == 100 && options.headingPercent == 100 && !options.boldHeadings) return this
    fun TextStyle.adjust(heading: Boolean = false): TextStyle {
        val scale = (if (heading) options.headingPercent else options.textPercent) / 100f
        return copy(
            fontSize = if (fontSize.isSp) fontSize * scale else fontSize,
            lineHeight = if (lineHeight.isSp) lineHeight * scale else lineHeight,
            fontWeight = if (heading && options.boldHeadings && (fontWeight?.weight ?: 400) < 700)
                FontWeight.Bold else fontWeight
        )
    }
    return Typography(
        displayLarge = displayLarge.adjust(true),
        displayLargeEmphasized = displayLargeEmphasized.adjust(true),
        displayMedium = displayMedium.adjust(true),
        displayMediumEmphasized = displayMediumEmphasized.adjust(true),
        displaySmall = displaySmall.adjust(true),
        displaySmallEmphasized = displaySmallEmphasized.adjust(true),
        headlineLarge = headlineLarge.adjust(true),
        headlineLargeEmphasized = headlineLargeEmphasized.adjust(true),
        headlineMedium = headlineMedium.adjust(true),
        headlineMediumEmphasized = headlineMediumEmphasized.adjust(true),
        headlineSmall = headlineSmall.adjust(true),
        headlineSmallEmphasized = headlineSmallEmphasized.adjust(true),
        titleLarge = titleLarge.adjust(true),
        titleLargeEmphasized = titleLargeEmphasized.adjust(true),
        titleMedium = titleMedium.adjust(true),
        titleMediumEmphasized = titleMediumEmphasized.adjust(true),
        titleSmall = titleSmall.adjust(true),
        titleSmallEmphasized = titleSmallEmphasized.adjust(true),
        bodyLarge = bodyLarge.adjust(),
        bodyLargeEmphasized = bodyLargeEmphasized.adjust(),
        bodyMedium = bodyMedium.adjust(),
        bodyMediumEmphasized = bodyMediumEmphasized.adjust(),
        bodySmall = bodySmall.adjust(),
        bodySmallEmphasized = bodySmallEmphasized.adjust(),
        labelLarge = labelLarge.adjust(),
        labelLargeEmphasized = labelLargeEmphasized.adjust(),
        labelMedium = labelMedium.adjust(),
        labelMediumEmphasized = labelMediumEmphasized.adjust(),
        labelSmall = labelSmall.adjust(),
        labelSmallEmphasized = labelSmallEmphasized.adjust(),
    )
}
