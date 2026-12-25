package com.bitchat.android.ui.mosh

import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.BluetoothDisabled
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Phone
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.MoshMonitor
import com.bitchat.android.mosh.MoshRuntime
import kotlinx.coroutines.delay

const val HOLD_SECONDS = 3

/** Hold for 3 seconds to alert friends; repeats every 2 minutes until cancelled. */
@Composable
fun HelpScreen(onClose: () -> Unit, onAddFriend: () -> Unit = {}) {
    val context = LocalContext.current
    var holding by remember { mutableStateOf(false) }
    var left by remember { mutableIntStateOf(HOLD_SECONDS) }
    var active by remember { mutableStateOf(MoshRuntime.help.activeAlertId != null) }
    val ring = remember { Animatable(0f) }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current

    LaunchedEffect(holding) {
        left = HOLD_SECONDS
        while (holding && left > 0) { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); delay(1_000); if (holding) left-- }
        if (holding && left == 0) {
            MoshRuntime.help.raise("")
            com.bitchat.android.mosh.AlertProof.tick(context)
            MoshMonitor.event(context, "help_raised")
            active = true; holding = false
        }
    }
    // The ring only shows progress; the countdown above decides when Help is sent.
    LaunchedEffect(holding) {
        if (holding) ring.animateTo(1f, tween(HOLD_SECONDS * 1_000, easing = LinearEasing)) else ring.snapTo(0f)
    }

    if (active) AlertOnPage(onClose) { MoshRuntime.help.cancel(); com.bitchat.android.mosh.AlertProof.tick(context); active = false }
    else {
        // Read again with the rest below: a friend who adds me back or drops while the page is open changes who Help reaches.
        fun readFriends() = MoshRuntime.mutualFriends().map { it.displayName to (it.peerID in MoshRuntime.prefs.pausedFriends) }
        var friends by remember { mutableStateOf(readFriends()) }
        val fix by MoshRuntime.myLocation.collectAsState()
        var locationOn by remember { mutableStateOf(locationAvailable(context)) }
        // Also after coming back from the phone's settings.
        var internetOnly by remember { mutableStateOf(bluetoothProblem(context)) }
        LaunchedEffect(Unit) { while (true) { locationOn = locationAvailable(context); internetOnly = bluetoothProblem(context); friends = readFriends(); delay(2_000) } }
        val allow = rememberAllow()
        AlertBeforePage(friends, helpProblems(locationOn, fix?.let { System.currentTimeMillis() - it.takenAtMs }, internetOnly),
            left.takeIf { holding }, { ring.value }, onHold = { holding = it }, onFix = { what ->
                when {
                    what == HelpProblem.Fix.LOCATION -> openLocationSettings(context)
                    internetOnly == NOT_ALLOWED_LINE -> allow(com.bitchat.android.mosh.Allowed.BLUETOOTH +
                        com.bitchat.android.mosh.Allowed.LOCATION.takeIf { !com.bitchat.android.mosh.Allowed.location(context) }.orEmpty())
                    internetOnly == NO_PRECISE_LINE -> allow(com.bitchat.android.mosh.Allowed.LOCATION)
                    else -> openSettingFor(context, com.bitchat.android.mosh.Notices.Id.BLUETOOTH_OFF)
                }
            }, onClose = onClose, onAddFriend = onAddFriend)
    }
}

private const val NOT_ALLOWED_LINE = "Bluetooth isn't allowed"
private const val NO_PRECISE_LINE = "Bluetooth needs precise location"

/** Why an alert can't go to friends nearby without internet; null when Bluetooth works, or the person turned it off in MoshGrid. */
private fun bluetoothProblem(context: android.content.Context): String? = phoneFacts(context).let {
    if (!it.bluetoothAllowed) NOT_ALLOWED_LINE else if (!it.locationAllowed) NO_PRECISE_LINE else if (!it.bluetoothOn) "Bluetooth is off" else null
}

/** Is the phone's Location on, and may MoshGrid use it? */
private fun locationAvailable(context: android.content.Context): Boolean =
    context.getSystemService(android.location.LocationManager::class.java)
        ?.let { androidx.core.location.LocationManagerCompat.isLocationEnabled(it) } != false && mayLocate(context)

private fun mayLocate(context: android.content.Context): Boolean =
    listOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION).any {
        androidx.core.content.ContextCompat.checkSelfPermission(context, it) == android.content.pm.PackageManager.PERMISSION_GRANTED }

private fun openLocationSettings(context: android.content.Context) {
    val page = if (mayLocate(context)) Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        else Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    runCatching { context.startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { MoshMonitor.failed("open_settings_failed", it) }
}

/** Something in the way, said before the hold (board HelpProblem): what, what it means, and the button that fixes it. */
internal data class HelpProblem(val title: String, val line: String, val button: String, val fix: Fix) {
    enum class Fix { LOCATION, BLUETOOTH }
}

/** [fixAgeMs]: how old my last position is, null if there is none. [bluetooth]: why Bluetooth can't carry it, null when it can. */
internal fun helpProblems(locationOn: Boolean, fixAgeMs: Long?, bluetooth: String?): List<HelpProblem> = listOfNotNull(
    if (locationOn) null else HelpProblem("Your location is off", fixAgeMs?.let { it.coerceAtLeast(0) / 60_000 }
        ?.let { "Friends see where you were " + if (it < 1) "just now" else if (it < 60) "$it min ago" else "${it / 60} h ago" } ?: "Friends won't see where you are",
        "Turn on", HelpProblem.Fix.LOCATION),
    bluetooth?.let { HelpProblem(it, "Only works with signal", if (it == "Bluetooth is off") "Turn on" else "Allow", HelpProblem.Fix.BLUETOOTH) },
)

/** Who gets it (boards Help, HelpNobody). Friends I paused sharing with get Help too, so it says so. */
internal fun helpAudience(friends: List<Pair<String, Boolean>>): Pair<String, String> {
    if (friends.isEmpty()) return "Nobody would get this" to "No friend has added you back yet. In danger, call 112."
    val names = friends.take(4).map { (name, paused) -> if (paused) "$name (paused)" else name }
    val rest = friends.size - names.size
    return "${friends.size} ${if (friends.size == 1) "friend" else "friends"} will see where you are" to when {
        rest > 0 -> names.joinToString() + " and $rest more"
        names.size == 1 -> names[0]
        else -> names.dropLast(1).joinToString() + " and " + names.last()
    }
}

/**
 * Help, before it is sent (boards Help, HelpCount, HelpNobody, HelpProblem): who will see where I am, what is in the way,
 * and the Hold button as big as fits and low enough for a thumb. Call 112 is in the top bar. [left] counts down while
 * holding. With nobody to get it there is no Hold: Call 112 and Add a friend instead. Scrolls only when it doesn't fit.
 */
@Composable
internal fun AlertBeforePage(friends: List<Pair<String, Boolean>>, problems: List<HelpProblem>, left: Int?, progress: () -> Float,
                             onHold: (Boolean) -> Unit, onFix: (HelpProblem.Fix) -> Unit, onClose: () -> Unit, onAddFriend: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val (who, names) = helpAudience(friends)
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        val holdSide = minOf(maxWidth - 88.dp, maxHeight - 250.dp - 74.dp * problems.size, 320.dp).coerceAtLeast(200.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AlertHeader("Get help", onClose, "From friends, not the police")
            if (friends.isEmpty()) {
                Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(92.dp).clip(CircleShape).background(cs.surfaceVariant), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.People, null, Modifier.size(44.dp), tint = amberText())
                    }
                    Text(who, fontSize = 28.sp, lineHeight = 33.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { heading() })
                    Text(names, fontSize = 18.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
                    val context = LocalContext.current
                    Button(onClick = { dial112(context) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = MoshShapes.Pill,
                        colors = ButtonDefaults.buttonColors(containerColor = MoshColors.Red, contentColor = Color.White)) {
                        Icon(Icons.Outlined.Phone, null, Modifier.size(20.dp))
                        androidx.compose.foundation.layout.Spacer(Modifier.size(10.dp))
                        Text("Call 112", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    }
                    Button(onClick = onAddFriend, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = MoshShapes.Pill,
                        colors = ButtonDefaults.buttonColors(containerColor = cs.surfaceVariant, contentColor = cs.onSurface)) {
                        Icon(Icons.Outlined.PersonAdd, null, Modifier.size(20.dp))
                        androidx.compose.foundation.layout.Spacer(Modifier.size(10.dp))
                        Text("Add a friend", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    }
                }
                return@Column
            }
            Column(Modifier.fillMaxWidth().padding(top = 10.dp, start = 8.dp, end = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(who, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(names, fontSize = 16.5.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            // A small phone or large text: no icon, so the words keep room beside the button (and the Hold stays in view).
            val tight = tightScreen()
            if (problems.isNotEmpty()) Column(Modifier.fillMaxWidth().clip(MoshShapes.Card).background(cs.surface).padding(horizontal = 14.dp, vertical = 4.dp)) {
                problems.forEach { p ->
                    val fix: @Composable (Modifier) -> Unit = { m ->
                        Button(onClick = { onFix(p.fix) }, modifier = m.heightIn(min = 44.dp), shape = MoshShapes.Pill,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp)) {
                            Text(p.button, fontWeight = FontWeight.Bold)
                        }
                    }
                    AlertRow(if (tight) null else if (p.fix == HelpProblem.Fix.LOCATION) Icons.Outlined.LocationOn else Icons.Outlined.BluetoothDisabled,
                        p.title to p.line, warn = true) { fix(Modifier) }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                val track = MoshColors.Red.copy(alpha = 0.25f)
                Box(
                    Modifier.size(holdSide)
                        .drawBehind {
                            drawCircle(track)
                            drawArc(MoshColors.Red, startAngle = -90f, sweepAngle = 360f * progress(), useCenter = true)
                        }
                        .semantics { role = androidx.compose.ui.semantics.Role.Button; contentDescription = "Get help. Hold for $HOLD_SECONDS seconds."
                            // A screen reader or a switch can't hold: activating it starts the same countdown, and again stops it.
                            onClick(if (left == null) "start the $HOLD_SECONDS second countdown" else "stop") { onHold(left == null); true } }
                        .pointerInput(Unit) { detectTapGestures(onPress = { onHold(true); tryAwaitRelease(); onHold(false) }) },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(Modifier.size(holdSide - 30.dp).clip(CircleShape).background(MoshColors.Red).padding(horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text(if (left != null) "$left" else "Hold", fontSize = if (left != null) 96.sp else 54.sp,
                            fontWeight = FontWeight.ExtraBold, color = Color.White, lineHeight = if (left != null) 96.sp else 58.sp)
                        Text(if (left != null) "Let go to stop" else "for $HOLD_SECONDS seconds", fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
                            color = Color.White, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

/** My alert is on: is anyone coming, whose phone has it, what to look for, and "I'm OK". */
@Composable
private fun AlertOnPage(onClose: () -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var routes by remember { mutableStateOf(MoshRuntime.help.lastRoutes) }
    var stillNeed by remember { mutableStateOf(MoshRuntime.help.stillNeedDue) }
    LaunchedEffect(Unit) {
        while (true) {
            routes = MoshRuntime.help.lastRoutes; stillNeed = MoshRuntime.help.stillNeedDue; now = System.currentTimeMillis()
            // It ended by itself (24 hours), or was stopped somewhere else: this page is no longer true.
            if (MoshRuntime.help.activeAlertId == null) { onClose(); break }
            delay(2_000)
        }
    }
    var stopping by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (stopping) androidx.compose.material3.AlertDialog(onDismissRequest = { stopping = false },
        title = { Text("Are you OK?") }, text = { Text("Your friends are told you are.") },
        confirmButton = { TextButton(onClick = onCancel) { Text("Yes, I'm OK", fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { stopping = false }) { Text("No, keep it on") } })
    if (stillNeed) {
        StillNeedPage(onClose, onKeep = { MoshRuntime.help.keepOn(); com.bitchat.android.mosh.AlertProof.tick(context); stillNeed = false }, onStop = onCancel)
        return
    }
    val allSaid by com.bitchat.android.mosh.AlertProof.said.collectAsState()
    val said = remember(allSaid, now) { com.bitchat.android.mosh.AlertProof.current() }
    val places by MoshRuntime.store.locations.collectAsState()
    val me by MoshRuntime.myLocation.collectAsState()
    val people = alertPeople(routes, said) { MoshRuntime.friends.displayName(it) ?: "A friend" }
    val first = people.firstOrNull { it.answer == com.bitchat.android.mosh.AlertAnswer.COMING }
    val away = first?.let { p -> me?.let { m -> places[p.peerID]?.takeIf { now - it.takenAtMs < com.bitchat.android.mosh.STALE_LOCATION_MS }
        ?.let { com.bitchat.android.mosh.distanceWords(com.bitchat.android.mosh.distanceM(m.lat, m.lon, it.lat, it.lon)) } } }
    // Board HelpComing: "80 m, from your left", once the compass says where the phone points.
    val heading by rememberHeadingState()
    val from = if (away == null) null else first?.let { p -> me?.let { m -> places[p.peerID]?.let { t -> heading.headingDeg?.let { h ->
        com.bitchat.android.mosh.HelpCopy.fromWords(com.bitchat.android.mosh.directionWords(com.bitchat.android.mosh.bearingDeg(m.lat, m.lon, t.lat, t.lon) - h)) } } } }
    var sentNote by remember { mutableStateOf(MoshRuntime.help.activeNote) }
    AlertOnContent(people, alertHeadline(people, first?.let { said[it.peerID] }?.let { now - it.atMs }, away, alertPlaceNow(me?.let { now - it.takenAtMs }),
        restarting = routes.isEmpty() && MoshRuntime.mutualFriends().isNotEmpty(), from = from), sentNote,
        onTell = { MoshRuntime.help.raise(it); routes = MoshRuntime.help.lastRoutes; sentNote = it }, onClose = onClose, onStop = { stopping = true })
}

@Composable
internal fun AlertOnContent(people: List<AlertPerson>, headline: Pair<String, String>, sentNote: String,
                            onTell: (String) -> Unit, onClose: () -> Unit, onStop: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var all by remember { mutableStateOf(false) }
    var note by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(sentNote) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().padding(top = 4.dp)) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            AlertHeader("Help is on", onClose)
            // Read out when it changes: help coming is the news this page exists for.
            Column(Modifier.padding(horizontal = 6.dp).semantics(mergeDescendants = true) { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(headline.first, fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold)
                Text(headline.second, fontSize = 16.sp, color = cs.onSurfaceVariant)
            }
            if (people.isNotEmpty()) Column(Modifier.fillMaxWidth().clip(MoshShapes.Card).background(cs.surface).padding(horizontal = 14.dp, vertical = 6.dp)) {
                (if (all) people else people.take(3)).forEach { p ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                        MoshAvatar(p.name, p.peerID, 42.dp)
                        Column(Modifier.weight(1f)) {
                            Text(p.name, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text(p.words, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = when (p.answer) {
                                com.bitchat.android.mosh.AlertAnswer.COMING -> cs.primary
                                com.bitchat.android.mosh.AlertAnswer.REACHED -> cs.secondary
                                else -> amberText()
                            })
                            if (p.answer == com.bitchat.android.mosh.AlertAnswer.COMING) ComingWay(p.peerID)
                        }
                    }
                }
                if (people.size > 3 && !all) TextButton(onClick = { all = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("See all ${people.size}", fontWeight = FontWeight.Bold)
                }
            }
            Text("What should they look for?", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp).semantics { heading() })
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LOOK_FOR.forEach { w ->
                    val on = note.contains(w, ignoreCase = true)
                    Box(Modifier.heightIn(min = 48.dp).clip(MoshShapes.Pill).background(if (on) cs.primary else cs.surfaceVariant)
                        .clickable(enabled = !on, role = androidx.compose.ui.semantics.Role.Button) { note = withWords(note, w) }
                        .padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                        Text(w, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (on) cs.onPrimary else cs.onSurface)
                    }
                }
            }
            OutlinedTextField(value = note, onValueChange = { note = it.take(NOTE_MAX) },
                placeholder = { Text("Red cap") },
                supportingText = { if (sentNote.isNotBlank() && note.trim() == sentNote) Text(if (people.any { it.sent }) "Sent to your friends" else "Goes out as soon as there's signal") },
                shape = MoshShapes.Card, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "What should they look for?" })
            // Same alert, sent again with the new words.
            if (note.trim() != sentNote) PillButton("Tell them", primary = true, icon = Icons.AutoMirrored.Outlined.Send) { onTell(note.trim()) }
        }
        StopAlertButton(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp), onStop)
    }
}

/** Where someone on their way is from here, when their place is fresh enough to point at. */
@Composable
private fun ComingWay(peerID: String) {
    if (!MoshRuntime.isInitialised) return
    val me = MoshRuntime.myLocation.collectAsState().value ?: return
    val them = MoshRuntime.store.locations.collectAsState().value[peerID] ?: return
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = System.currentTimeMillis() } }
    if (now - them.takenAtMs < com.bitchat.android.mosh.STALE_LOCATION_MS)
        WayLine(me, them, rememberHeadingState(), MaterialTheme.colorScheme.onSurface)
}

@Composable
private fun StopAlertButton(modifier: Modifier, onStop: () -> Unit) {
    androidx.compose.material3.OutlinedButton(onClick = onStop, modifier = modifier.fillMaxWidth().heightIn(min = 56.dp), shape = MoshShapes.Pill) {
        Text("I'm OK now", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** After an hour, once (board HelpHour). Not answering changes nothing: Help stays on. */
@Composable
private fun StillNeedPage(onClose: () -> Unit, onKeep: () -> Unit, onStop: () -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AlertHeader("Help is on", onClose)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Still need help?", fontSize = 32.sp, lineHeight = 37.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
            Text("It stays on if you do nothing, and ends after 24 hours.", fontSize = 17.sp, textAlign = TextAlign.Center)
        }
        Button(onClick = onKeep, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = MoshShapes.Pill,
            colors = ButtonDefaults.buttonColors(containerColor = MoshColors.Red, contentColor = Color.White)) {
            Text("Yes, keep it on", fontWeight = FontWeight.Bold, fontSize = 17.sp)
        }
        StopAlertButton(Modifier, onStop)
    }
}

private val LOOK_FOR = listOf("By the stage", "By the toilets", "At the entrance", "At the bar")
private const val NOTE_MAX = 120

/** Adds a ready-made phrase to what is already written. */
internal fun withWords(note: String, words: String): String =
    (if (note.isBlank()) words else "${note.trim().trimEnd(',')}, ${words.replaceFirstChar { it.lowercase() }}").take(NOTE_MAX)

/** The title, and Call 112 at the top right: far from the Hold and stop buttons, and always in the same place. */
@Composable
private fun AlertHeader(title: String, onBack: () -> Unit, subtitle: String? = null) {
    val cs = MaterialTheme.colorScheme
    androidx.compose.foundation.layout.BoxWithConstraints {
      // A small phone: the title stays on one line beside Call 112, a little smaller, and the line under it goes
      // under the whole row (beside Call 112 it broke into four short lines).
      val narrow = maxWidth < 340.dp
      Column {
        Row(Modifier.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            androidx.compose.material3.IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = if (narrow) 17.sp else 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                if (subtitle != null && !narrow) Text(subtitle, fontSize = 14.sp, color = cs.onSurfaceVariant)
            }
            Call112()
        }
        if (subtitle != null && narrow) Text(subtitle, fontSize = 14.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 54.dp, end = 8.dp))
      }
    }
}

/** Opens the phone app on 112 (the user still presses call). */
internal fun dial112(context: android.content.Context) {
    runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:112")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure {
            MoshMonitor.failed("dial_failed", it)
            android.widget.Toast.makeText(context, "Couldn't open the phone app. Dial 112 yourself.", android.widget.Toast.LENGTH_LONG).show()
        }
}

@Composable
internal fun Call112() {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    Button(onClick = { dial112(context) }, modifier = Modifier.heightIn(min = 48.dp), shape = MoshShapes.Pill,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = cs.errorContainer, contentColor = cs.onErrorContainer)) {
        Icon(Icons.Outlined.Phone, null, Modifier.size(18.dp))
        androidx.compose.foundation.layout.Spacer(Modifier.size(6.dp))
        Text("Call 112", fontWeight = FontWeight.Bold)
    }
}

/** An icon, a title over a line, and something to tap at the end. */
@Composable
private fun AlertRow(icon: androidx.compose.ui.graphics.vector.ImageVector?, text: Pair<String, String>, warn: Boolean = false, end: @Composable () -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        if (icon != null) Box(Modifier.size(40.dp).clip(CircleShape).background(cs.surfaceVariant), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(21.dp), tint = if (warn) amberText() else cs.onSurface)
        }
        Column(Modifier.weight(1f)) {
            Text(text.first, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(text.second, fontSize = 14.sp, color = if (warn) amberText() else cs.onSurfaceVariant)
        }
        end()
    }
}

/** One friend on my alert page. [answer] is what their phone said, null when it has said nothing. */
internal data class AlertPerson(val peerID: String, val name: String, val answer: com.bitchat.android.mosh.AlertAnswer?, val words: String, val sent: Boolean)

/** Everyone the alert goes to, whoever is coming first. Sent is not received: only their phone's answer says that. */
internal fun alertPeople(routes: Map<String, com.bitchat.android.mosh.MoshRoute>, said: Map<String, com.bitchat.android.mosh.AlertSaid>,
                         name: (String) -> String): List<AlertPerson> = routes.map { (peer, route) ->
    val sent = route == com.bitchat.android.mosh.MoshRoute.MESH || route == com.bitchat.android.mosh.MoshRoute.MESH_AND_NOSTR || route == com.bitchat.android.mosh.MoshRoute.NOSTR
    val answer = said[peer]?.answer
    AlertPerson(peer, name(peer), answer, when (answer) {
        com.bitchat.android.mosh.AlertAnswer.COMING -> "On the way"
        com.bitchat.android.mosh.AlertAnswer.REACHED -> "Reached their phone"
        com.bitchat.android.mosh.AlertAnswer.REACHED_QUIET -> "Reached their phone, but its notifications are off"
        null -> when {
            sent -> "Sent, not confirmed"
            route == com.bitchat.android.mosh.MoshRoute.QUEUED -> "Waiting for signal"
            else -> "Can't reach them yet"
        }
    }, sent)
}.sortedByDescending { p -> p.answer?.let { it.ordinal + 2 } ?: if (p.sent) 1 else 0 }

/** Where friends see me, from how old my last place is; null when there is none. */
internal fun alertPlaceNow(ageMs: Long?): String {
    val mins = ageMs?.let { it.coerceAtLeast(0) / 60_000 } ?: return "Your phone doesn't have your location yet."
    return if (mins < 5) "Friends see where you are." else "Friends see where you were ${if (mins < 60) "$mins min" else "${mins / 60} h"} ago."
}

/** The big line and the one under it. [saidAgoMs] and [away]: when the first one coming said so, and how far they are. */
internal fun alertHeadline(people: List<AlertPerson>, saidAgoMs: Long?, away: String?, place: String, restarting: Boolean = false, from: String? = null): Pair<String, String> {
    val coming = people.filter { it.answer == com.bitchat.android.mosh.AlertAnswer.COMING }
    return when {
        restarting -> "Sending…" to "MoshGrid is starting again. Help is still on."
        people.isEmpty() -> "Nobody would get this" to "No friend has added you back yet. In danger, call 112."
        coming.isNotEmpty() -> when (coming.size) {
            1 -> "${coming[0].name} is coming"
            2 -> "${coming[0].name} and ${coming[1].name} are coming"
            else -> "${coming[0].name} and ${coming.size - 1} more are coming"
        } to listOfNotNull(away?.let { a -> from?.let { "$a, $it" } ?: "$a away" }, saidAgoMs?.let { "said so " + if (it < 60_000) "just now" else if (it < 3_600_000) "${it / 60_000} min ago" else "${it / 3_600_000} h ago" })
            .joinToString(", ").replaceFirstChar { it.uppercase() } + ". " + place
        // Board HelpOn: a phone that has it is not an answer.
        people.any { it.sent || it.answer != null } -> "No answer yet" to "$place We keep trying."
        else -> "Not sent yet" to "No signal and no friend nearby. We keep trying. In danger, call 112."
    }
}
