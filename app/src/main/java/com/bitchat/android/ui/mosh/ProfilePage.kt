package com.bitchat.android.ui.mosh

import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NearMe
import androidx.compose.material.icons.outlined.Share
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
import kotlinx.coroutines.launch

/**
 * A friend's page (boards Profile, ProfileWaiting, RemoveFriend, BlockFriend): photo and name, how far and how fresh,
 * Message / Find / Ring, whether they see where I am (the per-friend switch), groups we share, "Check it's really Jo",
 * and Remove / Block. The one profile page: Chats rows, the chat header and Find open it. A friend who hasn't accepted
 * yet gets "Send the link again" and "Cancel request" instead (Cancel runs [MoshRuntime.removeFriend]: it tells them and
 * cancels what I sent, so a late yes adds nobody). MoshGrid has no phone numbers, so none is shown.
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
    /** 1.9 (8.1): their phone has gone quiet, "Look for Jo" opens the quiet page. */
    onLookFor: (() -> Unit)? = null,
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
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val name = f.displayName

    Column(Modifier.fillMaxSize().background(cs.background).verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp)) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        }
        // Tap the photo to see it big. Without one there is only the letter, so nothing to open.
        val photo = profilePhoto(f.peerID)
        var photoOpen by remember { mutableStateOf(false) }
        if (photo != null && photoOpen) ProfilePhotoView(name, photo) { photoOpen = false }
        Box(Modifier.clip(CircleShape).then(if (photo == null) Modifier else Modifier
            .clickable(role = Role.Button) { photoOpen = true }
            .semantics { contentDescription = "See the photo of $name" })) {
            MoshAvatar(name, f.peerID, 112.dp)
        }
        Text(name, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
        if (mutual) {
            val loc = locations[f.peerID]
            val here = me
            val line = if (loc != null && here != null) com.bitchat.android.mosh.ProfileCopy.away(
                com.bitchat.android.mosh.distanceM(here.lat, here.lon, loc.lat, loc.lon), System.currentTimeMillis() - loc.takenAtMs)
                else if (loc != null) "Sharing where they are" else "No place from $name yet"
            Text(line ?: "", fontSize = 16.sp, color = cs.onSurfaceVariant)
            // R14: a friend's low battery shows here.
            loc?.let { l -> com.bitchat.android.mosh.FriendBattery.line(l.batteryPct) }?.let { Text(it, fontSize = 14.sp, color = amberText()) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ProfileAction("Message", Icons.AutoMirrored.Outlined.Chat, Modifier.weight(1f), onMessage)
                ProfileAction("Find", Icons.Outlined.NearMe, Modifier.weight(1f), onFind)
                if (onRing != null) ProfileAction("Ring", Icons.Outlined.NotificationsActive, Modifier.weight(1f), onRing)
            }
            // Board QuietJo: a quiet friend's page leads to Looking for them.
            val heard by MoshRuntime.store.lastHeardMs.collectAsState()
            if (onLookFor != null && com.bitchat.android.mosh.QuietFriend.isQuiet(heard[f.peerID], System.currentTimeMillis(), com.bitchat.android.mosh.MoshLooking.quietMs))
                ProfileCard { ProfileLine("Look for $name", "Phone quiet. Ring me when $name is found", onClick = onLookFor) }
            ProfileCard {
                MoshSwitchRow("$name can see where I am",
                    if (!MoshRuntime.prefs.shareLocation) "Off for everyone in Who can see me. Calling for help always shows it"
                    else "Calling for help always shows it",
                    f.peerID !in paused, onChange = { on -> MoshRuntime.prefs.setPaused(f.peerID, !on); paused = MoshRuntime.prefs.pausedFriends })
            }
            // Board ProfileNearby (task 6.8): local only, from the Bluetooth connections MoshGrid already has.
            var watching by remember(f.noiseKeyHex) { mutableStateOf(f.noiseKeyHex.lowercase() in MoshRuntime.prefs.nearbyWatch) }
            ProfileCard {
                MoshSwitchRow("Tell me when $name is nearby", "When $name comes into Bluetooth range", watching,
                    onChange = { on -> MoshRuntime.prefs.setNearbyWatch(f.noiseKeyHex, on); watching = on })
            }
            if (shared.isNotEmpty()) ProfileCard { ProfileLine("Groups together", shared.joinToString { it.roster.name }) }
            ProfileCard { ProfileLine("Check it's really $name", "Compare 6 words", onClick = onSafetyCode) }
        } else {
            // Board ProfileWaiting: when I asked, why it matters, and the two things to do about it.
            val askedAt = remember(f.noiseKeyHex) {
                com.bitchat.android.services.ContactIdentityResolver.bytesFromHex(f.noiseKeyHex)?.let { key ->
                    runCatching { com.bitchat.android.favorites.FavoritesPersistenceService.shared.getFavoriteStatus(key)?.favoritedAt?.time }.getOrNull()
                }
            }
            Text(com.bitchat.android.mosh.ProfileCopy.asked(askedAt, System.currentTimeMillis()), fontSize = 16.sp, color = amberText(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
            Text(com.bitchat.android.mosh.ProfileCopy.waitingWhy(name), fontSize = 15.sp, color = cs.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Send the link again", primary = true, icon = Icons.Outlined.Share) { scope.launch { shareMyInvite(context) } }
                PillButton("Cancel request", primary = false) { MoshRuntime.removeFriend(context, f); onRemoved() }
            }
        }

        // A friend who hasn't accepted yet can still be blocked; Cancel request above is their Remove (board ProfileWaiting).
        if (mutual || onBlock != null) ProfileCard {
            if (mutual) Text("Remove", color = cs.error, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { removing = true }.padding(vertical = 14.dp))
            if (onBlock != null) Text("Block", color = cs.error, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { blocking = true }.padding(vertical = 14.dp))
        }
    }

    if (removing) AlertDialog(
        onDismissRequest = { removing = false },
        title = { Text(com.bitchat.android.mosh.ProfileCopy.removeTitle(name)) },
        text = { Text(com.bitchat.android.mosh.ProfileCopy.removeBody(name)) },
        confirmButton = { TextButton(onClick = { MoshRuntime.removeFriend(context, f); removing = false; onRemoved() }) { Text("Remove $name", color = cs.error) } },
        dismissButton = { TextButton(onClick = { removing = false }) { Text("Cancel") } },
    )
    if (blocking && onBlock != null) AlertDialog(
        onDismissRequest = { blocking = false },
        title = { Text(com.bitchat.android.mosh.ProfileCopy.blockTitle(name)) },
        text = { Text(com.bitchat.android.mosh.ProfileCopy.blockBody(name)) },
        confirmButton = { TextButton(onClick = { blocking = false; onBlock(); MoshRuntime.removeFriend(context, f); onRemoved() }) { Text("Block $name", color = cs.error) } },
        dismissButton = { TextButton(onClick = { blocking = false }) { Text("Cancel") } },
    )
}

@Composable
internal fun ProfileAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.heightIn(min = 72.dp).clip(MoshShapes.Tile).background(cs.surface).clickable(role = Role.Button, onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
        Icon(icon, contentDescription = null, tint = cs.primary, modifier = Modifier.size(22.dp))
        Text(label, color = cs.primary, fontWeight = FontWeight.Bold, fontSize = 15.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, lineHeight = 18.sp)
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
