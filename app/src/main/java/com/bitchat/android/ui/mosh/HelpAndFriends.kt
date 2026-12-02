package com.bitchat.android.ui.mosh

import androidx.compose.foundation.clickable
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.FriendStatus
import com.bitchat.android.mosh.MoshMonitor
import com.bitchat.android.mosh.MoshRuntime
import kotlinx.coroutines.delay

const val HOLD_SECONDS = 3

/** Hold for 3 seconds to alert friends; repeats every 2 minutes until cancelled. */
@Composable
fun HelpScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    var note by remember { mutableStateOf("") }
    var holding by remember { mutableStateOf(false) }
    var left by remember { mutableIntStateOf(HOLD_SECONDS) }
    var active by remember { mutableStateOf(MoshRuntime.help.activeAlertId != null) }
    val ring = remember { Animatable(0f) }

    LaunchedEffect(holding) {
        left = HOLD_SECONDS
        while (holding && left > 0) { delay(1_000); if (holding) left-- }
        if (holding && left == 0) {
            MoshRuntime.help.raise(note)
            MoshMonitor.event(context, "help_raised")
            active = true; holding = false
        }
    }
    // The ring only shows progress; the countdown above decides when Help is sent.
    LaunchedEffect(holding) {
        if (holding) ring.animateTo(1f, tween(HOLD_SECONDS * 1_000, easing = LinearEasing)) else ring.snapTo(0f)
    }

    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    // Three bands that fill the screen: what this is (top), the Hold button (middle, as big as fits),
    // the optional note and the 112 line (bottom, near the thumb). Scrolls only when it doesn't fit.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().then(Modifier.imePadding())) {
    val holdSide = minOf(maxWidth - 72.dp, maxHeight - 400.dp, 320.dp).coerceAtLeast(200.dp)
    val friendCount = remember { MoshRuntime.mutualFriends().size }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
        .padding(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.SpaceBetween) {
        // Top: what this is.
        Column {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (active) "Close" else "Cancel", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                }
            }
            if (active) {
                // Honest status: who it went to and how. A Bluetooth send has no receipt, so say "sent", not "received".
                var routes by remember { mutableStateOf(MoshRuntime.help.lastRoutes) }
                LaunchedEffect(Unit) { while (true) { routes = MoshRuntime.help.lastRoutes; delay(2_000) } }
                val status = helpStatus(routes)
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(44.dp).clip(CircleShape).background(MoshColors.Red.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                            Text("!", color = MoshColors.Red, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
                        }
                        Text(status.headline, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold,
                            color = if (status.reachedAnyone) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
                    }
                    status.lines.forEach { Text(it, fontSize = 17.sp) }
                    Text("Trying again every minute or two", color = soft)
                }
            } else {
                Text("Alert your friends", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
                Text("They see where you are and what to look for. Only your friends.", fontSize = 17.sp, color = soft)
                if (friendCount == 0) {
                    Text("No friend has scanned you back yet, so nobody will get this. In danger, call 112.",
                        fontSize = 15.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f)).padding(horizontal = 14.dp, vertical = 12.dp))
                }
            }
        }
        // Middle: the Hold button, as big as the screen allows.
        if (!active) {
            Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                val track = MoshColors.Red.copy(alpha = 0.25f)
                Box(
                    Modifier.size(holdSide)
                        .drawBehind {
                            drawCircle(track)
                            drawArc(MoshColors.Red, startAngle = -90f, sweepAngle = 360f * ring.value, useCenter = true)
                        }
                        .semantics { role = androidx.compose.ui.semantics.Role.Button; contentDescription = "Alert. Hold for $HOLD_SECONDS seconds." }
                        .pointerInput(Unit) {
                            detectTapGestures(onPress = { holding = true; tryAwaitRelease(); holding = false })
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(Modifier.size(holdSide - 34.dp).clip(CircleShape).background(MoshColors.Red).padding(horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text(if (holding) "$left" else "Hold", fontSize = if (holding) 96.sp else 40.sp,
                            fontWeight = FontWeight.ExtraBold, color = Color.White, lineHeight = if (holding) 96.sp else 40.sp)
                        Text(if (holding) "Keep holding" else "for $HOLD_SECONDS seconds. Let go to stop.", fontSize = 15.sp, color = Color.White,
                            textAlign = TextAlign.Center)
                    }
                }
            }
        }
        // Bottom, near the thumb: the note (or cancel) and the 112 line.
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (active) {
                Button(onClick = { MoshRuntime.help.cancel(); active = false },
                    modifier = Modifier.fillMaxWidth().height(56.dp), shape = MoshShapes.Pill,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.onSurface,
                        contentColor = MaterialTheme.colorScheme.background)) {
                    Text("I'm OK now, cancel", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
                EmergencyLine("Not an emergency service. In danger, call 112.")
            } else {
                OutlinedTextField(value = note, onValueChange = { note = it.take(120) },
                    label = { Text("What to look for (optional)") },
                    placeholder = { Text("e.g. Red cap, near the sound desk") },
                    supportingText = { Text("What you're wearing or a landmark, so friends spot you fast.") },
                    shape = MoshShapes.Card, modifier = Modifier.fillMaxWidth())
                EmergencyLine("This alerts your friends, not emergency services. In danger, call 112.")
            }
        }
    }
    }
}

/** Small centred 112 line with the dial action. */
@Composable
private fun EmergencyLine(text: String) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        TextButton(onClick = {
            runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:112")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure {
                    com.bitchat.android.mosh.MoshMonitor.failed("dial_failed", it)
                    android.widget.Toast.makeText(context, "Couldn't open the phone app. Dial 112 yourself.", android.widget.Toast.LENGTH_LONG).show()
                }
        }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Call 112", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error) }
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
        sent.isNotEmpty() -> HelpStatus("Help sent", lines, true)
        waiting.isNotEmpty() -> HelpStatus("Not sent yet: no signal and no friend nearby.", lines, false)
        else -> HelpStatus("Not sent yet: no friend nearby and no internet.", lines, false)
    }
}
