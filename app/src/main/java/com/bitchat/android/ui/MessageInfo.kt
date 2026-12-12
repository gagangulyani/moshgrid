package com.bitchat.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.model.BitchatMessage
import com.bitchat.android.model.DeliveryStatus
import com.bitchat.android.mosh.MessageStatusTimes
import com.bitchat.android.mosh.Via
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What a private chat lends its messages: who it is with, and how to send one of mine again (same id). */
data class ChatPeerActions(
    val name: String,
    val sendAgain: (BitchatMessage) -> Unit,
)

val LocalChatPeerActions = staticCompositionLocalOf<ChatPeerActions?> { null }

private fun hhmm(ms: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

/** Long-press > Message info on my own message: each step with its time, and how it travelled. */
@Composable
fun MessageInfo(message: BitchatMessage, name: String) {
    val cs = MaterialTheme.colorScheme
    val failed = message.deliveryStatus is DeliveryStatus.Failed
    val receiptsOn = !com.bitchat.android.mosh.MoshRuntime.isInitialised || com.bitchat.android.mosh.MoshRuntime.prefs.readReceipts
    Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MessageStatusTimes.steps(message.id, message.timestamp.time, message.deliveryStatus, receiptsOn).forEach { step ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                val label = when {
                    step.label == "Reached their phone" -> "Reached $name's phone"
                    step.label == "Read" -> "Read by $name"
                    // The time it was written; it never left the phone.
                    step.label == "Sent" && failed -> "Not sent"
                    else -> step.label
                }
                Text(label, fontSize = 14.sp, color = if (label == "Not sent") cs.error else cs.onSurface, modifier = Modifier.weight(1f))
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
