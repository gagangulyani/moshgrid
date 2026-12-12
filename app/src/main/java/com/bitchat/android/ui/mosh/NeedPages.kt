package com.bitchat.android.ui.mosh

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.NearMe
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.HelpAlert
import com.bitchat.android.mosh.HelpRepeater
import com.bitchat.android.mosh.LocationUpdate
import com.bitchat.android.mosh.MoshRuntime

private fun HelpAlert.place(): LocationUpdate? =
    if (HelpRepeater.isLocationUnknown(this)) null else LocationUpdate(lat, lon, accuracyM, raisedAtMs, 0)

/** How far and which way the friend behind an alert is, on the red strip. Nothing when no place came with it. */
@Composable
internal fun AlertWay(alert: HelpAlert?) {
    val me = MoshRuntime.myLocation.collectAsState().value ?: return
    WayLine(me, alert?.place() ?: return, rememberHeadingState(), Color.White, arrowColor = Color.White)
}

/** Two or more friends need help (1.8.1): each with the way to them, or a message when no place came. */
@Composable
internal fun NeedHelpPage(help: Map<String, HelpAlert>, me: LocationUpdate?, now: Long, onFind: (String) -> Unit, onMessage: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val heading = rememberHeadingState()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (help.isEmpty()) Text("Nobody needs help right now.", fontSize = 17.sp, modifier = Modifier.padding(8.dp))
        help.entries.sortedByDescending { it.value.raisedAtMs }.forEach { (peer, h) ->
            val name = MoshRuntime.friends.displayName(peer) ?: "A friend"
            val place = h.place()
            val mins = (now - h.raisedAtMs).coerceAtLeast(0) / 60_000
            val heard = if (mins < 1) "Heard from just now" else if (mins < 60) "Heard from $mins min ago" else "Heard from ${mins / 60} h ago"
            MoshCard {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                        MoshAvatar(name, peer, 48.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(name, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                            if (place == null) Text("No place sent", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = amberText())
                            else if (me != null) WayLine(me, place, heading, cs.onSurface, fontSize = 15.sp)
                            Text(heard, fontSize = 14.sp, color = cs.onSurfaceVariant)
                            if (h.note.isNotBlank()) Text("Look for: ${h.note}", fontSize = 15.sp)
                        }
                    }
                    if (place != null) PillButton("Find $name", primary = true, icon = Icons.Outlined.NearMe) { onFind(peer) }
                    else PillButton("Message $name", primary = true, icon = Icons.AutoMirrored.Outlined.Chat) { onMessage(peer) }
                }
            }
        }
    }
}

/** From the bell: what Android was not allowed, what each is for, and one button. Closes by itself once both are on. */
@Composable
internal fun FixPage(bluetooth: Boolean, location: Boolean, onAllow: () -> Unit, onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    LaunchedEffect(bluetooth, location) { if (bluetooth && location) onClose() }
    Column(Modifier.fillMaxSize().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Until both are on, MoshGrid only works with internet. Android needs the precise location for Bluetooth too.", fontSize = 17.sp,
                modifier = Modifier.padding(horizontal = 6.dp))
            MoshCard { Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                FixRow(Icons.Outlined.Bluetooth, "Bluetooth", "Reaches friends nearby without signal", bluetooth)
                FixRow(Icons.Outlined.LocationOn, "Precise location", "Needed to find each other", location)
            } }
        }
        PillButton("Allow", primary = true, onClick = onAllow)
        PillButton("Not now", primary = false, onClick = onClose)
    }
}

@Composable
private fun FixRow(icon: ImageVector, name: String, why: String, on: Boolean) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        IconBubble(icon, if (on) cs.primary else amberText())
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(why, fontSize = 14.sp, color = cs.onSurfaceVariant)
        }
        Text(if (on) "On" else "Off", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (on) cs.primary else amberText())
    }
}
