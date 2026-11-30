package com.bitchat.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.model.BitchatMessage
import com.bitchat.android.model.DeliveryStatus
import com.bitchat.android.mosh.MessageStatusTimes
import com.bitchat.android.mosh.Tick
import com.bitchat.android.mosh.Via
import com.bitchat.android.mosh.statusPanelText
import com.bitchat.android.mosh.tickFor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What a private chat lends its messages' status panels: who it is with, and what they can do. */
data class ChatPeerActions(
    val name: String,
    val sendAgain: (BitchatMessage) -> Unit,
    /** Null when ringing isn't possible (not a friend, or my own Help is on). */
    val ring: (() -> Unit)?,
)

val LocalChatPeerActions = staticCompositionLocalOf<ChatPeerActions?> { null }

private fun hhmm(ms: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

/** Under my own message after a tap: each step with its time, or what "Not confirmed" means. */
@Composable
fun MessageStatusPanel(message: BitchatMessage, actions: ChatPeerActions) {
    val cs = MaterialTheme.colorScheme
    val status = message.deliveryStatus ?: return
    val sent = message.timestamp.time
    val tick = tickFor(status, sentAtMs = sent, nowMs = System.currentTimeMillis())
    val red = tick == Tick.NOT_CONFIRMED
    var more by remember(message.id) { mutableStateOf(false) }
    Column(
        Modifier.padding(top = 4.dp, end = 2.dp).widthIn(max = 300.dp)
            .background(cs.surface, RoundedCornerShape(14.dp))
            .then(if (red) Modifier.border(1.dp, cs.error.copy(alpha = 0.5f), RoundedCornerShape(14.dp)) else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (red) {
            val failed = status is DeliveryStatus.Failed
            Text(if (failed) "Not sent" else "Not confirmed", color = cs.error, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            val full = statusPanelText(tick, actions.name, sent, failed, ::hhmm)
            // One short line; the rest behind "More".
            val short = full.substringBefore(". ") + "."
            Text(if (more) full else short, fontSize = 14.sp, color = cs.onSurface)
            if (!more && full.length > short.length) {
                Text("More", fontSize = 14.sp, color = cs.secondary, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.heightIn(min = 32.dp).clickable(role = Role.Button) { more = true })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (message.type == com.bitchat.android.model.BitchatMessageType.Message) {
                    PanelButton("Send again", primary = true) { actions.sendAgain(message) }
                }
                actions.ring?.let { ring -> PanelButton("Ring ${actions.name}", primary = false, onClick = ring) }
            }
        } else {
            MessageStatusTimes.steps(message.id, sent).forEach { step ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val label = if (step.label == "Reached their phone") "Reached ${actions.name}'s phone"
                        else if (step.label == "Seen") "Seen by ${actions.name}" else step.label
                    Text(label, fontSize = 14.sp, color = cs.onSurface, modifier = Modifier.weight(1f))
                    step.atMs?.let { Text(hhmm(it), fontSize = 13.sp, color = cs.onSurfaceVariant) }
                }
            }
            when (MessageStatusTimes.via(message.id)) {
                Via.MESH -> Text("Went over Bluetooth.", fontSize = 13.sp, color = cs.onSurfaceVariant)
                Via.INTERNET -> Text("Went over the internet.", fontSize = 13.sp, color = cs.onSurfaceVariant)
                null -> Unit
            }
        }
    }
}

@Composable
private fun PanelButton(label: String, primary: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.heightIn(min = 44.dp).background(if (primary) cs.primary else cs.surfaceVariant, RoundedCornerShape(22.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = if (primary) cs.onPrimary else cs.onSurface) }
}
