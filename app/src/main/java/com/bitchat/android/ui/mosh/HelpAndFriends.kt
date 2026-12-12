package com.bitchat.android.ui.mosh

import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Phone
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
fun HelpScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    var holding by remember { mutableStateOf(false) }
    var left by remember { mutableIntStateOf(HOLD_SECONDS) }
    var active by remember { mutableStateOf(MoshRuntime.help.activeAlertId != null) }
    val ring = remember { Animatable(0f) }

    LaunchedEffect(holding) {
        left = HOLD_SECONDS
        while (holding && left > 0) { delay(1_000); if (holding) left-- }
        if (holding && left == 0) {
            MoshRuntime.help.raise("")
            MoshMonitor.event(context, "help_raised")
            active = true; holding = false
        }
    }
    // The ring only shows progress; the countdown above decides when Help is sent.
    LaunchedEffect(holding) {
        if (holding) ring.animateTo(1f, tween(HOLD_SECONDS * 1_000, easing = LinearEasing)) else ring.snapTo(0f)
    }

    if (active) AlertOnPage(onClose) { MoshRuntime.help.cancel(); active = false }
    else {
        val friends = remember { MoshRuntime.mutualFriends().map { it.displayName to (it.peerID in MoshRuntime.prefs.pausedFriends) } }
        val fix by MoshRuntime.myLocation.collectAsState()
        var locationOn by remember { mutableStateOf(locationAvailable(context)) }
        // Also after coming back from the phone's settings.
        LaunchedEffect(Unit) { while (true) { locationOn = locationAvailable(context); delay(2_000) } }
        AlertBeforePage(friends, alertPlace(locationOn, fix?.let { System.currentTimeMillis() - it.takenAtMs }), locationOn,
            left.takeIf { holding }, { ring.value }, onHold = { holding = it }, onLocation = { openLocationSettings(context) }, onClose = onClose)
    }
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

/** What an alert sent now says about where I am: a title and a line. [ageMs] is how old my last position is, null if there is none. */
internal fun alertPlace(locationOn: Boolean, ageMs: Long?): Pair<String, String> {
    val mins = ageMs?.let { it.coerceAtLeast(0) / 60_000 }
    val age = mins?.let { if (it < 60) "$it min ago" else "${it / 60} h ago" }
    return when {
        !locationOn && mins == null -> "Your location is off" to "Friends won't see where you are"
        !locationOn -> "Your location is off" to "Friends see where you were $age"
        mins == null -> "Finding your location" to "Friends see it as soon as your phone has it"
        mins >= 5 -> "Your location" to "Friends see where you were $age, then the new place"
        else -> "Your location" to "Friends will see it"
    }
}

/** Who gets it: "Goes to 4 friends" and their names. Friends I paused sharing with get an alert too, so it says so. */
internal fun alertAudience(friends: List<Pair<String, Boolean>>): Pair<String, String> {
    if (friends.isEmpty()) return "Nobody gets this yet" to "No friend has added you back. In danger, call 112."
    val names = friends.take(4).map { (name, paused) -> if (paused) "$name (paused)" else name }
    val rest = friends.size - names.size
    return "Goes to ${friends.size} ${if (friends.size == 1) "friend" else "friends"}" to
        if (rest > 0) names.joinToString() + " and $rest more" else names.joinToString()
}

/**
 * Alert, before it is sent (owner's pick B, 2026-12-12): what friends get and who they are, the Hold button as big as
 * fits and low enough for a thumb. Call 112 is in the top bar. [left] counts down while holding. Scrolls only when it doesn't fit.
 */
@Composable
internal fun AlertBeforePage(friends: List<Pair<String, Boolean>>, place: Pair<String, String>, locationOn: Boolean, left: Int?, progress: () -> Float,
                             onHold: (Boolean) -> Unit, onLocation: () -> Unit, onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        val holdSide = minOf(maxWidth - 88.dp, maxHeight - 310.dp, 320.dp).coerceAtLeast(200.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AlertHeader("Alert", onClose)
                Column(Modifier.fillMaxWidth().clip(MoshShapes.Card).background(cs.surface).padding(horizontal = 14.dp, vertical = 6.dp)) {
                    AlertRow(Icons.Outlined.LocationOn, place, warn = !locationOn) {
                        if (!locationOn) TextButton(onClick = onLocation, modifier = Modifier.heightIn(min = 48.dp)) { Text("Turn on", fontWeight = FontWeight.Bold) }
                    }
                    AlertRow(Icons.Outlined.People, alertAudience(friends), warn = friends.isEmpty())
                }
            }
            Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                val track = MoshColors.Red.copy(alpha = 0.25f)
                Box(
                    Modifier.size(holdSide)
                        .drawBehind {
                            drawCircle(track)
                            drawArc(MoshColors.Red, startAngle = -90f, sweepAngle = 360f * progress(), useCenter = true)
                        }
                        .semantics { role = androidx.compose.ui.semantics.Role.Button; contentDescription = "Alert. Hold for $HOLD_SECONDS seconds." }
                        .pointerInput(Unit) { detectTapGestures(onPress = { onHold(true); tryAwaitRelease(); onHold(false) }) },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(Modifier.size(holdSide - 30.dp).clip(CircleShape).background(MoshColors.Red).padding(horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text(if (left != null) "$left" else "Hold", fontSize = if (left != null) 96.sp else 42.sp,
                            fontWeight = FontWeight.ExtraBold, color = Color.White, lineHeight = if (left != null) 96.sp else 46.sp)
                        Text(if (left != null) "Let go to stop" else "for $HOLD_SECONDS seconds", fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                            color = Color.White, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

/** My alert is on: who it went to and how, what to look for, and "I'm OK". */
@Composable
private fun AlertOnPage(onClose: () -> Unit, onCancel: () -> Unit) {
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    // Honest status: who it went to and how. A Bluetooth send has no receipt, so say "sent", not "received".
    var routes by remember { mutableStateOf(MoshRuntime.help.lastRoutes) }
    LaunchedEffect(Unit) { while (true) { routes = MoshRuntime.help.lastRoutes; delay(2_000) } }
    val status = helpStatus(routes)
    var sentNote by remember { mutableStateOf(MoshRuntime.help.activeNote) }
    var note by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(MoshRuntime.help.activeNote) }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                AlertHeader("Your alert is on", onClose)
                Column(Modifier.padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(status.headline, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold,
                        color = if (status.reachedAnyone) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
                    status.lines.forEach { Text(it, fontSize = 17.sp) }
                    Text("Trying again every minute or two", color = soft)
                }
                OutlinedTextField(value = note, onValueChange = { note = it.take(120) },
                    label = { Text("What should they look for?") },
                    placeholder = { Text("e.g. Red cap, near the sound desk") },
                    supportingText = { if (sentNote.isNotBlank() && note.trim() == sentNote) Text("Sent to your friends") },
                    shape = MoshShapes.Card, modifier = Modifier.fillMaxWidth())
                // Same alert, sent again with the new words.
                if (note.trim() != sentNote) PillButton("Tell them", primary = true, icon = Icons.AutoMirrored.Outlined.Send) {
                    MoshRuntime.help.raise(note.trim()); sentNote = note.trim()
                }
            }
            androidx.compose.material3.OutlinedButton(onClick = onCancel,
                modifier = Modifier.padding(top = 24.dp).fillMaxWidth().heightIn(min = 56.dp), shape = MoshShapes.Pill) {
                Text("I'm OK now, cancel", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

/** The title, and Call 112 at the top right: far from the Hold and stop buttons, and always in the same place. */
@Composable
private fun AlertHeader(title: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    Row(Modifier.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        androidx.compose.material3.IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.semantics { heading() })
            Text("Goes to friends, not the police", fontSize = 14.sp, color = cs.onSurfaceVariant)
        }
        Button(onClick = {
            runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:112")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure {
                    MoshMonitor.failed("dial_failed", it)
                    android.widget.Toast.makeText(context, "Couldn't open the phone app. Dial 112 yourself.", android.widget.Toast.LENGTH_LONG).show()
                }
        }, modifier = Modifier.heightIn(min = 48.dp), shape = MoshShapes.Pill,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = cs.errorContainer, contentColor = cs.onErrorContainer)) {
            Icon(Icons.Outlined.Phone, null, Modifier.size(18.dp))
            androidx.compose.foundation.layout.Spacer(Modifier.size(6.dp))
            Text("Call 112", fontWeight = FontWeight.Bold)
        }
    }
}

/** An icon, a title over a line, and something to tap at the end. */
@Composable
private fun AlertRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: Pair<String, String>, warn: Boolean = false, end: @Composable () -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(cs.surfaceVariant), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(21.dp), tint = if (warn) amberText() else cs.onSurface)
        }
        Column(Modifier.weight(1f)) {
            Text(text.first, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(text.second, fontSize = 14.sp, color = if (warn) amberText() else cs.onSurfaceVariant)
        }
        end()
    }
}

internal data class HelpStatus(val headline: String, val lines: List<String>, val reachedAnyone: Boolean)

/** Turns per-friend routes into plain words. Names come from the friend list. */
internal fun helpStatus(routes: Map<String, com.bitchat.android.mosh.MoshRoute>,
                        name: (String) -> String = { MoshRuntime.friends.displayName(it) ?: "A friend" }): HelpStatus {
    if (routes.isEmpty()) return HelpStatus("Nobody to send to: no friend has scanned you back yet.", emptyList(), false)
    fun how(r: com.bitchat.android.mosh.MoshRoute) = when (r) {
        com.bitchat.android.mosh.MoshRoute.MESH -> "Bluetooth"
        com.bitchat.android.mosh.MoshRoute.MESH_AND_NOSTR -> "Bluetooth and internet"
        com.bitchat.android.mosh.MoshRoute.NOSTR -> "internet"
        else -> null
    }
    val sent = routes.filter { how(it.value) != null }
    val waiting = routes.filter { it.value == com.bitchat.android.mosh.MoshRoute.QUEUED }
    val missed = routes.keys - sent.keys - waiting.keys
    val lines = buildList {
        if (sent.isNotEmpty()) add("Sent to " + sent.entries.joinToString { "${name(it.key)} (${how(it.value)})" })
        if (waiting.isNotEmpty()) add("Waiting for signal, sends as soon as you are online: " + waiting.keys.joinToString { name(it) })
        if (missed.isNotEmpty()) add("Not reachable right now: " + missed.joinToString { name(it) })
    }
    return when {
        sent.isNotEmpty() -> HelpStatus("Alert sent", lines, true)
        waiting.isNotEmpty() -> HelpStatus("Not sent yet: no signal and no friend nearby.", lines, false)
        else -> HelpStatus("Not sent yet: no friend nearby and no internet.", lines, false)
    }
}
