package tk.glucodata.ui

import tk.glucodata.ui.designsystem.LocalSkin
import tk.glucodata.ui.designsystem.sensorElapsedColor

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tk.glucodata.CloneTransport
import tk.glucodata.R

/** Space between the reading card and the sensor panel. */
internal val HeroSensorGap = 4.dp

// main5: both dashboard bars use 80 dp for a reading. Status text may need more room.
internal val DashboardBarHeight = 80.dp

private const val GEN1_WARMUP_MS = 60 * 60_000L

private const val HERO_SHARE = 0.7f
private const val SENSOR_SHARE = 0.3f
/** However little the reading needs, the sensor panel never becomes the larger card. */
private const val SENSOR_MAX_SHARE = 0.5f
/** The panel grows in whole steps, so a counter gaining a digit rarely moves the split. */
private val SensorGrowthStep = 8.dp

/**
 * The two cards' default widths in [availablePx] (the row less its gap): 70 / 30, rounded
 * the way a weighted `Row` rounds them. `first` is the reading card, `second` the panel.
 */
internal fun heroSensorBaseSplit(availablePx: Int): Pair<Int, Int> {
    val available = availablePx.coerceAtLeast(0)
    val unit = available / (HERO_SHARE + SENSOR_SHARE)
    var hero = (unit * HERO_SHARE).roundToInt()
    val sensor = (unit * SENSOR_SHARE).roundToInt()
    hero += (available - hero - sensor).sign
    return hero to available - hero
}

/**
 * How wide the sensor panel is. It keeps its 30% while its lines fit there; when they do
 * not, it takes width the reading card is not using, and nothing more.
 *
 * @param preferredPx the width at which none of the panel's own lines is cut.
 * @param heroNeedPx the width the reading card's content takes at its full size, or null
 *   when the card has nothing to give (a wrapped status line, paired sensors, a value that
 *   is already shrunk to fit).
 */
internal fun sensorPanelWidth(availablePx: Int, preferredPx: Int, heroNeedPx: Int?, stepPx: Int): Int {
    val base = heroSensorBaseSplit(availablePx).second
    if (heroNeedPx == null || preferredPx <= base) return base
    val limit = minOf(availablePx - heroNeedPx, (availablePx * SENSOR_MAX_SHARE).roundToInt())
    if (limit <= base) return base
    val step = stepPx.coerceAtLeast(1)
    val steps = (preferredPx - base + step - 1) / step
    return minOf(base + steps * step, limit)
}

/** Whether the panel's lines are cut even with all the width the reading card can spare. */
internal fun isSensorPanelCrowded(availablePx: Int, preferredPx: Int, heroRoomyNeedPx: Int?): Boolean =
    heroRoomyNeedPx != null &&
        preferredPx > heroSensorBaseSplit(availablePx).second &&
        preferredPx > availablePx - heroRoomyNeedPx

/**
 * The portrait header row: the reading card and, when there is a sensor, its panel, both
 * as tall as the taller of the two.
 *
 * A weighted `Row` gave the panel 30% whatever was in it, so on a narrow screen with a
 * large font its top line ran out of room while the reading card beside it stood half
 * empty. Here the panel asks for the width its lines need and the split moves into the
 * reading card's spare width — see [sensorPanelWidth]. With enough room for both, the
 * split is the same 70 / 30 as before.
 *
 * When the spare width is not enough and the reading card has a tighter arrangement to
 * fall back on, the row says so through [onPanelCrowded] and the card takes it.
 *
 * @param heroNeedPx see [sensorPanelWidth].
 * @param heroRoomyNeedPx what the reading card needs in the arrangement it would choose
 *   with the row to itself, or null when it has no tighter one. The answer to "is the
 *   panel crowded" is taken against this, never against the arrangement on screen, so
 *   it cannot flip back and forth.
 * @param content the reading card, then optionally the sensor panel.
 */
@Composable
internal fun HeroSensorSplit(
    heroNeedPx: Int?,
    heroRoomyNeedPx: Int?,
    onPanelCrowded: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    glucoseWidthPercent: Int? = null,
    stacked: Boolean = false,
    content: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()
    val need by rememberUpdatedState(heroNeedPx)
    val roomyNeed by rememberUpdatedState(heroRoomyNeedPx)
    val reportCrowded by rememberUpdatedState(onPanelCrowded)
    val widthPercent by rememberUpdatedState(glucoseWidthPercent)
    val stackPanels by rememberUpdatedState(stacked)
    // One policy for the life of the row: the need is read while measuring, so a new
    // reading costs a layout pass and the header's other animations cost none.
    val policy = remember(scope) {
        val panelWidth = AnimatedPanelWidth(scope)
        MeasurePolicy { measurables, constraints ->
            val hero = measurables[0]
            val sensor = measurables.getOrNull(1)
            val totalWidth = constraints.maxWidth
            if (sensor == null) {
                reportCrowded(false)
                val height = constraints.constrainHeight(hero.minIntrinsicHeight(totalWidth))
                val placeable = hero.measure(Constraints.fixed(totalWidth, height))
                return@MeasurePolicy layout(totalWidth, height) { placeable.placeRelative(0, 0) }
            }
            val gap = HeroSensorGap.roundToPx()
            if (stackPanels) {
                reportCrowded(false)
                val contentHeight = maxOf(hero.minIntrinsicHeight(totalWidth), sensor.minIntrinsicHeight(totalWidth))
                val maxPanelHeight = if (constraints.hasBoundedHeight) {
                    ((constraints.maxHeight - gap).coerceAtLeast(0)) / 2
                } else {
                    contentHeight
                }
                val height = minOf(contentHeight, maxPanelHeight)
                val size = Constraints.fixed(totalWidth, height)
                val sensorPlaceable = sensor.measure(size)
                val heroPlaceable = hero.measure(size)
                return@MeasurePolicy layout(totalWidth, constraints.constrainHeight(2 * height + gap)) {
                    sensorPlaceable.placeRelative(0, 0)
                    heroPlaceable.placeRelative(0, height + gap)
                }
            }
            val available = (totalWidth - gap).coerceAtLeast(0)
            val fixedPercent = widthPercent
            val sensorWidth = if (fixedPercent == null) {
                val heroNeed = need
                val base = heroSensorBaseSplit(available).second
                val preferred = sensor.maxIntrinsicWidth(Constraints.Infinity)
                reportCrowded(isSensorPanelCrowded(available, preferred, roomyNeed))
                val target = sensorPanelWidth(
                    availablePx = available,
                    preferredPx = preferred,
                    heroNeedPx = heroNeed,
                    stepPx = SensorGrowthStep.roundToPx()
                )
                // The move is animated, but the reading is never squeezed while it runs: when
                // the value grows a digit the panel gives the width back at once.
                panelWidth.widthFor(target, totalWidth)
                    .coerceIn(base, maxOf(base, available - (heroNeed ?: available)))
            } else {
                reportCrowded(false)
                available - available * fixedPercent.coerceIn(40, 70) / 100
            }
            val heroWidth = available - sensorWidth
            val height = constraints.constrainHeight(
                maxOf(hero.minIntrinsicHeight(heroWidth), sensor.minIntrinsicHeight(sensorWidth))
            )
            val heroPlaceable = hero.measure(Constraints.fixed(heroWidth, height))
            val sensorPlaceable = sensor.measure(Constraints.fixed(sensorWidth, height))
            layout(totalWidth, height) {
                heroPlaceable.placeRelative(0, 0)
                sensorPlaceable.placeRelative(heroWidth + gap, 0)
            }
        }
    }
    Layout(content = content, modifier = modifier, measurePolicy = policy)
}

/** The panel's width on its way to a new target. The first width, and a new row width, snap. */
private class AnimatedPanelWidth(private val scope: CoroutineScope) {
    private var width: Animatable<Int, AnimationVector1D>? = null
    private var rowWidth = -1

    fun widthFor(target: Int, rowWidth: Int): Int {
        val current = width
        if (current == null || rowWidth != this.rowWidth) {
            this.rowWidth = rowWidth
            width = Animatable(target, Int.VectorConverter)
            return target
        }
        if (current.targetValue != target) {
            scope.launch {
                current.animateTo(target, spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 1))
            }
        }
        return current.value
    }
}

/**
 * For a line that may be cut short (a sensor name, a status sentence): it is laid out in
 * the width it is given and never asks its card to grow for it.
 */
internal fun Modifier.neverWidensParent(): Modifier = this.then(NeverWidensParent)

private object NeverWidensParent : LayoutModifier {
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) = 0

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) = 0
}

/** Cover the elapsed part at the end edge, leaving the remaining part visible at the start. */
internal fun Modifier.sensorElapsedOverlay(progress: Float, color: Color): Modifier = drawBehind {
    val width = size.width * progress.coerceIn(0f, 1f)
    if (width > 0f) {
        val left = if (layoutDirection == LayoutDirection.Ltr) size.width - width else 0f
        drawRect(color, Offset(left, 0f), Size(width, size.height))
    }
}

/**
 * The sensor panel beside the reading: signal quality and reading age, the sensor's name,
 * and its lifetime (or its status when that matters more), over a fill showing how much
 * of the lifetime is used.
 */
@Composable
internal fun DashboardSensorPanel(
    displayName: String,
    isCloneSource: Boolean,
    cloneTransport: CloneTransport?,
    activeSensors: List<String>,
    /** The sensor's status, shown in place of the lifetime; null to show the lifetime. */
    statusText: String?,
    daysText: String,
    hoursRemaining: Long,
    stacked: Boolean,
    currentDay: Int,
    progress: Float,
    noiseLevel: Float,
    /** Null hides the reading-age counter. */
    readingMillis: Long?,
    sensorEndTimeMs: Long,
    containerColor: Color,
    contentColor: Color,
    shape: Shape,
    modifier: Modifier = Modifier,
    bluetoothRssi: Int? = null,
    warmupStartMs: Long = 0L,
) {
    fun remainingWarmupMs(): Long {
        val elapsed = System.currentTimeMillis() - warmupStartMs
        return if (warmupStartMs > 0L && elapsed in 0L until GEN1_WARMUP_MS) {
            GEN1_WARMUP_MS - elapsed
        } else 0L
    }
    val warmupRemainingMs by produceState(remainingWarmupMs(), warmupStartMs) {
        while (true) {
            val remaining = remainingWarmupMs()
            value = remaining
            if (remaining == 0L) break
            delay((remaining - 1L) % 60_000L + 1L)
        }
    }
    val warmingUp = warmupRemainingMs > 0L
    val warmupText = if (warmingUp) {
        stringResource(R.string.dashboard_sensor_ready_in_minutes, ((warmupRemainingMs + 59_999L) / 60_000L).toInt())
    } else null
    Card(
        modifier = modifier.height(DashboardBarHeight),
        border = tk.glucodata.ui.designsystem.contentBorder(),
        elevation = CardDefaults.cardElevation(defaultElevation = tk.glucodata.ui.designsystem.contentShadow()),
        colors = CardDefaults.cardColors(
            containerColor = if (warmingUp) MaterialTheme.colorScheme.errorContainer else containerColor,
            contentColor = contentColor,
        ),
        shape = shape
    ) {
        val compactSignal = !stacked && bluetoothRssi != null
        val compactLabel = MaterialTheme.typography.labelSmall.copy(lineHeight = 12.sp)
        val readingAgeStyle = when {
            stacked -> MaterialTheme.typography.titleMedium
            compactSignal -> compactLabel
            else -> MaterialTheme.typography.labelMedium
        }
        val bluetoothSignal: @Composable () -> Unit = {
            if (bluetoothRssi != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SensorLinkIcon(
                        state = SensorLinkState.UP,
                        rssi = bluetoothRssi,
                        color = contentColor,
                        waveHeight = if (stacked) 20.dp else 14.dp,
                    )
                    Text(
                        text = stringResource(R.string.ottai_rssi_dbm, bluetoothRssi),
                        style = readingAgeStyle.copy(fontFeatureSettings = "tnum"),
                        color = contentColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
        val scheme = MaterialTheme.colorScheme
        val skin = LocalSkin.current
        val elapsedColor = remember(scheme, skin, warmingUp, containerColor, contentColor) {
            scheme.sensorElapsedColor(if (warmingUp) scheme.errorContainer else containerColor, contentColor, skin)
        }
        val elapsedProgress = if (warmingUp) 1f - warmupRemainingMs.toFloat() / GEN1_WARMUP_MS else progress
        Box(Modifier.fillMaxSize().sensorElapsedOverlay(elapsedProgress, elapsedColor)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = SensorPanelPadding, vertical = if (compactSignal) 2.dp else 4.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.Start
            ) {
                // Signal quality (start) and how old the newest reading is (end). The
                // counter is opt-in via Display → Dashboard readouts.
                if (noiseLevel > 0f || readingMillis != null || warmupText != null) {
                    SignalQualityAndReadingAgeRow(
                        noiseLevel = noiseLevel,
                        readingMillis = readingMillis,
                        warmupText = warmupText,
                        contentColor = contentColor,
                        readingAgeStyle = readingAgeStyle,
                        readingAgeIconSize = if (stacked) 16.dp else 14.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = if (compactSignal) 0.dp else 4.dp)
                    )
                }

                val nameLine: @Composable () -> Unit = {
                    if (displayName.isNotEmpty()) {
                        SensorNameLine(
                            displayName = displayName,
                            isCloneSource = isCloneSource,
                            cloneTransport = cloneTransport,
                            activeSensors = activeSensors,
                            style = when {
                                stacked -> MaterialTheme.typography.labelLarge
                                compactSignal -> compactLabel
                                else -> MaterialTheme.typography.labelMedium
                            },
                            color = contentColor.copy(alpha = 0.7f)
                        )
                    }
                }
                if (stacked && bluetoothRssi != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) { nameLine() }
                        bluetoothSignal()
                    }
                } else {
                    nameLine()
                }

                val lifetime: @Composable () -> Unit = {
                    if (statusText != null) {
                        if (statusText.isNotEmpty()) {
                            Text(
                                text = statusText,
                                style = when {
                                    stacked -> MaterialTheme.typography.titleMedium
                                    compactSignal -> MaterialTheme.typography.labelMedium
                                    else -> MaterialTheme.typography.labelLarge
                                },
                                color = contentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.neverWidensParent()
                            )
                        }
                    } else {
                        val showRemainingHours = hoursRemaining in 0L..24L
                        val lifetimeText = if (showRemainingHours) "$hoursRemaining" + "h" else daysText
                        if (lifetimeText.isNotEmpty()) {
                            SensorLifetimeLine(
                                text = lifetimeText,
                                style = when {
                                    stacked -> MaterialTheme.typography.titleMedium
                                    compactSignal -> MaterialTheme.typography.labelMedium
                                    else -> MaterialTheme.typography.labelLarge
                                },
                                color = contentColor,
                                // The hourglass is the warning, so it always shows; the calendar
                                // is decoration and steps aside when the text needs its room.
                                iconIsDecorative = !showRemainingHours
                            ) {
                                if (showRemainingHours) {
                                    // Turns faster as the last hours run out.
                                    val duration = (500 + (1500 * (hoursRemaining / 24f))).toInt().coerceAtLeast(500)
                                    AnimatedHourglassIcon(
                                        color = contentColor.copy(alpha = 0.8f),
                                        modifier = Modifier.size(SensorPanelIconSize),
                                        cycleDuration = duration
                                    )
                                } else {
                                    CustomCalendarIcon(
                                        color = contentColor.copy(alpha = 0.6f),
                                        modifier = Modifier
                                            .size(SensorPanelIconSize)
                                            .padding(SensorPanelDrawnIconInset),
                                        currentDay = currentDay
                                    )
                                }
                            }
                        }
                    }
                }
                val expiry: @Composable (Modifier) -> Unit = { modifier ->
                    val expiryText = remember(sensorEndTimeMs) {
                        java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault())
                            .format(java.util.Date(sensorEndTimeMs))
                    }
                    Text(
                        text = expiryText,
                        style = when {
                            stacked -> MaterialTheme.typography.labelLarge
                            compactSignal -> compactLabel
                            else -> MaterialTheme.typography.labelMedium
                        },
                        color = contentColor.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = modifier,
                    )
                }
                if (stacked && sensorEndTimeMs > 0L) {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .padding(top = if (bluetoothRssi == null) 2.dp else 0.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(Modifier.weight(1f, fill = false)) { lifetime() }
                        expiry(Modifier)
                    }
                } else {
                    if (compactSignal && sensorEndTimeMs > 0L) {
                        expiry(Modifier.neverWidensParent())
                    }
                    if (statusText?.isNotEmpty() == true ||
                        (statusText == null && (daysText.isNotEmpty() || hoursRemaining in 0L..24L))
                    ) {
                        if (bluetoothRssi == null) Spacer(Modifier.height(4.dp))
                        lifetime()
                    }
                    if (!compactSignal && sensorEndTimeMs > 0L) {
                        expiry(Modifier.neverWidensParent().padding(top = 2.dp))
                    }
                }
                if (compactSignal) {
                    Box(Modifier.align(Alignment.End)) { bluetoothSignal() }
                }
            }
        }
    }
}

private val SensorPanelPadding = 12.dp
/**
 * Every line of the panel that leads with an icon uses this slot and this gap, so the
 * icons share one column and the text after them one left edge.
 */
internal val SensorPanelIconSize = 14.dp
internal val SensorPanelIconGap = 8.dp
/**
 * The calendar is drawn edge to edge while the font glyphs beside it keep the usual
 * margin inside their box; inset, it reads as the same size as they do.
 */
private val SensorPanelDrawnIconInset = 1.dp

/** The sensor's name, or where a clone's readings come from, then a dot per shown sensor. */
@Composable
private fun SensorNameLine(
    displayName: String,
    isCloneSource: Boolean,
    cloneTransport: CloneTransport?,
    activeSensors: List<String>,
    style: TextStyle,
    color: Color
) {
    Row(
        modifier = Modifier.neverWidensParent(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isCloneSource) {
            CloneSourceMark(
                transport = cloneTransport,
                showLabel = true,
                tint = color,
                textStyle = style,
            )
        } else {
            Text(
                text = displayName,
                style = style,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false) // shrinks to leave the dots their room
            )
        }

        // One dot per sensor on screen; a single sensor needs none.
        if (activeSensors.size > 1) {
            val sensorColors = remember(activeSensors) {
                tk.glucodata.SensorVisuals.distinctColorArgbMap(activeSensors)
            }
            Spacer(modifier = Modifier.width(8.dp))
            activeSensors.forEach { serial ->
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(
                            Color(
                                sensorColors.entries.firstOrNull { (selected, _) ->
                                    tk.glucodata.SensorIdentity.matches(selected, serial)
                                }?.value ?: tk.glucodata.SensorVisuals.colorArgb(serial)
                            ),
                            CircleShape
                        )
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
        }
    }
}

/**
 * The lifetime icon, then the lifetime ("5 / 15", "7h").
 *
 * Whether a decorative icon fits is decided while measuring, against the width this line
 * really gets, and its intrinsic width always counts the icon — so the panel asks for
 * the room to show it, and drops it only when that room is not there.
 */
@Composable
private fun SensorLifetimeLine(
    text: String,
    style: TextStyle,
    color: Color,
    iconIsDecorative: Boolean,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit
) {
    Layout(
        modifier = modifier,
        content = {
            icon()
            Text(
                text = text,
                style = style,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val iconMeasurable = measurables[0]
        val textMeasurable = measurables[1]
        val gap = SensorPanelIconGap.roundToPx()
        val iconWidth = iconMeasurable.maxIntrinsicWidth(loose.maxHeight)
        val showIcon = !iconIsDecorative || !constraints.hasBoundedWidth ||
            iconWidth + gap + textMeasurable.maxIntrinsicWidth(loose.maxHeight) <= constraints.maxWidth
        // An icon that is left out is not measured, and so neither placed nor drawn.
        val iconPlaceable = if (showIcon) iconMeasurable.measure(loose) else null
        val textX = if (iconPlaceable != null) iconPlaceable.width + gap else 0
        val textPlaceable = textMeasurable.measure(
            if (constraints.hasBoundedWidth) {
                loose.copy(maxWidth = (constraints.maxWidth - textX).coerceAtLeast(0))
            } else {
                loose
            }
        )
        val width = constraints.constrainWidth(textX + textPlaceable.width)
        val height = constraints.constrainHeight(maxOf(iconPlaceable?.height ?: 0, textPlaceable.height))
        layout(width, height) {
            iconPlaceable?.placeRelative(0, (height - iconPlaceable.height) / 2)
            textPlaceable.placeRelative(textX, (height - textPlaceable.height) / 2)
        }
    }
}
