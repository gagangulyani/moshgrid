package com.bitchat.android.ui.mosh

import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.foundation.layout.Spacer
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.MoshRings
import com.bitchat.android.mosh.MoshRuntime
import com.bitchat.android.mosh.Ring
import com.bitchat.android.mosh.RingBook
import kotlinx.coroutines.delay

private val RingAmber = Color(0xFFFFC266)

/** Ring [peerID], explaining Ring the first time, and saying why when it can't. */
fun ringWithFeedback(context: Context, peerID: String) {
    val name = MoshRuntime.friends.displayName(peerID) ?: "your friend"
    when (val r = MoshRings.ring(context, peerID)) {
        MoshRings.RingResult.Sent -> Unit
        is MoshRings.RingResult.TooSoon -> Toast.makeText(context,
            "Still ringing $name. Ring again in ${((r.atMs - System.currentTimeMillis()) / 1000).coerceAtLeast(1)} s.", Toast.LENGTH_SHORT).show()
        MoshRings.RingResult.HelpOn -> Toast.makeText(context, "Help is on, so your friends already know.", Toast.LENGTH_LONG).show()
        MoshRings.RingResult.TheirAlert -> Toast.makeText(context, "$name needs help, so MoshGrid won't make their phone ring.", Toast.LENGTH_LONG).show()
        MoshRings.RingResult.NotReachable -> Toast.makeText(context, "Can't reach $name right now. Turn on Bluetooth or Internet.", Toast.LENGTH_LONG).show()
    }
}

/**
 * The bell's tap: the first time, one line on what Ring does, then never again.
 * Returns a lambda for the bell and draws the explainer when needed.
 */
@Composable
fun rememberRingAction(peerID: String?): (() -> Unit)? {
    val context = LocalContext.current
    var asking by remember { mutableStateOf(false) }
    if (peerID == null) return null
    val name = MoshRuntime.friends.displayName(peerID) ?: "your friend"
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Ring $name?") },
        text = { Text("$name's phone rings loudly for 30 seconds. Use it when a message isn't enough.") },
        confirmButton = { TextButton(onClick = { asking = false; MoshRuntime.prefs.ringExplained = true; ringWithFeedback(context, peerID) }) { Text("Ring") } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } },
    )
    return { if (MoshRuntime.prefs.ringExplained) ringWithFeedback(context, peerID) else asking = true }
}

/** In the chat after I ring: whether it reached their phone ("Ringing on Jo's phone · 0:12 [Stop]"), then their answer. */
@Composable
fun RingStatusLine(peerID: String?) {
    if (peerID == null) return
    val context = LocalContext.current
    val outgoing by MoshRings.outgoing.collectAsState()
    val o = outgoing[peerID] ?: return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(o) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
    val elapsed = now - o.startedMs
    if (elapsed > 10 * 60_000L) return
    val name = MoshRuntime.friends.displayName(peerID) ?: "Your friend"
    val cs = MaterialTheme.colorScheme
    val ringing = RingBook.isRinging(o.startedMs, now, o.answeredReply != null, o.stopped)
    val text = RingBook.statusLine(name, o.startedMs, now, o.receivedMs, o.quiet, o.answeredReply, o.stopped, MoshRings.confirms(peerID))
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
        .background(cs.surface, MoshShapes.Pill).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = RingAmber, modifier = Modifier.size(18.dp))
        Text(text, fontSize = 14.sp, modifier = Modifier.weight(1f))
        if (ringing) Text("Stop", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = cs.onSurface,
            modifier = Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { MoshRings.stop(context, peerID) }.padding(horizontal = 8.dp, vertical = 14.dp))
    }
}

/**
 * Ring the group (board RingGroup): the board's three words. 1.9.0 sends "Come to me" as today's regroup and the other
 * two as a plain ring plus a chat line with the words (R7, [RingBook.groupSend]).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun GroupRingSheet(groupId: String, groupName: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val phones = remember(groupId) { com.bitchat.android.mosh.MoshGroups.otherMembers(groupId) }
    com.bitchat.android.core.ui.component.sheet.BitchatBottomSheet(onDismissRequest = onDismiss) {
        androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Ring $groupName", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Text(if (phones == 1) "1 phone rings for 30 seconds." else "$phones phones ring for 30 seconds.", fontSize = 15.sp, color = cs.onSurfaceVariant)
            RingBook.GROUP_CHOICES.forEach { reason ->
                val label = RingBook.reasonText(reason) ?: return@forEach
                val lead = reason == RingBook.GROUP_CHOICES.first()
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).background(if (lead) RingAmber else cs.surfaceVariant, MoshShapes.Pill)
                    .clickable(role = Role.Button) {
                        onDismiss()
                        when (val r = MoshRings.ringGroup(context, groupId, reason)) {
                            MoshRings.RingResult.Sent -> Unit
                            is MoshRings.RingResult.TooSoon -> Toast.makeText(context, "Still ringing. Ring again in ${((r.atMs - System.currentTimeMillis()) / 1000).coerceAtLeast(1)} s.", Toast.LENGTH_SHORT).show()
                            MoshRings.RingResult.HelpOn -> Toast.makeText(context, "Help is on, so your friends already know.", Toast.LENGTH_LONG).show()
                            MoshRings.RingResult.TheirAlert, MoshRings.RingResult.NotReachable -> Toast.makeText(context, "Can't reach anyone in $groupName right now. Turn on Bluetooth or Internet.", Toast.LENGTH_LONG).show()
                        }
                    }.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = if (lead) Color.Black else cs.onSurface)
                }
            }
            Spacer(Modifier.heightIn(min = 8.dp))
        }
    }
}

/** In a group chat after I ring it: who's ringing, who picked up and what they said, who wasn't reached. Stop while ringing. */
@Composable
fun GroupRingStatus(groupId: String) {
    val rings by MoshRings.groupRings.collectAsState()
    val outgoing by MoshRings.outgoing.collectAsState()
    val g = rings[groupId] ?: return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(g) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
    if (now - g.startedMs > 10 * 60_000L) return
    val cs = MaterialTheme.colorScheme
    val ringing = now - g.startedMs < RingBook.RING_MS && g.members.any { p -> outgoing[p]?.let { it.answeredReply == null && !it.stopped } == true }
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
        .background(cs.surface, MoshShapes.Card).padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = RingAmber, modifier = Modifier.size(18.dp))
            Text(" Group ring" + (RingBook.reasonText(g.reason)?.let { ": $it" } ?: ""), fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            if (ringing) Text("Stop", fontWeight = FontWeight.Bold, fontSize = 14.sp,
                modifier = Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { MoshRings.stopGroup(groupId) }.padding(horizontal = 8.dp, vertical = 14.dp))
        }
        g.members.forEach { p ->
            val o = outgoing[p]?.takeIf { it.ringId == g.ringId } ?: return@forEach
            val name = MoshRuntime.friends.displayName(p) ?: com.bitchat.android.mosh.MoshGroups.memberByPeer(p)?.name ?: "Someone"
            Text(RingBook.statusLine(name, o.startedMs, now, o.receivedMs, o.quiet, o.answeredReply, o.stopped, MoshRings.confirms(p)),
                fontSize = 13.sp, color = cs.onSurfaceVariant)
        }
    }
}

/** Board ChatAttach: "Add a photo", then Camera or Gallery. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AddPhotoSheet(onDismiss: () -> Unit, onCamera: () -> Unit, onGallery: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    com.bitchat.android.core.ui.component.sheet.BitchatBottomSheet(onDismissRequest = onDismiss) {
        androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Add a photo", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            listOf(Triple("Camera", Icons.Filled.PhotoCamera, onCamera),
                Triple("Gallery", Icons.Filled.Photo, onGallery)).forEach { (label, icon, go) ->
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).background(cs.surfaceVariant, MoshShapes.Pill)
                    .clickable(role = Role.Button, onClick = go).padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(icon, contentDescription = null, tint = cs.onSurface)
                    Text(label, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.heightIn(min = 8.dp))
        }
    }
}
