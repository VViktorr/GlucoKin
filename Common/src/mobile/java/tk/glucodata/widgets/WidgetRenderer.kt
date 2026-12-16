package tk.glucodata.widgets

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import androidx.core.content.res.ResourcesCompat
import tk.glucodata.NotificationChartDrawer
import tk.glucodata.R
import tk.glucodata.WidgetAppearance
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class WidgetRenderer(private val context: Context) {
    private val density = context.resources.displayMetrics.density.coerceAtLeast(1f)

    fun render(
        kind: WidgetKind,
        config: WidgetConfig,
        snapshot: WidgetSnapshot,
        widthDp: Float,
        heightDp: Float,
        pxPerDp: Float,
        weather: WidgetWeather? = null,
        includeBackground: Boolean = true
    ): Bitmap {
        val width = max(1, (widthDp * pxPerDp).roundToInt())
        val height = max(1, (heightDp * pxPerDp).roundToInt())
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        if (includeBackground) drawBackground(canvas, width.toFloat(), height.toFloat(), config, snapshot)

        snapshot.statusText?.let {
            if (!snapshot.hasFreshReading && kind != WidgetKind.CLOCK_WEATHER) {
                drawStatus(canvas, width.toFloat(), height.toFloat(), it, config)
                return bitmap
            }
        }

        when (kind) {
            WidgetKind.RANGE -> drawRange(canvas, width.toFloat(), height.toFloat(), config, snapshot)
            WidgetKind.CLOCK_WEATHER -> drawClockWeather(
                canvas,
                width.toFloat(),
                height.toFloat(),
                config,
                snapshot,
                weather,
                pxPerDp
            )
        }
        return bitmap
    }

    /** Draw text directly: detached TextViews may retain an empty/clipped layout. */
    fun renderClockHeader(
        config: WidgetConfig, snapshot: WidgetSnapshot, widthDp: Float, heightDp: Float,
        pxPerDp: Float, weather: WidgetWeather?, includeBackground: Boolean,
        valueText: String, reserveTrendArrowSpace: Boolean
    ): Bitmap {
        val bitmap = render(WidgetKind.CLOCK_WEATHER, config, snapshot, widthDp, heightDp,
            pxPerDp, weather, includeBackground)
        val canvas = Canvas(bitmap)
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        val color = if (config.background == WidgetBackground.RANGE) Color.WHITE else foreground(config)
        val fontScale = context.resources.configuration.fontScale
        val mainSize = min(widthDp * .145f, heightDp * .46f) * config.glucoseScale / 100f * pxPerDp * fontScale
        val detailSize = min(widthDp * .050f, heightDp * .23f) * config.detailScale / 100f * pxPerDp * fontScale
        val hasWeather = config.showWeather && weather != null &&
            (config.showWeatherIcon || config.showTemperature)
        fun text(value: String, left: Float, right: Float, top: Float, bottom: Float,
                 size: Float, primary: Boolean, end: Boolean, tint: Int = color) {
            if (value.isBlank() || right <= left || bottom <= top) return
            val p = paint(size, tint, config, primary)
            // Only the visible glyphs occupy this bitmap row. Font-wide top/
            // bottom can include unrelated scripts and must not cap digit sizes.
            val bounds = Rect()
            fun extents(): Pair<Float, Float> {
                p.getTextBounds(value, 0, value.length, bounds)
                return if (bounds.height() > 0) bounds.top.toFloat() to bounds.bottom.toFloat()
                    else p.fontMetrics.ascent to p.fontMetrics.descent
            }
            val availableW = (right - left - 2f).coerceAtLeast(1f)
            val availableH = (bottom - top - 2f).coerceAtLeast(1f)
            val initial = extents()
            p.textSize *= min(1f, availableH / (initial.second - initial.first).coerceAtLeast(1f))
            extents()
            val span = max(p.measureText(value), bounds.right.toFloat()) - min(0f, bounds.left.toFloat())
            // Keep the selected text height when a wider clock/value reaches
            // its horizontal slot; fit width independently instead of undoing zoom.
            p.textScaleX = min(1f, availableW / span.coerceAtLeast(1f))
            val (a, b) = extents()
            p.textAlign = Paint.Align.LEFT
            val x = if (end) right - 1f - max(p.measureText(value), bounds.right.toFloat())
                else left + 1f - min(0f, bounds.left.toFloat())
            // Align visible glyph centers, not family-dependent line-box centers.
            // Font extents above still constrain size so accents cannot be clipped.
            val glyphTop = if (bounds.height() > 0) bounds.top.toFloat() else a
            val glyphBottom = if (bounds.height() > 0) bounds.bottom.toFloat() else b
            canvas.drawText(value, x, (top + bottom - glyphTop - glyphBottom) / 2f, p)
        }
        val now = java.util.Date()
        val sensorDays = snapshot.sensorDays?.takeIf { config.showSensorDays }
        val detailTop = if (sensorDays != null) h * .62f else h * .5f
        if (sensorDays != null) {
            val dayCount = sensorDays.total
            val remaining = sensorDays.remainingAt(now.time)
            val start = min(12f * pxPerDp, w * .08f)
            val availableWidth = w - start * 2f
            val gap = min(3f * pxPerDp, availableWidth / dayCount * .28f)
            val dash = (availableWidth - gap * (dayCount - 1)) / dayCount
            val pitch = dash + gap
            val y = h * .55f
            val thickness = min(2f * pxPerDp, h * .04f)
            val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            for (day in 0 until dayCount) {
                val fraction = (remaining - day).coerceIn(0f, 1f)
                val x = start + day * pitch
                markerPaint.color = 0x807F7F7F.toInt()
                canvas.drawRoundRect(x, y, x + dash, y + thickness,
                    thickness / 2f, thickness / 2f, markerPaint)
                if (fraction > 0f) {
                    markerPaint.color = if (day == 0) snapshot.sensorColor ?: color else color
                    canvas.drawRoundRect(x, y, x + dash * fraction, y + thickness,
                        thickness / 2f, thickness / 2f, markerPaint)
                }
            }
        }
        val clock = android.text.format.DateFormat.getTimeFormat(context).format(now)
        val date = android.text.format.DateFormat.format("EEEE, d MMMM", now).toString()
        text(clock, 12f * pxPerDp, w * (if (hasWeather) .30f else .48f), 0f, h / 2f, mainSize, true, false)
        fun detailRow(reading: String) {
            val dateLabel = if (config.showDate) date else ""
            if (dateLabel.isBlank() && reading.isBlank()) return
            val p = paint(detailSize, color, config, false)
            val left = 14f * pxPerDp
            val right = w - 12f * pxPerDp
            val gap = if (dateLabel.isNotBlank() && reading.isNotBlank()) 12f * pxPerDp else 0f
            val dateBounds = Rect()
            val readingBounds = Rect()
            fun measure(): Pair<Float, Float> {
                p.getTextBounds(dateLabel, 0, dateLabel.length, dateBounds)
                p.getTextBounds(reading, 0, reading.length, readingBounds)
                val fm = p.fontMetrics
                val width = p.measureText(dateLabel) + p.measureText(reading) +
                    max(0f, -dateBounds.left.toFloat()) + max(0f, -readingBounds.left.toFloat()) +
                    max(0f, dateBounds.right - p.measureText(dateLabel)) +
                    max(0f, readingBounds.right - p.measureText(reading))
                val height = max(fm.bottom, max(dateBounds.bottom, readingBounds.bottom).toFloat()) -
                    min(fm.top, min(dateBounds.top, readingBounds.top).toFloat())
                return width to height
            }
            // Fit the ENTIRE row once. Never independently shrink the date.
            repeat(2) {
                val (width, height) = measure()
                p.textSize *= min(1f, min((right - left - gap - 2f).coerceAtLeast(1f) / width.coerceAtLeast(1f),
                    (h - detailTop - 2f).coerceAtLeast(1f) / height.coerceAtLeast(1f)))
            }
            measure()
            val fm = p.fontMetrics
            val baseline = (detailTop + h - fm.top - fm.bottom) / 2f
            p.textAlign = Paint.Align.LEFT
            if (dateLabel.isNotBlank()) canvas.drawText(dateLabel,
                left - min(0f, dateBounds.left.toFloat()), baseline, p)
            if (reading.isNotBlank()) canvas.drawText(reading,
                right - max(p.measureText(reading), readingBounds.right.toFloat()), baseline, p)
        }
        val rightStart = if (hasWeather) w * .68f + 8f * pxPerDp else w * .50f
        if (snapshot.hasFreshReading) {
            val arrowSize = min(w * .10f, h * .40f)
            val endPadding = if (config.showArrow && snapshot.rate.isFinite())
                max(12f * pxPerDp, w * .07f + arrowSize / 2f + 8f * pxPerDp) else 12f * pxPerDp
            val value = valueText.takeIf { it.isNotBlank() } ?: snapshot.valueText.takeIf { it.isNotBlank() } ?: "—"
            text(value, rightStart, w - endPadding, 0f, h / 2f, mainSize, true, true,
                glucoseTextColor(snapshot, config))
            val detail = buildList {
                if (config.showDelta) snapshot.delta?.let { add(deltaText(it, snapshot.isMmol)) }
                if (config.showUnit) add(snapshot.unitText)
                if (config.showTime) snapshot.current?.let {
                    add(android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(it.timeMillis)))
                }
            }.joinToString("  ")
            detailRow(detail)
        } else {
            val status = snapshot.statusText?.takeIf { it.isNotBlank() } ?: context.getString(R.string.novalue)
            text("—", rightStart, w - 12f * pxPerDp, 0f, h / 2f, mainSize, true, true)
            detailRow(status)
        }
        return bitmap
    }

    fun describe(snapshot: WidgetSnapshot): String =
        snapshot.statusText ?: buildString {
            append(snapshot.valueText)
            if (snapshot.isMmol) append(" mmol/L") else append(" mg/dL")
            snapshot.delta?.let {
                append(", ")
                append(deltaText(it, snapshot.isMmol))
            }
        }

    private val night get() = (context.resources.configuration.uiMode and 0x30) == 0x20

    private fun foreground(config: WidgetConfig): Int {
        val original = if (night) Color.WHITE else 0xFF1D1B20.toInt()
        return if (config.background == WidgetBackground.SURFACE)
            WidgetAppearance.foreground(config.renderSkin, night, original) else original
    }

    private fun statisticsAccent(config: WidgetConfig, color: Int): Int {
        if (config.background != WidgetBackground.SURFACE) return color
        if (config.renderSkin == "AMOLED" || config.renderSkin == "CONTRAST" && night) {
            return androidx.core.graphics.ColorUtils.blendARGB(color, Color.WHITE, .42f)
        }
        if (config.renderSkin == "CONTRAST") {
            return androidx.core.graphics.ColorUtils.blendARGB(color, Color.BLACK, .32f)
        }
        return color
    }

    private fun rangeColor(value: Float, snapshot: WidgetSnapshot): Int = when {
        value < snapshot.range.veryLow -> 0xFFB3261E.toInt()
        value < snapshot.range.low -> 0xFFE65100.toInt()
        value <= snapshot.range.high -> 0xFF2E7D32.toInt()
        value <= snapshot.range.veryHigh -> 0xFFF57C00.toInt()
        else -> 0xFFB3261E.toInt()
    }

    private fun drawBackground(
        canvas: Canvas,
        w: Float,
        h: Float,
        config: WidgetConfig,
        snapshot: WidgetSnapshot
    ) {
        if (config.background == WidgetBackground.TRANSPARENT || config.opacity <= 0) return
        val surface = WidgetAppearance.surface(config.renderSkin, night)
        val base =
            if (config.background == WidgetBackground.RANGE && snapshot.current != null) {
                rangeColor(snapshot.current.primaryValue, snapshot)
            } else {
                surface
            }
        val color = Color.argb(
            (255 * config.opacity / 100f).roundToInt(),
            Color.red(base),
            Color.green(base),
            Color.blue(base)
        )
        // One explicit radius for every widget. Zero means the app draws a
        // rectangular surface and leaves any launcher masking entirely to Android.
        val radius = config.cornerRadiusDp.coerceIn(0, 24) * density
        canvas.drawRoundRect(
            0f,
            0f,
            w,
            h,
            radius,
            radius,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        )
    }

    fun glucoseTextColor(snapshot: WidgetSnapshot, config: WidgetConfig): Int = contentColor(snapshot, config)

    private fun contentColor(snapshot: WidgetSnapshot, config: WidgetConfig): Int {
        val fg = foreground(config)
        val value = snapshot.current?.primaryValue ?: return fg
        // The reading and trend share the glucose range colour. Skins only supply the fallback.
        return if (config.rangeColors) rangeColor(value, snapshot) else fg
    }

    private fun configuredTypeface(config: WidgetConfig, bold: Boolean): Typeface {
        val weight = if (bold) config.primaryFontWeight else config.secondaryFontWeight
        return tk.glucodata.FontCatalog.typeface(context, config.fontFamily, weight, false)
    }

    private fun paint(
        size: Float,
        color: Int,
        config: WidgetConfig,
        bold: Boolean = false
    ) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        textAlign = Paint.Align.CENTER
        typeface = configuredTypeface(config, bold)
        if (Build.VERSION.SDK_INT >= 26 && config.fontFamily == WidgetFontFamily.IBM_PLEX) {
            fontVariationSettings = "'wght' ${if (bold) config.primaryFontWeight else config.secondaryFontWeight}, 'wdth' 100"
        }
    }

    private fun fitText(
        text: String,
        maxW: Float,
        maxH: Float,
        color: Int,
        scale: Int,
        config: WidgetConfig,
        bold: Boolean = true,
        referenceScale: Int = 100
    ): Paint {
        var size = maxH * 0.82f * referenceScale / 100f
        val p = paint(size, color, config, bold)
        val measured = p.measureText(text)
        if (measured > maxW && measured > 0f) {
            size *= maxW / measured
            p.textSize = size
        }
        val fm = p.fontMetrics
        val textH = fm.bottom - fm.top
        if (textH > maxH && textH > 0f) {
            p.textSize *= maxH / textH
        }
        p.textSize *= scale.toFloat() / referenceScale
        val scaledMetrics = p.fontMetrics
        p.textSize *= min(1f, min(maxW / p.measureText(text).coerceAtLeast(1f),
            maxH / (scaledMetrics.bottom - scaledMetrics.top).coerceAtLeast(1f)))
        return p
    }

    private fun baselineCenter(p: Paint, cy: Float): Float {
        val fm = p.fontMetrics
        return cy - (fm.top + fm.bottom) / 2f
    }

    private fun drawStatus(
        canvas: Canvas,
        w: Float,
        h: Float,
        text: String,
        config: WidgetConfig
    ) {
        val fg = foreground(config)
        val p = fitText(text, w * 0.9f, h * 0.5f, fg, config.detailScale, config, false)
        val lines = if (p.measureText(text) <= w * 0.9f) listOf(text) else splitStatus(text)
        val lineH = p.textSize * 1.15f
        var y = h / 2f - (lines.size - 1) * lineH / 2f
        lines.forEach {
            canvas.drawText(it, w / 2f, baselineCenter(p, y), p)
            y += lineH
        }
    }

    private fun splitStatus(text: String): List<String> {
        val words = text.split(' ')
        if (words.size < 3) return listOf(text)
        val mid = words.size / 2
        return listOf(
            words.take(mid).joinToString(" "),
            words.drop(mid).joinToString(" ")
        )
    }

    internal fun drawTrendArrow(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        maxSize: Float,
        rate: Float,
        color: Int,
        isMmol: Boolean
    ) {
        if (!rate.isFinite() || maxSize <= 0f) return
        val requestedScale = (maxSize / (30f * density)).coerceIn(0.7f, 2.2f)
        val arrow = try {
            NotificationChartDrawer.drawArrow(context, rate, isMmol, color, requestedScale)
        } catch (_: Throwable) {
            null
        } ?: return
        val rawW = arrow.width.toFloat().coerceAtLeast(1f)
        val rawH = arrow.height.toFloat().coerceAtLeast(1f)
        val fit = maxSize / max(rawW, rawH)
        val drawW = max(1, (rawW * fit).roundToInt())
        val drawH = max(1, (rawH * fit).roundToInt())
        val left = (cx - drawW / 2f).roundToInt()
        val top = (cy - drawH / 2f).roundToInt()
        canvas.drawBitmap(
            arrow,
            null,
            Rect(left, top, left + drawW, top + drawH),
            null
        )
    }

    private fun weatherPaint(text: String, maxW: Float, maxH: Float, color: Int,
                             scale: Int, config: WidgetConfig): Paint {
        val p = paint(maxH * .82f * scale / 100f, color, config, false)
        val bounds = Rect()
        p.getTextBounds(text, 0, text.length, bounds)
        val height = if (bounds.height() > 0) bounds.height().toFloat()
            else p.fontMetrics.descent - p.fontMetrics.ascent
        p.textSize *= min(1f, maxH / height.coerceAtLeast(1f))
        p.getTextBounds(text, 0, text.length, bounds)
        val span = max(p.measureText(text), bounds.right.toFloat()) - min(0f, bounds.left.toFloat())
        p.textScaleX = min(1f, maxW / span.coerceAtLeast(1f))
        return p
    }

    private fun visibleBaseline(text: String, paint: Paint, centerY: Float): Float {
        val bounds = Rect()
        paint.getTextBounds(text, 0, text.length, bounds)
        return if (bounds.height() > 0) centerY - (bounds.top + bounds.bottom) / 2f
            else baselineCenter(paint, centerY)
    }

    private fun clockArrowSize(w: Float, h: Float, config: WidgetConfig): Float =
        min(min(w * .09f, h * .32f) * config.glucoseScale / 100f,
            min(w * .10f, h * .40f))

    private fun drawClockWeather(
        canvas: Canvas,
        w: Float,
        h: Float,
        c: WidgetConfig,
        s: WidgetSnapshot,
        weather: WidgetWeather?,
        pxPerDp: Float
    ) {
        val foreground = if (c.background == WidgetBackground.RANGE) Color.WHITE else foreground(c)

        fun componentScale(component: Int): Int =
            component.coerceIn(50, 260)

        val weatherCenterX = w * .44f - c.weatherShiftDp * pxPerDp
        if (c.showWeather && weather != null) {
            val symbol = when (weather.weatherCode) {
                0 -> "☀"
                1, 2 -> "⛅"
                3 -> "☁"
                in 45..48 -> "≋"
                in 51..67, in 80..82 -> "☂"
                in 71..77, in 85..86 -> "❄"
                in 95..99 -> "ϟ"
                else -> "☁"
            }

            val weatherBase = componentScale(c.weatherScale)
            val iconScale = (weatherBase * c.weatherIconScale / 100f).roundToInt()
            val tempScale = (weatherBase * c.temperatureScale / 100f).roundToInt()
            val iconMaxW = w * 0.11f
            val tempMaxW = w * 0.14f
            val gap = min(5f * pxPerDp, w * .02f)

            val temperature = "${weather.temperatureC}°"
            val iconPaint = if (c.showWeatherIcon)
                weatherPaint(symbol, iconMaxW, h * .46f, foreground, iconScale, c) else null
            val tempPaint = if (c.showTemperature)
                weatherPaint(temperature, tempMaxW, h * .46f, foreground, tempScale, c) else null
            val iconW = iconPaint?.measureText(symbol) ?: 0f
            val tempW = tempPaint?.measureText(temperature) ?: 0f
            val spacing = if (iconPaint != null && tempPaint != null) gap else 0f
            val groupWidth = iconW + spacing + tempW
            val center = weatherCenterX.coerceIn(
                max(w * .18f, groupWidth / 2f + 12f * pxPerDp).coerceAtMost(w * .54f), w * .54f)
            val start = center - groupWidth / 2f
            iconPaint?.let {
                canvas.drawText(symbol, start + iconW / 2f,
                    visibleBaseline(symbol, it, h * .25f), it)
            }
            tempPaint?.let {
                canvas.drawText(temperature, start + iconW + spacing + tempW / 2f,
                    visibleBaseline(temperature, it, h * .25f), it)
            }
        }

        val glucoseColor = if (s.hasFreshReading) contentColor(s, c) else foreground
        if (c.showArrow && s.hasFreshReading && s.rate.isFinite()) {
            drawTrendArrow(
                canvas, w * 0.93f, h * 0.25f,
                clockArrowSize(w, h, c),
                s.rate, glucoseColor, s.isMmol
            )
        }


    }
    private fun drawRange(
        canvas: Canvas,
        w: Float,
        h: Float,
        c: WidgetConfig,
        s: WidgetSnapshot
    ) {
        val split = w * 0.46f
        val glucoseColor = contentColor(s, c)
        val valueCenterX = split * 0.42f
        val valuePaint = fitText(
            s.valueText,
            split * 0.62f,
            h * 0.50f,
            glucoseColor,
            c.glucoseScale.coerceIn(50, 260),
            c,
            true
        )
        canvas.drawText(
            s.valueText,
            valueCenterX,
            baselineCenter(valuePaint, h * 0.40f),
            valuePaint
        )

        if (c.showArrow && s.rate.isFinite()) {
            drawTrendArrow(
                canvas,
                split * 0.82f,
                h * 0.38f,
                min(split * 0.24f, h * 0.30f) * c.glucoseScale / 100f,
                s.rate,
                glucoseColor,
                s.isMmol
            )
        }

        val details = buildList {
            if (c.showDelta) s.delta?.let { add(deltaText(it, s.isMmol)) }
            if (c.showUnit) add(s.unitText)
            if (c.showTime) s.current?.let {
                add(android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(it.timeMillis)))
            }
        }.joinToString("  ")
        if (details.isNotBlank()) {
            val detailPaint = fitText(
                details,
                split * 0.86f,
                h * 0.15f,
                foreground(c),
                c.detailScale.coerceIn(50, 260),
                c,
                false
            )
            canvas.drawText(
                details,
                split / 2f,
                baselineCenter(detailPaint, h * 0.78f),
                detailPaint
            )
        }

        val stats = s.stats(c.statsPeriod)
        val title =
            if (c.statsPeriod == WidgetStatsPeriod.TODAY) "TIR dziś"
            else if (c.statsPeriod == WidgetStatsPeriod.DAY) "TIR 24h"
            else "TIR 7d"
        val statsCenterX = split + (w - split) / 2f
        val titlePaint = fitText(
            title,
            w - split - 14 * density,
            h * 0.16f,
            foreground(c),
            c.detailScale.coerceIn(50, 260),
            c,
            false
        )
        canvas.drawText(title, statsCenterX, baselineCenter(titlePaint, h * 0.20f), titlePaint)

        val tir = (stats?.inRange?.times(100f))?.roundToInt()
        val tirText = tir?.let { "$it%" } ?: "—"
        val tirPaint = fitText(
            tirText,
            (w - split) * 0.82f,
            h * 0.46f,
            statisticsAccent(c, 0xFF2E7D32.toInt()),
            c.glucoseScale.coerceIn(50, 260),
            c,
            true
        )
        canvas.drawText(tirText, statsCenterX, baselineCenter(tirPaint, h * 0.52f), tirPaint)

        stats?.let {
            val avg =
                if (s.isMmol) String.format("%.1f", it.average) else it.average.roundToInt().toString()
            val avgText = "średnia $avg"
            val ap = fitText(
                avgText,
                w - split - 14 * density,
                h * 0.15f,
                foreground(c),
                c.detailScale.coerceIn(50, 260),
                c,
                false
            )
            canvas.drawText(avgText, statsCenterX, baselineCenter(ap, h * 0.82f), ap)
        }
    }

    fun deltaText(delta: Float, isMmol: Boolean): String {
        val sign = if (delta > 0) "+" else if (abs(delta) < 0.05f) "±" else ""
        return if (isMmol) sign + String.format("%.1f", delta) else sign + delta.roundToInt()
    }
}
