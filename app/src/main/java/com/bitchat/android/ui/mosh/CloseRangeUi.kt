package com.bitchat.android.ui.mosh

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.CloseRangeHint
import com.bitchat.android.mosh.CloseRangeReading
import com.bitchat.android.mosh.CloseRangeSignal
import com.bitchat.android.mosh.FindFlash
import com.bitchat.android.mosh.MoshFlash
import com.bitchat.android.mosh.SignalBand
import com.bitchat.android.mosh.SweepBearing
import com.bitchat.android.mosh.turningFast
import kotlinx.coroutines.delay

// Pink stands out against stage lights and most phone screens; one colour keeps the page simple.
private const val FLASH_COLOUR = FindFlash.PINK
private const val FLASH_COLOUR_NAME = "pink"
private const val BEARING_VALID_MS = 30_000L
private const val NO_ANSWER_MS = 120_000L

/** Live signal reading for [peerID] while the Find page is open for them, refreshed twice a second. */
@Composable
internal fun rememberCloseRangeReading(peerID: String?): CloseRangeReading? {
    var reading by remember(peerID) { mutableStateOf<CloseRangeReading?>(null) }
    if (peerID == null) return null
    DisposableEffect(peerID) {
        val unwatch = CloseRangeSignal.watch(peerID)
        onDispose { unwatch() }
    }
    LaunchedEffect(peerID) {
        while (true) { reading = CloseRangeSignal.reading(peerID, SystemClock.elapsedRealtime()); delay(500) }
    }
    return reading
}

/**
 * Close-range guidance for a friend inside GPS error: the Bluetooth signal as a band and a trend,
 * "Turn to find" (which way the signal is strongest while turning), and "make them flash".
 */
@Composable
internal fun CloseRangePanel(peerID: String, name: String, color: Color, compass: Compass, reading: CloseRangeReading?,
                             modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    // Scan and advertise at full speed while this is on screen (held 15 s after, see PowerManager).
    DisposableEffect(Unit) {
        val release = runCatching { com.bitchat.android.mesh.PowerManager.getInstance(context).acquireCloseRangeBoost() }.getOrNull()
        onDispose { release?.invoke() }
    }
    val heading by rememberUpdatedState(compass.headingDeg)
    val compassUsable by rememberUpdatedState(compass.available && !compass.needsCalibration)
    val headings = remember { ArrayDeque<Pair<Long, Double>>() }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var sweepStart by remember { mutableStateOf<Long?>(null) }
    var sweepSectors by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<Pair<SweepBearing.Result, Long>?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            heading?.let { h -> headings.addLast(now to h) }
            while (headings.isNotEmpty() && now - headings.first().first > SweepBearing.TURN_MS + 2_000) headings.removeFirst()
            // A sweep with an unsure compass would give a confident wrong arrow: stop it.
            if (!compassUsable) sweepStart = null
            sweepStart?.let { start ->
                val turned = headings.filter { it.first >= start }
                sweepSectors = turned.map { SweepBearing.sectorOf(it.second) }.toSet().size
                val done = now - start >= SweepBearing.TURN_MS || (sweepSectors == SweepBearing.SECTORS && now - start >= 12_000)
                if (done) {
                    val pairs = SweepBearing.pair(CloseRangeSignal.samplesSince(peerID, start), turned)
                    result = SweepBearing.estimate(pairs) to now
                    sweepStart = null
                }
            }
            delay(50)
        }
    }

    val band = reading?.band ?: SignalBand.NONE
    val sweeping = sweepStart != null
    val bearing = (result?.first as? SweepBearing.Result.Bearing)?.takeIf { now - result!!.second <= BEARING_VALID_MS }
    var calibrate by remember { mutableStateOf(false) }
    if (calibrate && !compass.needsCalibration) calibrate = false
    // Flash: one colour, no picker; the line under "Close" says which.
    val outgoing by MoshFlash.outgoing.collectAsState()
    val mine = outgoing[peerID]
    var flashFailed by remember { mutableStateOf(false) }
    var wall by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(mine?.state) { while (true) { wall = System.currentTimeMillis(); delay(1_000) } }
    val flashing = mine?.state == MoshFlash.OutState.ASKING || mine?.state == MoshFlash.OutState.FLASHING
    val sweepFailed = !sweeping && result != null && bearing == null && now - result!!.second <= BEARING_VALID_MS
    val hint = CloseRangeHint.of(
        name, band, reading?.trend?.words?.takeIf { !turningFast(headings.toList(), now) },
        sweepStart?.let { sweepSectors }, sweepFailed, result?.first == SweepBearing.Result.TurnMore, calibrate,
        mine?.state, FLASH_COLOUR_NAME, mine?.state == MoshFlash.OutState.ASKING && wall - mine.startedMs > NO_ANSWER_MS,
        flashFailed && mine == null, pointing = bearing != null && compass.headingDeg != null,
    )
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            // The arrow takes the room the word and the line leave.
            val arrowSide = (maxHeight - 170.dp).coerceIn(140.dp, minOf(maxWidth - 40.dp, 340.dp))
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                val h = compass.headingDeg
                if (bearing != null && h != null) {
                    DotArrow(bearing.deg - h, color, dim = false, side = arrowSide,
                        description = "$name is probably ${com.bitchat.android.mosh.directionWords(bearing.deg - h)}")
                } else {
                    DotArrow(null, color, dim = band == SignalBand.NONE, side = arrowSide, description = "Close by")
                }
                Spacer(Modifier.height(8.dp))
                Text(if (band == SignalBand.NONE) "Close" else band.words,
                    fontSize = 56.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 60.sp, textAlign = TextAlign.Center)
                Text(hint.text, fontSize = 17.sp, textAlign = TextAlign.Center,
                    color = if (hint.warn) amberText() else soft, modifier = Modifier.padding(top = 6.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                sweeping -> PillButton("Cancel", MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface,
                    Modifier.weight(1f)) { sweepStart = null }
                compass.available -> PillButton("Turn to find", MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary,
                    Modifier.weight(1f)) {
                    result = null
                    if (compass.needsCalibration) calibrate = true else { calibrate = false; sweepStart = SystemClock.elapsedRealtime() }
                }
            }
            if (!sweeping) PillButton(if (flashing) "Stop flashing" else "Flash $name",
                if (flashing) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                if (flashing) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary, Modifier.weight(1f)) {
                if (flashing) MoshFlash.stopAsking(peerID) else flashFailed = !MoshFlash.ask(context, peerID, FLASH_COLOUR)
            }
        }
    }
}

/**
 * Friends whose Bluetooth signal says they're next to you, while Find is on screen. Readings stay
 * in memory only while watched (as on the Finding page) and are never stored or sent.
 */
@Composable
internal fun rememberNextToYou(peerIDs: List<String>): Set<String> {
    var near by remember { mutableStateOf(emptySet<String>()) }
    val key = peerIDs.sorted().joinToString(",")
    DisposableEffect(key) {
        val stops = peerIDs.map { CloseRangeSignal.watch(it) }
        onDispose { stops.forEach { it() } }
    }
    LaunchedEffect(key) {
        while (true) {
            val now = SystemClock.elapsedRealtime()
            near = peerIDs.filter { p -> CloseRangeSignal.reading(p, now)?.band?.let { com.bitchat.android.mosh.NextToYou.from(it) } == true }.toSet()
            delay(1_000)
        }
    }
    return near
}
