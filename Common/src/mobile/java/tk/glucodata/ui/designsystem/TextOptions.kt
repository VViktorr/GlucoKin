package tk.glucodata.ui.designsystem

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight

// Apply once to the original font styles. Keep the system font scale and fixed-size readouts.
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
    return copy(
        titleLarge = titleLarge.adjust(true), titleMedium = titleMedium.adjust(true),
        titleSmall = titleSmall.adjust(true), headlineLarge = headlineLarge.adjust(true),
        headlineMedium = headlineMedium.adjust(true), headlineSmall = headlineSmall.adjust(true),
        bodyLarge = bodyLarge.adjust(), bodyMedium = bodyMedium.adjust(), bodySmall = bodySmall.adjust(),
        labelLarge = labelLarge.adjust(), labelMedium = labelMedium.adjust(), labelSmall = labelSmall.adjust()
    )
}
