package com.bitchat.android.ui.mosh

import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Lightbulb
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.CloseRangeHint
import com.bitchat.android.mosh.CloseRangeReading
import com.bitchat.android.mosh.CloseRangeSignal
import com.bitchat.android.mosh.FindFlash
import com.bitchat.android.mosh.MoshFlash
import com.bitchat.android.mosh.SignalBand
import com.bitchat.android.mosh.SignalFill
import kotlinx.coroutines.delay

// Pink stands out against stage lights and most phone screens; one colour keeps the page simple.
private const val LIGHT_COLOUR = FindFlash.PINK
private const val LIGHT_COLOUR_NAME = "pink"
private const val NO_ANSWER_MS = 120_000L

/** Asks [peerID]'s phone to light up in pink; false when it couldn't be sent. */
internal fun askToLightUp(context: android.content.Context, peerID: String): Boolean = MoshFlash.ask(context, peerID, LIGHT_COLOUR)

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

/** Text colour on the friend's colour (the "Next to you" screen): above 0.18 black reads better than white. */
internal fun onFriendColour(c: Color): Color = if (c.luminance() > 0.18f) Color(0xFF111111) else Color.White

/**
 * Close-range guidance for a friend inside GPS error, driven by their Bluetooth signal (research:
 * docs/research/2026-12-02-close-range-ui-and-papers.md): a circle in their colour that fills as the
 * signal gets stronger, a wedge for the direction they probably are (compass + body shadow), the
 * whole screen in their colour at "Next to you", one line, and one button to light up their phone.
 * [flood]: the caller paints the whole screen in [color] (the "Next to you" state).
 */
@Composable
internal fun CloseRangePanel(peerID: String, name: String, color: Color, compass: Compass, reading: CloseRangeReading?,
                             flood: Boolean, onFound: () -> Unit, modifier: Modifier = Modifier, samePlace: Boolean = false,
                             /** GPS distance, shown big under 20 m (board FindClose); null inside GPS error. */
                             distanceM: Double? = null) {
    val context = LocalContext.current
    val view = LocalView.current
    // Scan and advertise at full speed while this is on screen (held 15 s after, see PowerManager).
    DisposableEffect(Unit) {
        val release = runCatching { com.bitchat.android.mesh.PowerManager.getInstance(context).acquireCloseRangeBoost() }.getOrNull()
        onDispose { release?.invoke() }
    }
    // Wi-Fi distance (plan revision 6 B): while this page is open, answer and measure Wi-Fi RTT. Both do nothing
    // while WifiAwareController.rangingEnabled is off (1.8: always, until a two-phone test; debug hook "ranging"
    // turns it on); samples stay in memory and go when the page closes.
    val aware = com.bitchat.android.wifiaware.WifiAwareController
    DisposableEffect(peerID) {
        val hold = runCatching { aware.acquireRangingResponder() }.getOrNull()
        onDispose { runCatching { hold?.close() } }
    }
    var ranges by remember(peerID) { mutableStateOf(emptyList<com.bitchat.android.wifiaware.RangeSample>()) }
    var distance by remember(peerID) { mutableStateOf<String?>(null) }
    LaunchedEffect(peerID) {
        if (!aware.rangingEnabled) return@LaunchedEffect
        runCatching {
            aware.rangeTo(peerID).collect { s -> if (s != null) ranges = (ranges + s).takeLast(com.bitchat.android.wifiaware.DistanceBand.LAST) }
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }
    LaunchedEffect(peerID) {
        while (true) { distance = com.bitchat.android.wifiaware.DistanceBand.words(ranges, SystemClock.elapsedRealtime()); delay(500) }
    }
    // The compass feeds the direction estimate, only while it is sure of itself.
    val heading by rememberUpdatedState(compass.headingDeg)
    val compassSure by rememberUpdatedState(compass.available && !compass.unreliable)
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    // Recent headings: while the phone turns fast the body shadow changes, not the distance, so no trend then.
    val headings = remember { ArrayDeque<Pair<Long, Double>>() }
    LaunchedEffect(Unit) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            val h = heading
            if (h != null) { headings.addLast(now to h); while (now - headings.first().first > 2_000) headings.removeFirst() }
            if (h != null && compassSure) CloseRangeSignal.onHeading(now, h)
            delay(50)
        }
    }
    WalkEstimates()
    val band = reading?.band ?: SignalBand.NONE
    val direction = reading?.directionDeg?.takeIf { compassSure && heading != null }
    val outgoing by MoshFlash.outgoing.collectAsState()
    val mine = outgoing[peerID]
    var failed by remember { mutableStateOf(false) }
    val lightOn = mine?.state == MoshFlash.OutState.ASKING || mine?.state == MoshFlash.OutState.FLASHING
    val wall = System.currentTimeMillis()
    val hint = CloseRangeHint.of(
        name, band, reading?.trend?.words?.takeIf { !com.bitchat.android.mosh.turningFast(headings.toList(), now) }, pointing = direction != null,
        askTurn = CloseRangeHint.askTurn(compassSure, direction != null, band),
        light = mine?.state, lightColour = LIGHT_COLOUR_NAME,
        noAnswer = mine?.state == MoshFlash.OutState.ASKING && wall - mine.startedMs > NO_ANSWER_MS,
        failed = failed && mine == null, samePlace = samePlace,
    )
    // Haptic pulses that speed up as the signal gets stronger; they follow the phone's touch-vibration setting.
    LaunchedEffect(band, lightOn) {
        if (lightOn) return@LaunchedEffect
        while (true) {
            when (band) {
                SignalBand.NEARBY -> { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); delay(1_500) }
                SignalBand.CLOSE -> { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); delay(800) }
                SignalBand.VERY_CLOSE -> {
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); delay(180)
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); delay(1_220)
                }
                else -> return@LaunchedEffect
            }
        }
    }
    val ink = if (flood) onFriendColour(color) else LocalContentColor.current
    val soft = if (flood) ink.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val side = (maxHeight - 150.dp).coerceIn(160.dp, minOf(maxWidth - 24.dp, 340.dp))
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                // GPS puts us in one spot and Bluetooth has nothing stronger to say: "Same place" (1.7.7).
                val words = when {
                    flood -> "$name is right here"
                    distanceM != null -> com.bitchat.android.mosh.distanceWords(distanceM)
                    samePlace && (band == SignalBand.NONE || band == SignalBand.WEAK) -> "Same place"
                    band == SignalBand.NONE -> "Close by"; band == SignalBand.WEAK -> "Faint signal"; else -> band.words
                }
                SignalCircle(band, SignalFill.of(band, reading?.smoothed), direction?.let { d -> heading?.let { d - it } },
                    color, ink, flood, side,
                    description = "Signal: $words" + (reading?.trend?.words?.let { ", ${it.lowercase()}" } ?: "") +
                        (direction?.let { d -> heading?.let { ". $name is probably ${com.bitchat.android.mosh.directionWords(d - it)}" } } ?: "") +
                        (distance?.let { ". $it" } ?: ""))
                Spacer(Modifier.height(10.dp))
                Text(words, fontSize = 52.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 56.sp, textAlign = TextAlign.Center, color = ink)
                distance?.let { Text(it.replaceFirstChar { c -> c.uppercase() }, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, color = ink) }
                // Boards FindClose and FindNext: one plain line, then the signal's hint.
                Text(if (flood) "Look up and wave." else "$name is close. Look around", fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center, color = ink, modifier = Modifier.padding(top = 4.dp))
                Text(hint.text, fontSize = 16.sp, textAlign = TextAlign.Center, color = if (hint.warn) amberText() else soft,
                    modifier = Modifier.padding(top = 4.dp))
            }
        }
        // Not right beside them: the arrow page's own buttons (Light up Jo's phone, Ring, Message, Map) are under this.
        if (!flood) return@Column
        val primaryBg = if (flood) ink else MaterialTheme.colorScheme.primary
        val primaryFg = if (flood) color else MaterialTheme.colorScheme.onPrimary
        // Not while their Alert is on: a lit, ringing phone could give them away.
        val alerts by com.bitchat.android.mosh.MoshRuntime.store.activeHelp.collectAsState()
        if (peerID !in alerts) PillButton(if (lightOn) "Turn off the light" else "Light up their phone",
            if (lightOn) MaterialTheme.colorScheme.surface else primaryBg,
            if (lightOn) MaterialTheme.colorScheme.onSurface else primaryFg, Modifier.fillMaxWidth().padding(top = 12.dp),
            androidx.compose.material.icons.Icons.Outlined.Lightbulb) {
            if (lightOn) MoshFlash.stopAsking(peerID) else failed = !MoshFlash.ask(context, peerID, LIGHT_COLOUR)
        }
        // Found them: ends the search; leaving the page sends the stop that turns their light off.
        PillButton("Found $name", MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface,
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), androidx.compose.material.icons.Icons.Outlined.CheckCircle) {
            MoshFlash.stopAsking(peerID)
            onFound()
        }
    }
}

/**
 * The signal circle: an outline in the friend's colour, filled to [fill] (animated), pulsing while
 * there is no signal yet; a wide wedge at [relDeg] (direction minus heading) when a direction is
 * known; and at "Next to you" a heartbeat: the dot beats twice every 1.4 s and sends one ring out.
 */
@Composable
private fun SignalCircle(band: SignalBand, fill: Double, relDeg: Double?, color: Color, ink: Color, flood: Boolean,
                         side: Dp, description: String) {
    val shown by animateFloatAsState(fill.toFloat(), tween(600, easing = FastOutSlowInEasing), label = "fill")
    val beat = rememberInfiniteTransition(label = "beat")
    val pulse by beat.animateFloat(0f, 1f, infiniteRepeatable(tween(1_800, easing = LinearEasing)), label = "pulse")
    val heart by beat.animateFloat(1f, 1f, infiniteRepeatable(keyframes {
        durationMillis = 1_400
        1f at 0; 1.28f at 110; 1f at 220; 1.18f at 330; 1f at 450
    }, RepeatMode.Restart), label = "heart")
    val ring by beat.animateFloat(0f, 1f, infiniteRepeatable(keyframes {
        durationMillis = 1_400
        0f at 0; 1f at 770; 1f at 1_400
    }), label = "ring")
    Canvas(Modifier.size(side).semantics { contentDescription = description }) {
        val c = Offset(size.width / 2, size.height / 2)
        val r = size.minDimension / 2 * 0.8f
        if (flood) {
            // Three still rings, darker towards the centre, as in the approved mockup.
            listOf(Triple(1f, 0.18f, 2f), Triple(0.7f, 0.4f, 3f), Triple(0.4f, 0.62f, 4f)).forEach { (f, a, w) ->
                drawCircle(ink.copy(alpha = a), r * f, c, style = Stroke(w.dp.toPx()))
            }
            if (ring < 1f) drawCircle(ink.copy(alpha = 0.6f * (1 - ring)), r * (0.22f + 0.8f * ring), c, style = Stroke(3.dp.toPx()))
            drawCircle(ink, 26f / 120f * r * heart, c)
            return@Canvas
        }
        drawCircle(color.copy(alpha = 0.08f), r, c)
        drawCircle(color.copy(alpha = 0.55f), r, c, style = Stroke(2.dp.toPx(),
            pathEffect = if (band == SignalBand.NONE) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 8.dp.toPx())) else null))
        listOf(0.25f, 0.5f, 0.8f).forEach { drawCircle(color.copy(alpha = 0.18f), r * it, c, style = Stroke(1.dp.toPx())) }
        if (band == SignalBand.NONE) drawCircle(color.copy(alpha = 0.8f * (1 - pulse)), r * (0.55f + 0.45f * pulse), c, style = Stroke(3.dp.toPx()))
        if (shown > 0f) drawCircle(color, r * shown, c)
        // Which way the phone faces: a small mark at the top.
        val mark = Path().apply { moveTo(c.x, c.y - r - 14.dp.toPx()); lineTo(c.x - 6.dp.toPx(), c.y - r - 4.dp.toPx()); lineTo(c.x + 6.dp.toPx(), c.y - r - 4.dp.toPx()); close() }
        drawPath(mark, ink.copy(alpha = 0.5f))
        if (relDeg != null) {
            val wr = r + 14.dp.toPx()
            rotate(relDeg.toFloat(), c) {
                drawArc(color, -90f - 45f, 90f, useCenter = false, topLeft = Offset(c.x - wr, c.y - wr), size = Size(wr * 2, wr * 2),
                    style = Stroke(12.dp.toPx(), cap = StrokeCap.Round))
            }
        }
    }
}

/**
 * Friends whose Bluetooth signal says they're next to you, while Find is on screen. Readings stay
 * in memory only while watched (as on the Finding page) and are never stored or sent.
 */
@Composable
internal fun rememberNextToYou(peerIDs: List<String>, rule: (SignalBand) -> Boolean = com.bitchat.android.mosh.NextToYou::from): Set<String> {
    var near by remember { mutableStateOf(emptySet<String>()) }
    val key = peerIDs.sorted().joinToString(",")
    DisposableEffect(key) {
        val stops = peerIDs.map { CloseRangeSignal.watch(it) }
        onDispose { stops.forEach { it() } }
    }
    LaunchedEffect(key) {
        while (true) {
            val now = SystemClock.elapsedRealtime()
            near = peerIDs.filter { p -> CloseRangeSignal.reading(p, now)?.band?.let(rule) == true }.toSet()
            delay(1_000)
        }
    }
    return near
}

/**
 * Probable directions (compass bearings) of close friends, for the Find compass: the same estimate
 * as the Finding page. Feeds the compass heading while it is sure; readings stay in memory only.
 */
/** Walk directions take tens of ms to work out: once a second, off the main thread, while this view is shown. */
@Composable
private fun WalkEstimates() {
    LaunchedEffect(Unit) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            while (true) { CloseRangeSignal.estimateWalks(SystemClock.elapsedRealtime()); delay(1_000) }
        }
    }
}

@Composable
internal fun rememberCloseDirections(peerIDs: List<String>, compass: Compass): Map<String, Double> {
    var dirs by remember { mutableStateOf(emptyMap<String, Double>()) }
    val heading by rememberUpdatedState(compass.headingDeg)
    val sure by rememberUpdatedState(compass.available && !compass.unreliable)
    val key = peerIDs.sorted().joinToString(",")
    DisposableEffect(key) {
        val stops = peerIDs.map { CloseRangeSignal.watch(it) }
        onDispose { stops.forEach { it() } }
    }
    LaunchedEffect(key) {
        var tick = 0
        while (true) {
            val now = SystemClock.elapsedRealtime()
            val h = heading
            if (h != null && sure) CloseRangeSignal.onHeading(now, h)
            if (tick++ % 10 == 0) dirs = if (!sure) emptyMap() else peerIDs.mapNotNull { p ->
                CloseRangeSignal.reading(p, now)?.directionDeg?.let { p to it }
            }.toMap()
            delay(50)
        }
    }
    WalkEstimates()
    return dirs
}
