package tk.glucodata.ui.screens

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeText
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tk.glucodata.Applic
import tk.glucodata.CurrentDisplaySource
import tk.glucodata.GlucosePoint
import tk.glucodata.Natives
import tk.glucodata.NotificationHistorySource
import tk.glucodata.Notify
import tk.glucodata.R
import tk.glucodata.TrendAccess
import tk.glucodata.UiRefreshBus
import tk.glucodata.ui.WearGlucoseStore
import tk.glucodata.ui.WearNavigationRow
import tk.glucodata.ui.components.TrendArrowCanvas

private const val TICK_MS = 30_000L

// Resolved for the selection's primary, not for whatever native calls current:
// with two sensors syncing the latter changed with every chunk.
private fun currentSnapshot(): CurrentDisplaySource.Snapshot? =
    runCatching {
        tk.glucodata.DemoGlucoseSource.resolve()?.snapshot ?: CurrentDisplaySource.resolveCurrent(
            preferredSensorId = tk.glucodata.ui.WearSensorSelection.resolve(),
        )
    }.getOrNull()

/**
 * The band colour for an alarm's value, or null while it is in range so the
 * caller keeps its own neutral tone. An alarm is worth colouring outright —
 * unlike the routine readouts, which follow the phone's value-colour setting.
 */
internal fun glucoseColor(snapshot: CurrentDisplaySource.Snapshot): Color? =
    tk.glucodata.ui.WearGlucoseColors.bandColorOrNull(snapshot.primaryValue, snapshot.isMmol)

/** The lane a view mode shows first, which is what a colour rule must judge. */
internal fun primaryLaneValue(point: GlucosePoint, viewMode: Int): Float =
    if (viewMode == 1 || viewMode == 3) {
        point.rawValue.takeIf { it.isFinite() && it > 0f } ?: point.value
    } else {
        point.value
    }

/** History stays available after its newest point stops representing current glucose. */
internal fun currentWearHeadlineReading(point: GlucosePoint?, viewMode: Int, now: Long): GlucosePoint? =
    point?.takeIf {
        it.timestamp > 0L && now - it.timestamp in 0L until Notify.glucosetimeout &&
            primaryLaneValue(it, viewMode).let { value -> value.isFinite() && value > 0f }
    }

/**
 * Trend velocity for each of [rows], measured over the ~35 minutes of [history]
 * leading up to that reading — the same window the hero uses, so a row's arrow
 * and the hero's agree on the newest reading.
 *
 * The sweep itself is in tk.glucodata.TrendWindows, where it can be tested;
 * the wear source set is not on the unit-test classpath.
 */
internal fun rowVelocities(
    history: List<GlucosePoint>,
    rows: List<GlucosePoint>,
    useRaw: Boolean,
    isMmol: Boolean,
): Map<Long, Float> = tk.glucodata.TrendWindows.velocities(history, rows, useRaw, isMmol)

internal fun trendArrow(rate: Float): String = runCatching {
    when (Natives.getxDripTrendName(rate)) {
        "DoubleUp" -> "↑↑"
        "SingleUp" -> "↑"
        "FortyFiveUp" -> "↗"
        "Flat" -> "→"
        "FortyFiveDown" -> "↘"
        "SingleDown" -> "↓"
        "DoubleDown" -> "↓↓"
        else -> ""
    }
}.getOrDefault("")

@Composable
fun MainScreen(
    onOpenSettings: () -> Unit,
    onOpenSensor: () -> Unit,
    onOpenReadings: () -> Unit,
    onOpenCalibrations: () -> Unit,
    onOpenJournal: () -> Unit = {},
    onCalibrateReading: (GlucosePoint) -> Unit = {},
    onAddJournalAt: ((GlucosePoint) -> Unit)? = null,
) {
    var snapshot by remember { mutableStateOf(currentSnapshot()) }
    var revision by remember { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var chartRangeIndex by remember { mutableIntStateOf(0) }
    var chartOwnsDrag by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        WearGlucoseStore.start()
        launch {
            UiRefreshBus.revision.collect {
                revision = it
                snapshot = currentSnapshot()
                now = System.currentTimeMillis()
            }
        }
        while (true) { delay(TICK_MS); snapshot = currentSnapshot(); now = System.currentTimeMillis() }
    }

    // Readings come from the shared snapshot: the home list used to run its own
    // main-thread history read on every refresh, on top of the chart's.
    val storeSnapshot by WearGlucoseStore.snapshot.collectAsState()
    val isMmol = snapshot?.isMmol ?: storeSnapshot.isMmol
    val viewMode = storeSnapshot.viewMode
    val recent = remember(storeSnapshot) { WearGlucoseStore.recent(count = 6) }
    val newestReading = recent.firstOrNull()
    val deltaContext = LocalContext.current
    val deltaSettings = remember(deltaContext) { tk.glucodata.settings.DisplayDeltaSettings(deltaContext) }
    val deltaState by deltaSettings.state.collectAsState(tk.glucodata.settings.DisplayDeltaSettings.State())
    val showDelta = deltaState.wearEnabled
    val deltaText by androidx.compose.runtime.key(storeSnapshot, deltaState, isMmol) {
        androidx.compose.runtime.produceState("") {
            value = ""
            if (showDelta && newestReading != null && !storeSnapshot.sensorId.isNullOrBlank()) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val history = NotificationHistorySource.getDisplayHistory(
                        newestReading.timestamp - 20 * 60_000L, isMmol, storeSnapshot.sensorId
                    )
                    tk.glucodata.DisplayDeltaSource.format(
                        true, history, storeSnapshot.sensorId, newestReading.timestamp, viewMode, isMmol,
                        deltaState.intervalMinutes,
                        System.currentTimeMillis(), tk.glucodata.Notify.glucosetimeout
                    )
                }
            }
        }
    }
    // One pass over the shared history gives every row its own arrow, instead of
    // each row walking the snapshot again on the main thread.
    val velocities = remember(storeSnapshot, recent, isMmol) {
        rowVelocities(storeSnapshot.readings, recent, storeSnapshot.isRawMode, isMmol)
    }
    val rowPeers = remember(storeSnapshot, recent, isMmol) {
        readingPeers(recent, storeSnapshot.peers, isMmol)
    }
    val primaryIdentity = remember(storeSnapshot.sensorId, storeSnapshot.peers) {
        if (storeSnapshot.peers.isEmpty()) null
        else tk.glucodata.ui.WearSensorSelection.colorOf(storeSnapshot.sensorId)
    }
    // The other shown sensors' newest readings, for the hero's peer chips.
    val peerReadings = remember(storeSnapshot, isMmol, now / TICK_MS) {
        peerReadings(storeSnapshot.peers, isMmol, now)
    }

    ScreenScaffold(timeText = { TimeText() }) {
        ScalingLazyColumn(
            contentPadding = PaddingValues(top = 34.dp, bottom = 28.dp),
            userScrollEnabled = !chartOwnsDrag,
        ) {
            item {
                val snap = snapshot
                val headlineReading = currentWearHeadlineReading(newestReading, viewMode, now)
                // The chart IS the first screen: it takes the entire viewport
                // and the hero floats over it instead of stacking above.
                val showHomeChart = tk.glucodata.ui.theme.watchDisplayFlag("home_chart", true)
                Box(Modifier.fillParentMaxHeight(if (showHomeChart) 0.86f else 0.40f).fillMaxWidth()) {
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    // Where the hero actually ends, measured rather than guessed,
                    // so the scrub chip butts straight against it instead of
                    // landing over the curve at a hand-tuned offset.
                    var heroBottom by remember { mutableStateOf(HERO_TOP_OFFSET) }
                    val headlineModifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = -HERO_TOP_OFFSET)
                        .onSizeChanged {
                            heroBottom = with(density) {
                                (it.height.toDp() - HERO_TOP_OFFSET).coerceAtLeast(0.dp)
                            }
                        }
                    if (showHomeChart) InteractiveWearChartPanel(
                        initialRangeIndex = 0,
                        requestInitialFocus = false,
                        rangeIndexOverride = chartRangeIndex,
                        showRangeOverlay = true,
                        showEmptyPlaceholder = false,
                        onRangeIndexChange = { chartRangeIndex = it },
                        onGestureOwnership = { chartOwnsDrag = it },
                        // The scrub chip acts on the reading it shows, the same
                        // way the hero and the rows act on theirs.
                        onSelectedReadingClick = onCalibrateReading,
                        headlineTopPadding = heroBottom,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (headlineReading != null) {
                        HeroCard(
                            point = headlineReading,
                            isMmol = isMmol,
                            viewMode = viewMode,
                            deltaText = if (showDelta) deltaText else "",
                            sensorId = snap?.sensorId,
                            // Do not borrow the rate of a different (newer/older) reading.
                            velocity = snap?.takeIf { it.timeMillis == headlineReading.timestamp &&
                                it.viewMode == viewMode }?.rate?.takeIf { it.isFinite() }
                                ?: velocities[headlineReading.timestamp] ?: 0f,
                            peers = peerReadings,
                            onClick = { onCalibrateReading(headlineReading) },
                            onPeerClick = { tk.glucodata.ui.WearSensorSelection.makePrimary(it) },
                            modifier = headlineModifier,
                        )
                    } else {
                        WearMissingGlucose(
                            modifier = headlineModifier
                                .clip(RoundedCornerShape(24.dp))
                                .background(MaterialTheme.colorScheme.background.copy(alpha = 0.60f))
                                .padding(horizontal = 12.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.displayLarge.copy(
                                fontSize = if (tk.glucodata.ui.theme.watchDisplayFlag("large_digits", false)) 50.sp else 44.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                    }
                }
            }
            if (recent.isNotEmpty()) {
                items(recent, key = { it.timestamp }) { point ->
                    ReadingRow(
                        point = point,
                        isMmol = isMmol,
                        viewMode = viewMode,
                        velocity = velocities[point.timestamp] ?: 0f,
                        peers = rowPeers[point.timestamp].orEmpty(),
                        primaryColorArgb = primaryIdentity,
                        // Tapping a reading acts on that reading, as on the
                        // phone: it calibrates against it, or edits the
                        // calibration it already carries.
                        onClick = { onCalibrateReading(point) },
                        onAddJournal = onAddJournalAt
                            ?.takeIf { ReadingActions.journalAvailable() }
                            ?.let { add -> { add(point) } },
                        modifier = Modifier.padding(horizontal = 18.dp),
                    )
                }
                // The phone puts History under the readings; same here.
                item {
                    Box(Modifier.padding(horizontal = 18.dp)) {
                        WearNavigationRow(stringResource(R.string.historyname), onClick = onOpenReadings)
                    }
                }
            }
            item {
                SensorCard(
                    snapshot?.sensorId,
                    revision,
                    now,
                    onOpenSensor,
                    modifier = Modifier.padding(horizontal = 18.dp),
                )
            }
            item {
                Box(Modifier.padding(horizontal = 18.dp)) {
                    WearNavigationRow(stringResource(R.string.calibration), onClick = onOpenCalibrations)
                }
            }
            // Only offered when the phone reports the journal as enabled, so the
            // row never leads to a screen that can do nothing.
            if (ReadingActions.journalAvailable()) {
                item {
                    Box(Modifier.padding(horizontal = 18.dp)) {
                        WearNavigationRow(stringResource(R.string.journal_title), onClick = onOpenJournal)
                    }
                }
            }
            item {
                Box(Modifier.padding(horizontal = 18.dp)) {
                    WearNavigationRow(stringResource(R.string.settings), onClick = onOpenSettings)
                }
            }
        }
    }
}

@Composable
private fun SensorCard(
    sensorId: String?,
    revision: Long,
    now: Long,
    onOpenSensor: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val id = sensorId
        ?: runCatching { Natives.lastsensorname() }.getOrNull().takeUnless { it.isNullOrEmpty() }
        ?: return
    val sensor = remember(id, now / 60_000L) { loadWearSensorPresentation(id, now) }
    // Keep the 30-day history lookup inside loadWearSensorPresentation on its
    // 1-minute cadence, while refreshing the label immediately when WearPrefsSync
    // or a live BLE name update bumps UiRefreshBus.revision.
    val displayName = remember(id, revision, sensor.displayName) {
        tk.glucodata.SensorDisplayName.resolve(id)
    }
    val progressColor = when {
        (sensor.lifecycleProgress ?: 0f) >= 0.95f -> MaterialTheme.colorScheme.error
        (sensor.lifecycleProgress ?: 0f) >= 0.80f -> MaterialTheme.colorScheme.tertiary
        else -> Color(0xFF66BB6A)
    }
    val edgeTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val signalText = sensor.rssi?.let { "$it dBm" }
        ?: compactReadingAge(sensor.lastReadingMs, now)
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .drawBehind {
                val edgeWidth = 5.dp.toPx()
                drawRect(edgeTrackColor, size = Size(edgeWidth, size.height))
                sensor.lifecycleProgress?.let { progress ->
                    val fillHeight = size.height * progress.coerceIn(0f, 1f)
                    drawRect(
                        progressColor,
                        topLeft = Offset(0f, size.height - fillHeight),
                        size = Size(edgeWidth, fillHeight),
                    )
                }
            }
            .clickable(onClick = onOpenSensor)
            .padding(start = 17.dp, end = 13.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                displayName,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            sensor.dayValueText.takeIf { it.isNotEmpty() }?.let { dayValue ->
                Text(
                    stringResource(R.string.wear_sensor_day_format, dayValue),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            signalText?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ReadingRow(
    point: GlucosePoint,
    isMmol: Boolean,
    viewMode: Int,
    velocity: Float,
    onClick: () -> Unit,
    peers: List<WearReadingPeer> = emptyList(),
    primaryColorArgb: Int? = null,
    onAddJournal: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val formatter = remember(context) { DateFormat.getTimeFormat(context) }
    val action = remember(point.timestamp) { ReadingActions.resolve(point.timestamp) }
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    formatter.format(Date(point.timestamp)),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Sits just right of the time, where the phone's rows put it:
                // the row calibrates, the "+" logs against that reading.
                if (onAddJournal != null) {
                    Box(
                        Modifier
                            .padding(start = 4.dp)
                            .size(20.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable(onClick = onAddJournal),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "+",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            // A reading that already carries a calibration shows it, so tapping
            // is understood as editing rather than adding another.
            if (action.hasCalibration) {
                Text(
                    formatWearGlucose(
                        if (isMmol) action.calibrationUserValueMgdl / 18.0182f
                        else action.calibrationUserValueMgdl,
                        isMmol,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        ReadingValues(point, viewMode, isMmol, velocity, peers, primaryColorArgb)
    }
}

/**
 * A reading rendered in the sensor's view mode: the auto lane, the raw lane, or
 * both as "4,4 · 3,1" with the secondary lane subdued, exactly as the phone
 * draws it. Values arrive from [tk.glucodata.ui.WearGlucoseStore] already
 * calibrated, so no correction is applied a second time here.
 */
@Composable
internal fun WearGlucoseValue(
    point: GlucosePoint,
    isMmol: Boolean,
    viewMode: Int,
    style: androidx.compose.ui.text.TextStyle,
    primaryColor: Color,
    modifier: Modifier = Modifier,
) {
    val dvs = remember(point.timestamp, point.value, point.rawValue, viewMode, isMmol) {
        tk.glucodata.ui.DisplayValueResolver.resolve(
            autoValue = point.value,
            rawValue = point.rawValue,
            viewMode = viewMode,
            isMmol = isMmol,
        )
    }
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
    Text(
        text = tk.glucodata.ui.buildGlucoseString(
            dvs = dvs,
            primaryColor = primaryColor,
            secondaryColor = secondary,
            unitColor = secondary.copy(alpha = 0.6f),
            tertiaryColor = secondary.copy(alpha = 0.55f),
        ),
        // Time, value and arrow have to share a narrow round screen; wrapping a
        // two-lane value onto a second line would break the row's rhythm.
        style = style,
        maxLines = 1,
        modifier = modifier,
    )
}

/**
 * Row-sized style for a reading. A second lane roughly doubles the width the
 * value needs, so the dual modes step down one size rather than crowd out the
 * arrow; a single lane keeps the row's usual [singleLane] size.
 */
@Composable
internal fun readingValueStyle(
    viewMode: Int,
    singleLane: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.titleMedium,
    dualLane: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.bodyMedium,
): androidx.compose.ui.text.TextStyle =
    if (viewMode == 2 || viewMode == 3) dualLane else singleLane

/** How far the hero is lifted above the chart's top edge. */
internal val HERO_TOP_OFFSET = 18.dp

@Composable
internal fun HeroCard(
    point: GlucosePoint,
    isMmol: Boolean,
    viewMode: Int,
    sensorId: String?,
    velocity: Float,
    peers: List<PeerReading> = emptyList(),
    deltaText: String = "",
    onClick: (() -> Unit)? = null,
    onPeerClick: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    // The big number must be the same value the readings row below shows: the
    // hero used to resolve its own snapshot through CurrentDisplaySource while
    // the list came from NotificationHistorySource, so the two disagreed and
    // the hero looked stale against its own list.
    val primaryValue = remember(point.value, point.rawValue, viewMode) {
        primaryLaneValue(point, viewMode)
    }
    val neutral = MaterialTheme.colorScheme.onSurface
    // Same rule as the phone hero: the number is neutral unless the user has
    // value range colours on, and the container carries the band tint instead.
    val valueColor = tk.glucodata.ui.WearGlucoseColors.valueColor(primaryValue, isMmol, neutral)
    val scrim = MaterialTheme.colorScheme.background.copy(alpha = 0.60f)
    val tint = tk.glucodata.ui.WearGlucoseColors.heroTint(primaryValue, isMmol, isFresh = true)
    val background = tint?.let { (tone, fraction) ->
        androidx.compose.ui.graphics.lerp(scrim, tone.copy(alpha = scrim.alpha), fraction)
    } ?: scrim
    // Floating pill over the chart: wraps content, translucent scrim so the
    // curve stays visible behind it. The peers' chips sit in a row under the
    // value, as they do in the phone's hero.
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(background)
            .padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
    val route = tk.glucodata.WatchReadingRoutes.find(point.sensorSerial ?: sensorId, point.timestamp)
    if (route != null) {
        val label = if (route == tk.glucodata.WatchReadingRoutes.Route.LOCAL) R.string.watch_reading_local else R.string.watch_reading_phone
        val clock = android.text.format.DateFormat.getTimeFormat(androidx.compose.ui.platform.LocalContext.current)
        Text(stringResource(label) + " · " + clock.format(java.util.Date(point.timestamp)),
            style = MaterialTheme.typography.labelSmall)
    }
    Row(
        // Tapping the hero acts on the reading it shows, as tapping a row
        // acts on that row's — the phone's hero behaves the same way.
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val dvs = remember(point.timestamp, point.value, point.rawValue, viewMode, isMmol) {
            tk.glucodata.ui.DisplayValueResolver.resolve(
                autoValue = point.value,
                rawValue = point.rawValue,
                viewMode = viewMode,
                isMmol = isMmol,
            )
        }
        Text(
            dvs.primaryStr,
            style = MaterialTheme.typography.displayLarge.copy(
                fontSize = if (tk.glucodata.ui.theme.watchDisplayFlag("large_digits", false)) 50.sp else 44.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = valueColor,
            maxLines = 1,
        )
        // The extra lanes ride alongside rather than inline at hero size: nine
        // characters at 44sp run off the side of a round screen, and the point
        // of the secondary lane is comparison, not prominence.
        val extraLanes = listOfNotNull(dvs.secondaryStr, dvs.tertiaryStr)
        if (extraLanes.isNotEmpty()) {
            Column(
                Modifier.padding(start = 5.dp),
                horizontalAlignment = Alignment.Start,
            ) {
                extraLanes.forEachIndexed { index, lane ->
                    Text(
                        lane,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                            .copy(alpha = if (index == 0) 0.85f else 0.6f),
                        maxLines = 1,
                    )
                }
            }
        }
        TrendArrowCanvas(
            velocity = velocity,
            pulseKey = point.timestamp,
            modifier = Modifier.size(28.dp).padding(start = 4.dp),
            color = valueColor,
        )
    }
    if (deltaText.isNotEmpty()) {
        Text("Δ $deltaText", style = MaterialTheme.typography.labelMedium, color = valueColor)
    }
    if (peers.isNotEmpty()) {
        HeroPeerStrip(
            peers = peers,
            contentColor = neutral,
            onPeerClick = onPeerClick,
            modifier = Modifier.padding(bottom = 4.dp),
        )
    }
    }
}

/** A peer's newest reading, for a chip in the hero. */
internal data class PeerReading(
    val sensorId: String,
    val primaryStr: String,
    val secondaryStr: String?,
    val velocity: Float,
    val colorArgb: Int,
)

/**
 * The newest reading of each peer that has one inside the staleness window,
 * formatted in that peer's own view mode. Nothing is shown for a peer that has
 * gone quiet — the phone's hero drops those chips too.
 */
internal fun peerReadings(
    peers: List<WearGlucoseStore.PeerSeries>,
    isMmol: Boolean,
    now: Long,
): List<PeerReading> = peers.mapNotNull { peer ->
    val newest = peer.readings.lastOrNull() ?: return@mapNotNull null
    if (now - newest.timestamp >= tk.glucodata.Notify.glucosetimeout) return@mapNotNull null
    val dvs = tk.glucodata.ui.DisplayValueResolver.resolve(
        autoValue = newest.value,
        rawValue = newest.rawValue,
        viewMode = peer.viewMode,
        isMmol = isMmol,
    )
    val velocity = rowVelocities(peer.readings, listOf(newest), peer.isRawMode, isMmol)[newest.timestamp] ?: 0f
    PeerReading(peer.sensorId, dvs.primaryStr, dvs.secondaryStr, velocity, peer.colorArgb)
}

/**
 * Compact per-peer chips: identity dot, the value (and second lane when the
 * peer's mode has one), a small arrow. The phone's hero has the same strip,
 * and tapping a chip there makes that sensor the primary; here too.
 */
@Composable
private fun HeroPeerStrip(
    peers: List<PeerReading>,
    contentColor: Color,
    onPeerClick: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        peers.forEach { peer ->
            val identity = Color(peer.colorArgb)
            val textColor = androidx.compose.ui.graphics.lerp(
                contentColor,
                identity,
                tk.glucodata.SensorVisuals.PEER_TEXT_BLEND,
            )
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(identity.copy(alpha = 0.14f))
                    .then(
                        onPeerClick?.let { act -> Modifier.clickable { act(peer.sensorId) } } ?: Modifier,
                    )
                    .padding(horizontal = 7.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(5.dp)
                        .background(identity.copy(alpha = 0.9f), androidx.compose.foundation.shape.CircleShape),
                )
                Text(
                    peer.primaryStr,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = textColor,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 4.dp),
                )
                peer.secondaryStr?.let { secondary ->
                    Text(
                        " · $secondary",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = textColor.copy(alpha = 0.72f),
                        maxLines = 1,
                    )
                }
                TrendArrowCanvas(
                    velocity = peer.velocity,
                    pulseKey = null,
                    modifier = Modifier.size(12.dp).padding(start = 3.dp),
                    color = textColor,
                )
            }
        }
    }
}
