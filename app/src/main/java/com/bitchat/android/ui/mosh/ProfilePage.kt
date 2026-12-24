package com.bitchat.android.ui.mosh

import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NearMe
import androidx.compose.material.icons.automirrored.outlined.Chat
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.FriendStatus
import com.bitchat.android.mosh.MoshRuntime
import kotlinx.coroutines.delay

/**
 * A friend's profile (WhatsApp's contact info): photo and name, Message / Find / Ring, where they
 * are, whether they see my location (the per-friend switch), groups we share, the safety code, and
 * Remove / Block at the bottom. The one profile page: Friends rows, the chat header and Find open it.
 * MoshGrid has no phone numbers, so none is shown.
 */
@Composable
fun ProfilePage(
    peerID: String,
    onBack: () -> Unit,
    onMessage: () -> Unit,
    onFind: () -> Unit,
    /** Null hides Ring (not a full friend, or my own Help is on). */
    onRing: (() -> Unit)?,
    onSafetyCode: (() -> Unit)?,
    onBlock: (() -> Unit)?,
    onRemoved: () -> Unit,
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var friend by remember(peerID) { mutableStateOf(MoshRuntime.friends.friends().firstOrNull { it.peerID == peerID }) }
    var paused by remember { mutableStateOf(MoshRuntime.prefs.pausedFriends) }
    LaunchedEffect(peerID) { while (true) { delay(3_000); friend = MoshRuntime.friends.friends().firstOrNull { it.peerID == peerID }; paused = MoshRuntime.prefs.pausedFriends } }
    androidx.activity.compose.BackHandler(onBack = onBack)
    val f = friend
    if (f == null) { LaunchedEffect(Unit) { onBack() }; return }
    val mutual = f.status == FriendStatus.FRIEND
    val locations by MoshRuntime.store.locations.collectAsState()
    val me by MoshRuntime.myLocation.collectAsState()
    val groups by com.bitchat.android.mosh.MoshGroups.store.groups.collectAsState()
    val shared = groups.filter { g -> !g.closed && g.roster.members.any { it.noiseKeyHex == f.noiseKeyHex } }
    var removing by remember { mutableStateOf(false) }
    var blocking by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(cs.background).verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp)) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        }
        // Tap the photo to see it big. Without one there is only the letter, so nothing to open.
        val photo = profilePhoto(f.peerID)
        var photoOpen by remember { mutableStateOf(false) }
        if (photo != null && photoOpen) ProfilePhotoView(f.displayName, photo) { photoOpen = false }
        Box(Modifier.clip(CircleShape).then(if (photo == null) Modifier else Modifier
            .clickable(role = Role.Button) { photoOpen = true }
            .semantics { contentDescription = "Open ${f.displayName}'s photo" })) {
            MoshAvatar(f.displayName, f.peerID, 112.dp)
        }
        Text(f.displayName, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
        Text(if (mutual) "Friend · you added each other" else "Waiting for them to add you",
            fontSize = 14.sp, color = if (mutual) cs.onSurfaceVariant else amberText())

        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ProfileAction("Message", Icons.AutoMirrored.Outlined.Chat, Modifier.weight(1f), onMessage)
            if (mutual) ProfileAction("Find", Icons.Outlined.NearMe, Modifier.weight(1f), onFind)
            if (onRing != null && mutual) ProfileAction("Ring", Icons.Outlined.NotificationsActive, Modifier.weight(1f), onRing)
        }

        ProfileCard {
            val loc = locations[f.peerID]
            val where = loc?.let { l ->
                val mins = ((System.currentTimeMillis() - l.takenAtMs).coerceAtLeast(0) / 60_000)
                val age = if (mins < 1) "just now" else if (mins < 60) "$mins min ago" else "${mins / 60} h ago"
                "Their location, $age"
            }
            val here = me
            if (here != null && loc != null) Column(Modifier.padding(top = 12.dp)) { WayLine(here, loc, rememberHeadingState(), cs.onSurface, fontSize = 16.sp) }
            ProfileLine(where ?: "No location from ${f.displayName} yet", loc?.let { l -> com.bitchat.android.mosh.FriendBattery.line(l.batteryPct) } ?: "When they share it, it shows here")
            MoshSwitchRow("Share my location with ${f.displayName}",
                when {
                    f.peerID in paused -> "Paused. If you call for help, they still see where you are."
                    !MoshRuntime.prefs.shareLocation -> "Off for everyone right now: turn on Share my location in You > Location."
                    else -> "They see where you are."
                },
                f.peerID !in paused, onChange = { on -> MoshRuntime.prefs.setPaused(f.peerID, !on); paused = MoshRuntime.prefs.pausedFriends })
        }

        ProfileCard {
            if (shared.isNotEmpty()) ProfileLine(shared.joinToString { it.roster.name }, if (shared.size == 1) "Group you're both in" else "Groups you're both in")
            ProfileLine("Safety code", "Compare 6 words to be sure it's really them", onClick = onSafetyCode)
        }

        ProfileCard {
            Text("Remove ${f.displayName}", color = cs.error, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { removing = true }.padding(vertical = 14.dp))
            if (onBlock != null) Text("Block ${f.displayName}", color = cs.error, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { blocking = true }.padding(vertical = 14.dp))
        }
    }

    if (removing) AlertDialog(
        onDismissRequest = { removing = false },
        title = { Text("Remove ${f.displayName}?") },
        text = { Text("They stop getting your location, calls for help and meeting points. Groups you share stay. MoshGrid doesn't tell them, but they may notice: to only hide where you are, turn off \"Share my location\" here instead. To add them again, scan each other or send them your invite link.") },
        confirmButton = { TextButton(onClick = { MoshRuntime.removeFriend(context, f); removing = false; onRemoved() }) { Text("Remove", color = cs.error) } },
        dismissButton = { TextButton(onClick = { removing = false }) { Text("Cancel") } },
    )
    if (blocking && onBlock != null) AlertDialog(
        onDismissRequest = { blocking = false },
        title = { Text("Block ${f.displayName}?") },
        text = { Text("You stop getting their messages, rings and requests, also in groups you share. They are removed as a friend. MoshGrid doesn't tell them, but they may notice.") },
        confirmButton = { TextButton(onClick = { blocking = false; onBlock(); MoshRuntime.removeFriend(context, f); onRemoved() }) { Text("Block", color = cs.error) } },
        dismissButton = { TextButton(onClick = { blocking = false }) { Text("Cancel") } },
    )
}

@Composable
private fun ProfileAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.heightIn(min = 72.dp).clip(MoshShapes.Tile).background(cs.surface).clickable(role = Role.Button, onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
        Icon(icon, contentDescription = null, tint = cs.primary, modifier = Modifier.size(22.dp))
        Text(label, color = cs.primary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
private fun ProfileCard(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).background(MaterialTheme.colorScheme.surface, MoshShapes.Tile)
        .padding(horizontal = 16.dp, vertical = 4.dp)) { content() }
}

@Composable
private fun ProfileLine(title: String, detail: String, onClick: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).padding(vertical = 12.dp)) {
        Text(title, fontSize = 16.sp)
        Spacer(Modifier.height(2.dp))
        Text(detail, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
