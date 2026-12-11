package com.bitchat.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.model.BitchatMessage
import com.bitchat.android.model.BitchatMessageType

/** The one-line quote a reply carries as its first line ("↩ Jo: On my way"). */
fun replyQuote(name: String, m: BitchatMessage): String =
    // The receiving phone matches this snippet to the real message (ReplyQuote), so both sides cut it the same way.
    "↩ $name: " + com.bitchat.android.mosh.ReplyQuote.snippetOf(quotedText(m))

/**
 * Long-press on a message (1.6, like WhatsApp): Try again (mine, not sent), Reply, Copy, Message info (mine), Delete.
 * [info] is null for messages that aren't mine. [onReply] is null for a deleted message (only Delete for me is left).
 * 1.8: [onDeleteForEveryone] (my own text messages) adds "Delete for everyone" after Delete, confirmed with
 * [everyoneBody] (who it goes to and that they may have seen it).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun MessageActionsSheet(
    preview: String, copyText: String?, onDismiss: () -> Unit, onReply: (() -> Unit)?, onDelete: () -> Unit,
    info: (@Composable () -> Unit)?,
    /** Instead of [info] inline: open the info elsewhere (group chats have their own receipts sheet). */
    onInfo: (() -> Unit)? = null,
    /** Set for my own message that was not sent: send it again, same message. */
    onTryAgain: (() -> Unit)? = null,
    onDeleteForEveryone: (() -> Unit)? = null,
    everyoneBody: String = "",
) {
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var showInfo by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }
    var askEveryone by remember { mutableStateOf(false) }
    com.bitchat.android.core.ui.component.sheet.BitchatBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // The message, highlighted, so it's clear which one this is about.
            Text(preview,
                maxLines = 3, overflow = TextOverflow.Ellipsis, fontSize = 15.sp,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(cs.primary.copy(alpha = 0.14f)).padding(12.dp))
            if (showInfo && info != null) { info(); return@Column }
            if (askEveryone && onDeleteForEveryone != null) {
                Text(com.bitchat.android.mosh.DeletedMessage.CONFIRM_TITLE, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 8.dp))
                Text(everyoneBody, fontSize = 15.sp, modifier = Modifier.padding(bottom = 8.dp))
                Action(Icons.Outlined.Delete, "Delete for everyone", cs.error) { onDeleteForEveryone(); onDismiss() }
                Action(null, "Cancel") { askEveryone = false }
                return@Column
            }
            if (askDelete) {
                if (onDeleteForEveryone != null) {
                    Text("Delete this message?", fontSize = 15.sp, modifier = Modifier.padding(vertical = 8.dp))
                    Action(Icons.Outlined.Delete, "Delete for everyone", cs.error) { askEveryone = true }
                    Action(Icons.Outlined.Delete, "Delete for me", cs.error) { onDelete(); onDismiss() }
                } else {
                    Text("Delete this message from this phone? It stays on the other phone.", fontSize = 15.sp, modifier = Modifier.padding(vertical = 8.dp))
                    Action(Icons.Outlined.Delete, "Delete for me", cs.error) { onDelete(); onDismiss() }
                }
                Action(null, "Cancel") { askDelete = false }
                return@Column
            }
            if (onTryAgain != null) Action(Icons.Outlined.Refresh, "Try again", cs.error) { onTryAgain(); onDismiss() }
            if (onReply != null) Action(Icons.AutoMirrored.Filled.Reply, "Reply") { onReply(); onDismiss() }
            if (copyText != null) Action(Icons.Outlined.ContentCopy, "Copy") {
                clipboard.setText(AnnotatedString(copyText))
                android.widget.Toast.makeText(context, "Copied", android.widget.Toast.LENGTH_SHORT).show()
                onDismiss()
            }
            if (onInfo != null) Action(Icons.Outlined.Info, "Message info") { onDismiss(); onInfo() }
            else if (info != null) Action(Icons.Outlined.Info, "Message info") { showInfo = true }
            // 1.8: "Delete" when it can go for everyone too (the next step asks which); else "Delete for me".
            Action(Icons.Outlined.Delete, if (onDeleteForEveryone != null) "Delete" else "Delete for me", cs.error) { askDelete = true }
        }
    }
}

@Composable
private fun Action(icon: ImageVector?, label: String, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (icon != null) Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
        Text(label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = color)
    }
}
