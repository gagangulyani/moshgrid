package com.bitchat.android.ui.mosh

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.Friend
import com.bitchat.android.mosh.MessageFriends
import com.bitchat.android.mosh.MoshRuntime
import com.bitchat.android.mosh.broadcastPicks
import com.bitchat.android.mosh.broadcastUnticked
import com.bitchat.android.mosh.BroadcastSends
import com.bitchat.android.mosh.notSentLine
import com.bitchat.android.ui.ChatViewModel

/** The amber wash behind broadcast bubbles and selected chips, over the page background so both themes read. */
@Composable
internal fun broadcastWash(): Color = MoshColors.Amber.copy(alpha = 0.16f).compositeOver(MaterialTheme.colorScheme.background)

@Composable
internal fun broadcastEdge(): Color = MoshColors.Amber.copy(alpha = 0.3f).compositeOver(MaterialTheme.colorScheme.background)

/**
 * Broadcast (B1) and Who gets it (B2): one message to every friend ticked, each in their own chat with me.
 * Back from Who gets it returns here with the picks kept; back from here returns to People.
 */
@Composable
fun BroadcastPage(chatViewModel: ChatViewModel, onBack: () -> Unit) {
    val friends = remember { MoshRuntime.mutualFriends() }
    val ids = remember(friends) { friends.map { it.peerID } }
    var picked by remember { mutableStateOf(broadcastPicks(ids, MoshRuntime.prefs.broadcastUnticked)) }
    var draft by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    // "Not sent to Ben" after a send that did not reach everyone.
    var notice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(picked) { MoshRuntime.prefs.broadcastUnticked = broadcastUnticked(ids, picked) }

    androidx.activity.compose.BackHandler(onBack = onBack)
    run {
        BroadcastScreen(friends, picked, draft, sending, notice,
            onDraft = { draft = it.take(280); notice = null }, onBack = onBack, onPicked = { picked = it },
            onSend = {
                // A fast double tap lands before the button disables; send once.
                if (sending) return@BroadcastScreen
                val chosen = friends.filter { it.peerID in picked }
                val text = draft.trim()
                val body = MessageFriends.text(text, chosen.size, friends.size)
                val sends = BroadcastSends(chosen.map { it.peerID })
                sending = true
                notice = null
                // Each friend's result arrives on the main thread; the last one settles the broadcast.
                chosen.forEach { f ->
                    chatViewModel.sendPrivateTo(f.peerID, body) { id ->
                        sends.settle(f.peerID, id)?.let { out ->
                            sending = false
                            if (out.ids.isNotEmpty()) {
                                MoshRuntime.broadcasts.add(text, out.ids)
                                if (draft.trim() == text) draft = ""
                            }
                            notice = notSentLine(chosen.filter { it.peerID in out.notSent }.map { it.displayName })
                        }
                    }
                }
            })
    }
}

/** Board Several: who gets it (a tick per friend, remembered for next time) and the same message box as in a chat. */
@Composable
fun BroadcastScreen(friends: List<Friend>, picked: Set<String>, draft: String, sending: Boolean, notice: String?,
                    onDraft: (String) -> Unit, onBack: () -> Unit, onPicked: (Set<String>) -> Unit, onSend: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val chosen = friends.filter { it.peerID in picked }
    val n = chosen.size

    Column(Modifier.fillMaxSize().background(cs.background).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("Message several", fontWeight = FontWeight.ExtraBold, fontSize = 19.sp, modifier = Modifier.weight(1f).semantics { heading() })
        }
        Text("Each friend gets it in their own chat. Nobody sees who else did.", fontSize = 15.sp, color = cs.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
            friends.forEach { f ->
                val on = f.peerID in picked
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .toggleable(value = on, role = Role.Checkbox) { onPicked(if (it) picked + f.peerID else picked - f.peerID) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MoshAvatar(f.displayName, f.peerID, 40.dp)
                    Text(f.displayName, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f))
                    Checkbox(checked = on, onCheckedChange = null,
                        colors = CheckboxDefaults.colors(checkedColor = MoshColors.Amber, checkmarkColor = Color.Black))
                }
            }
        }
        if (notice != null) Text(notice, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = cs.error,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite })
        // The same box as in a chat: one line that grows, and a round send button.
        val to = if (n == 1) "1 friend" else "$n friends"
        val rowHeight = com.bitchat.android.ui.ComposerMetrics.rowHeight
        val style = com.bitchat.android.ui.ComposerMetrics.textStyle(cs.onSurface)
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).heightIn(min = rowHeight).clip(RoundedCornerShape(24.dp)).background(cs.surface)
                .padding(horizontal = 18.dp, vertical = (rowHeight - com.bitchat.android.ui.ComposerMetrics.line) / 2), contentAlignment = Alignment.CenterStart) {
                if (draft.isEmpty()) Text("Message", style = style, color = cs.onSurfaceVariant)
                BasicTextField(draft, onDraft, textStyle = style, cursorBrush = SolidColor(cs.primary), maxLines = 5,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Message to $to" })
            }
            val canSend = draft.isNotBlank() && n > 0 && !sending
            Box(Modifier.height(rowHeight), contentAlignment = Alignment.Center) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(if (canSend) cs.primary else cs.surface)
                    .clickable(enabled = canSend, role = Role.Button, onClick = onSend).semantics { contentDescription = "Send to $to" },
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Filled.Send, null, tint = if (canSend) cs.onPrimary else cs.onSurfaceVariant, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}
