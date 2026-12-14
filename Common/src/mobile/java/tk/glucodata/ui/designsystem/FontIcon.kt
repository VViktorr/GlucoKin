package tk.glucodata.ui.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

internal val FontIcon: ImageVector by lazy {
    ImageVector.Builder("FontSize", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.2f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(2f, 19f)
            lineTo(7f, 5f)
            lineTo(12f, 19f)
            moveTo(3.6f, 14.5f)
            horizontalLineTo(10.4f)
            moveTo(15f, 10.8f)
            curveTo(18f, 9f, 21.5f, 10f, 21.5f, 13.4f)
            verticalLineTo(19f)
            moveTo(21.5f, 14.1f)
            curveTo(18f, 13.5f, 15f, 14.3f, 15f, 16.8f)
            curveTo(15f, 20.2f, 20.1f, 19.8f, 21.5f, 17f)
        }
    }.build()
}
