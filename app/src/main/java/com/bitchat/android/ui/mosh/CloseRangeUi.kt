package com.bitchat.android.ui.mosh

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.CloseRangeReading
import com.bitchat.android.mosh.CloseRangeSignal
import com.bitchat.android.mosh.FindFlash
import com.bitchat.android.mosh.MoshFlash
import com.bitchat.android.mosh.SignalBand
import com.bitchat.android.mosh.SweepBearing
import com.bitchat.android.mosh.turningFast
import kotlinx.coroutines.delay

private val FLASH_COLOURS = listOf(FindFlash.PINK to "Pink", FindFlash.CYAN to "Blue", FindFlash.YELLOW to "Yellow", FindFlash.GREEN to "Green")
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
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth()) {
    // Centred in the space above the buttons; the arrow grows into whatever room the rest leaves.
    val arrowSide = (maxHeight - 470.dp).coerceIn(140.dp, minOf(maxWidth - 64.dp, 320.dp))
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        val h = compass.headingDeg
        if (bearing != null && h != null) {
            DotArrow(bearing.deg - h, color, dim = false, side = arrowSide,
                description = "$name is probably ${com.bitchat.android.mosh.directionWords(bearing.deg - h)}")
            Text("$name is probably this way", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        } else {
            DotArrow(null, color, dim = band == SignalBand.NONE, side = arrowSide, description = "Close by")
        }
        Spacer(Modifier.height(8.dp))
        Text(if (band == SignalBand.NONE) "Close" else band.words, fontSize = 56.sp, fontWeight = FontWeight.ExtraBold,
            lineHeight = 60.sp, textAlign = TextAlign.Center)
        val trend = reading?.trend?.words
        Text(
            when {
                sweeping -> "Hold the phone at your chest and turn slowly all the way round ($sweepSectors of 8)"
                band == SignalBand.NONE -> "No Bluetooth signal from $name yet. Keep this page open."
                trend != null && !turningFast(headings.toList(), now) -> trend
                else -> "Bluetooth signal from $name. Walk a few steps and watch it change."
            },
            fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp),
        )
        if (!sweeping && result != null && bearing == null && now - result!!.second <= BEARING_VALID_MS) {
            Text(when (result!!.first) {
                SweepBearing.Result.TurnMore -> "Turn all the way round, slowly, then try again."
                else -> "Couldn't tell. Try again a few steps away from walls and crowds."
            }, fontSize = 15.sp, color = MoshColors.Amber, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        }
        Spacer(Modifier.height(16.dp))
        when {
            !compass.available -> Text("No compass on this phone, so Turn to find can't work here.", fontSize = 14.sp, color = soft,
                textAlign = TextAlign.Center)
            compass.needsCalibration -> Text("Compass unsure: move your phone in a figure of 8, then Turn to find.",
                fontSize = 14.sp, color = MoshColors.Amber, textAlign = TextAlign.Center)
            sweeping -> PillButton("Cancel", MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface,
                Modifier.fillMaxWidth()) { sweepStart = null }
            else -> PillButton("Turn to find", MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary,
                Modifier.fillMaxWidth()) { result = null; sweepStart = SystemClock.elapsedRealtime() }
        }
        Spacer(Modifier.height(20.dp))
        FlashAsk(peerID, name)
        Spacer(Modifier.height(16.dp))
    }
    }
}

@Composable
private fun FlashAsk(peerID: String, name: String) {
    val context = LocalContext.current
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val outgoing by MoshFlash.outgoing.collectAsState()
    val mine = outgoing[peerID]
    var colour by remember { mutableIntStateOf(FindFlash.PINK) }
    var failed by remember { mutableStateOf(false) }
    var wall by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(mine?.state) { while (true) { wall = System.currentTimeMillis(); delay(1_000) } }
    val colourName = FLASH_COLOURS.firstOrNull { it.first == (mine?.color ?: colour) }?.second?.lowercase() ?: ""
    Text("Make $name's phone flash", fontSize = 16.sp, fontWeight = FontWeight.Bold)
    Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        FLASH_COLOURS.forEach { (c, label) ->
            val picked = c == colour
            Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0xFF000000.toInt() or c))
                .border(if (picked) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                .semantics { contentDescription = label; selected = picked }
                .clickable(role = Role.RadioButton) { colour = c })
        }
    }
    val status = when (mine?.state) {
        MoshFlash.OutState.ASKING -> if (wall - mine.startedMs > NO_ANSWER_MS) "No answer from $name yet." else "Asking $name…"
        MoshFlash.OutState.FLASHING -> "$name's screen is flashing $colourName. Look around for it."
        MoshFlash.OutState.NOT_NOW -> "$name said not now."
        MoshFlash.OutState.STOPPED -> "$name stopped flashing."
        null -> if (failed) "Couldn't reach $name. Try again in a moment." else null
    }
    val active = mine?.state == MoshFlash.OutState.ASKING || mine?.state == MoshFlash.OutState.FLASHING
    PillButton(if (active) "Stop flashing" else "Ask $name to flash",
        if (active) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
        if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary, Modifier.fillMaxWidth()) {
        if (active) MoshFlash.stopAsking(peerID) else failed = !MoshFlash.ask(context, peerID, colour)
    }
    status?.let { Text(it, fontSize = 15.sp, color = soft, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp)) }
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
