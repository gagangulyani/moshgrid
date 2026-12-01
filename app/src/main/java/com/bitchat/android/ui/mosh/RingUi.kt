package com.bitchat.android.ui.mosh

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
        MoshRings.RingResult.HelpOn -> Toast.makeText(context, "Your Help is on, so your friends are already alerted.", Toast.LENGTH_LONG).show()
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
        text = { Text("Rings $name's phone loudly for 30 seconds. Use it when a message isn't enough.") },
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
            modifier = Modifier.heightIn(min = 40.dp).clickable(role = Role.Button) { MoshRings.stop(context, peerID) }.padding(horizontal = 8.dp, vertical = 10.dp))
    }
}
