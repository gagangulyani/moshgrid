package com.bitchat.android.ui.mosh

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.MoshLooking
import com.bitchat.android.mosh.MoshRuntime
import com.bitchat.android.mosh.QuietAsk
import com.bitchat.android.mosh.QuietFriend

/** The clock for the quiet pages: minutes are enough. */
@Composable
private fun rememberMinuteClock(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(15_000); now = System.currentTimeMillis() } }
    return now
}

/**
 * Boards QuietJo and QuietWait: Jo's phone has gone quiet. Their last place and battery then, and three things to do:
 * Ring me when Jo is found (stays on until turned off, also in the background), Ask friends near there, Leave Jo a message.
 */
@Composable
internal fun QuietPage(peer: String, onAsk: () -> Unit, onMessage: () -> Unit, onFind: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val now = rememberMinuteClock()
    val heard by MoshRuntime.store.lastHeardMs.collectAsState()
    val places by MoshRuntime.store.locations.collectAsState()
    val me by MoshRuntime.myLocation.collectAsState()
    val spot by MoshRuntime.store.meetingPoint.collectAsState()
    val entries by MoshLooking.entries.collectAsState()
    val name = MoshRuntime.friends.displayName(peer) ?: "Your friend"
    val looking = remember(entries, peer) { MoshLooking.isLooking(peer) }
    val q = QuietFriend.of(name, heard[peer], places[peer], me, spot, now, MoshLooking.quietMs)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            MoshAvatar(name, peer, 56.dp)
            Column(Modifier.weight(1f)) {
                Text(name, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(q?.header ?: "Heard again", fontSize = 15.sp, color = if (q != null) MoshColors.Amber else cs.primary)
            }
        }
        if (q == null && !looking) {
            // Heard again while this page was open: nothing to look for.
            Text("$name's phone is back", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            PillButton("Show me the way", primary = true, onClick = onFind)
            return@Column
        }
        if (looking) {
            Text("You'll be told the moment $name's phone is heard", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            Row(Modifier.fillMaxWidth().clip(MoshShapes.Tile).background(cs.surface).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Ring me when $name is found", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("When $name comes into range or is heard again", fontSize = 14.sp, color = cs.onSurfaceVariant)
                }
                Switch(checked = true, onCheckedChange = { MoshLooking.stop(context, peer) },
                    modifier = Modifier.semantics { contentDescription = "Ring me when $name is found" })
            }
            Text("Stays on until you turn it off, even with MoshGrid in the background. Your phone rings like a call, even on silent.",
                fontSize = 15.sp, color = cs.onSurfaceVariant)
        } else q?.let {
            Column(Modifier.fillMaxWidth().clip(MoshShapes.Tile).background(cs.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(it.title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(it.text, fontSize = 15.sp, color = cs.onSurfaceVariant)
            }
        }
        if (!com.bitchat.android.mosh.HelpNotifier.canAlert(context))
            Text("Notifications are off for MoshGrid, so it can't ring when $name is found.", fontSize = 15.sp, color = MoshColors.Amber)
        q?.let { c ->
            Column(Modifier.fillMaxWidth().clip(MoshShapes.Tile).background(cs.surface).padding(horizontal = 16.dp, vertical = 6.dp)) {
                if (c.placeLabel != null) QuietFact(c.placeLabel, c.place ?: "Not known")
                if (c.battery != null && !looking) QuietFact("Battery then", c.battery)
                if (c.placeLabel == null) QuietFact("Last place", "None came from $name")
            }
        }
        if (looking) PillButton("Back to Find", primary = true, onClick = onFind)
        else {
            PillButton("Ring me when $name is found", primary = true) {
                if (!MoshLooking.start(context, peer))
                    android.widget.Toast.makeText(context, "Only friends who added you back can be looked for.", android.widget.Toast.LENGTH_LONG).show()
            }
            PillButton("Ask friends near there", primary = false, onClick = onAsk)
            PillButton("Leave $name a message", primary = false, onClick = onMessage)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun QuietFact(label: String, value: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

/**
 * Board QuietAsk: the friends who were near Jo's last place, nearest first, ticked within 200 m. Each picked friend
 * gets a normal chat message ([onSend]).
 */
@Composable
internal fun QuietAskPage(peer: String, onSend: (String, String) -> Unit, onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val now = rememberMinuteClock()
    val heard by MoshRuntime.store.lastHeardMs.collectAsState()
    val places by MoshRuntime.store.locations.collectAsState()
    val me by MoshRuntime.myLocation.collectAsState()
    val spot by MoshRuntime.store.meetingPoint.collectAsState()
    val name = MoshRuntime.friends.displayName(peer) ?: "your friend"
    val rows = remember(places, me, now / 60_000) { QuietAsk.rows(peer, places[peer], MoshRuntime.friends.friends(), places, me, now) }
    var picked by remember(peer) { mutableStateOf<Set<String>?>(null) }
    val ticks = picked ?: rows.filter { it.ticked }.map { it.peerID }.toSet()
    val q = QuietFriend.of(name, heard[peer], places[peer], me, spot, now, MoshLooking.quietMs)
    val text = QuietAsk.text(name, q?.placeWord, q?.quietMinutes)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Ask friends who were near $name", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Text("They get: \u201c$text\u201d", fontSize = 15.sp, color = cs.onSurfaceVariant)
        if (rows.isEmpty()) Text("No friend has shared a place lately.", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        else Column(Modifier.fillMaxWidth().clip(MoshShapes.Tile).background(cs.surface).padding(vertical = 4.dp)) {
            rows.forEach { r ->
                val on = r.peerID in ticks
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp)
                    .clickable(role = Role.Checkbox) { picked = if (on) ticks - r.peerID else ticks + r.peerID }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MoshAvatar(r.name, r.peerID, 44.dp)
                    Column(Modifier.weight(1f)) {
                        Text(r.name, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        r.line?.let { Text(it, fontSize = 14.sp, color = cs.onSurfaceVariant) }
                    }
                    Checkbox(checked = on, onCheckedChange = null)
                }
            }
        }
        val names = rows.filter { it.peerID in ticks }.map { it.name }
        if (rows.isNotEmpty() && rows.none { it.ticked } && picked == null)
            Text("Nobody was near $name's last place. Tick who to ask.", fontSize = 15.sp, color = cs.onSurfaceVariant)
        if (names.isNotEmpty()) PillButton(QuietAsk.button(names), primary = true, icon = Icons.Outlined.Campaign) {
            rows.filter { it.peerID in ticks }.forEach { onSend(it.peerID, text) }
            android.widget.Toast.makeText(context, "Asked " + com.bitchat.android.mosh.Notices.names(names) + " in your chats",
                android.widget.Toast.LENGTH_SHORT).show()
            onDone()
        }
    }
}

/** Board Looking: on Find while Looking for is on. "Looking for Jo · Rings when Jo is found · Stop". */
@Composable
internal fun LookingStrips(onOpen: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val entries by MoshLooking.entries.collectAsState()
    val friends = remember(entries) { MoshRuntime.mutualFriends().filter { it.noiseKeyHex in entries.keys } }
    friends.forEach { f ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(MoshShapes.Card)
            .background(cs.primary.copy(alpha = 0.14f)).clickable(role = Role.Button, onClickLabel = "Open ${f.displayName}") { onOpen(f.peerID) }
            .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MoshAvatar(f.displayName, f.peerID, 36.dp)
            Column(Modifier.weight(1f)) {
                Text("Looking for ${f.displayName}", fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Rings when ${f.displayName} is found", fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.heightIn(min = 48.dp).clip(MoshShapes.Pill).clickable(role = Role.Button) { MoshLooking.stop(context, f.peerID) }
                .semantics { contentDescription = "Stop looking for ${f.displayName}" }
                .padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                Text("Stop", fontWeight = FontWeight.Bold, color = cs.primary)
            }
        }
    }
}
