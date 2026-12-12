package com.bitchat.android.ui.mosh

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.border
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.InviteLink
import com.bitchat.android.mosh.InviteRequest
import com.bitchat.android.mosh.MoshInvites
import com.bitchat.android.mosh.MoshRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun inviteText(url: String) =
    "Add me on MoshGrid so we can find each other at the gig, even with no signal: $url"

/**
 * My link for sharing, with my name. The whole invite is in the link, so it can't be lost on a server: the short links
 * of 1.6 to 1.8.0 were shared without knowing if our server had kept them, and looked expired to friends when it hadn't.
 */
private suspend fun myInviteUrl(context: Context, fresh: Boolean = false): Pair<String, String>? =
    myLinkOrToast(context, fresh)?.let { it.url() to it.name }

/** The message to send. Off the main thread. */
private suspend fun myInviteMessage(context: Context): String? =
    myInviteUrl(context)?.let { inviteText(it.first) }

/**
 * Opens the share sheet with my invite link and a picture of it as a code (setup's last step, Add a friend, My code).
 * The picture's QR holds the same link as the text. If the picture can't be made, only the text is sent.
 */
internal suspend fun shareMyInvite(context: Context, fresh: Boolean = false) {
    val (url, name) = myInviteUrl(context, fresh) ?: return
    val text = inviteText(url)
    val uri = runCatching {
        val bitmap = withContext(Dispatchers.Default) { com.bitchat.android.mosh.InvitePicture.render(name.ifBlank { "me" }, url) }
            ?: error("no picture")
        withContext(Dispatchers.IO) { com.bitchat.android.mosh.InvitePicture.writeToCache(context, bitmap) }
    }.onFailure { com.bitchat.android.mosh.MoshMonitor.failed("invite_picture_failed", it) }.getOrNull()
    val send = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, text)
    if (uri != null) {
        send.setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
        send.clipData = android.content.ClipData.newRawUri("Invite", uri)
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    } else send.setType("text/plain")
    context.startActivity(Intent.createChooser(send, "Send your invite").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Builds my link off the main thread (it needs the Keystore), then hands it over. */
private suspend fun myLinkOrToast(context: Context, fresh: Boolean = false): InviteLink? {
    val link = withContext(Dispatchers.IO) { runCatching { MoshInvites.myLink(context, fresh) }.onFailure { com.bitchat.android.mosh.MoshMonitor.failed("invite_link_failed", it) }.getOrNull() }
    if (link == null) Toast.makeText(context, "MoshGrid is still starting. Try again in a moment.", Toast.LENGTH_SHORT).show()
    return link
}

/** What the invite buttons do: share my link (+ a picture of it), text it to one contact, copy it, make a new one. */
internal class InviteActions(val share: () -> Unit, val textContact: () -> Unit, val renew: () -> Unit, val copy: () -> Unit = {})

/** What "Share MoshGrid" sends: where to get the app. Nothing about me, and nobody is added (1.8.1). */
internal const val SHARE_APP_TEXT =
    "MoshGrid helps friends find each other at gigs and festivals, even with no signal. Free for Android: https://moshgrid.vercel.app"

internal fun shareMoshGrid(context: Context) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, SHARE_APP_TEXT)
    runCatching { context.startActivity(Intent.createChooser(send, "Share MoshGrid").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { com.bitchat.android.mosh.MoshMonitor.failed("share_failed", it) }
}

/**
 * The invite buttons' actions, and the contact dialog they open. Contacts never leave the phone.
 * (Requests live on the People tab; "Stop old links" on What friends can see.)
 */
@Composable
internal fun rememberInviteActions(): InviteActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var contact by remember { mutableStateOf<Pair<String, String>?>(null) }
    val pickContact = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val uri = res.data?.data
        if (res.resultCode == Activity.RESULT_OK && uri != null) contact = readPhone(context, uri)
    }
    contact?.let { (name, number) -> ContactInviteDialog(name, number, scope) { contact = null } }
    var askNew by remember { mutableStateOf(false) }
    if (askNew) AlertDialog(
        onDismissRequest = { askNew = false },
        title = { Text("Make a new link?") },
        text = { Text("Links you already sent stop working. Your friends stay friends.") },
        confirmButton = { TextButton(onClick = { askNew = false; scope.launch { shareMyInvite(context, fresh = true) } }) { Text("Make and share") } },
        dismissButton = { TextButton(onClick = { askNew = false }) { Text("Cancel") } },
    )
    return remember(context, scope, pickContact) {
        InviteActions(
            share = { scope.launch { shareMyInvite(context) } },
            textContact = {
                runCatching { pickContact.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)) }
                    .onFailure { com.bitchat.android.mosh.MoshMonitor.failed("contact_pick_failed", it); Toast.makeText(context, "No contacts app found.", Toast.LENGTH_SHORT).show() }
            },
            renew = { askNew = true },
            copy = { scope.launch {
                val (url, _) = myInviteUrl(context) ?: return@launch
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                    .setPrimaryClip(android.content.ClipData.newPlainText("MoshGrid invite link", url))
                if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
            } },
        )
    }
}

/** Under the invite buttons: why invites can't work with Internet off, else how long the link lasts, and making a new one. */
@Composable
internal fun InviteLinkNote(internetOn: Boolean, onNewLink: () -> Unit) {
    if (!internetOn) Text("Invites need Internet on, for both of you.", fontSize = 13.sp, color = amberText())
    else Text("Your link works for at least 6 days and renews itself.",
        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    PillButton("Make a new link", primary = false, icon = Icons.Outlined.Refresh, onClick = onNewLink)
}

/**
 * "Not together yet?" card: share my invite link to any app, or pick one contact and text it to them.
 * Only the legacy VerificationSheet (bitchat UI) still shows it; MoshGrid's Add a friend has the buttons on My code.
 */
@Composable
fun InviteCard() {
    val invite = rememberInviteActions()
    AddCard(Icons.Outlined.Link, "Not together yet?", "They install MoshGrid, tap your link, you accept.") {
        PillButton("Send invite link", primary = true, icon = Icons.Outlined.Share, onClick = invite.share)
        PillButton("Text a contact", primary = false, icon = Icons.Outlined.Sms, onClick = invite.textContact)
        InviteLinkNote(MoshRuntime.prefs.internet, invite.renew)
    }
}

/** "Text a contact": the picked contact's number gets my invite by text message, WhatsApp or another app. */
@Composable
private fun ContactInviteDialog(name: String, number: String, scope: kotlinx.coroutines.CoroutineScope, onDone: () -> Unit) {
    // [scope] outlives the dialog: the send runs after the dialog is gone.
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Invite $name") },
        text = { Text("Your invite link goes in a message to $number. MoshGrid doesn't keep or send your contacts anywhere.") },
        confirmButton = {
            TextButton(onClick = {
                onDone()
                scope.launch {
                    val text = myInviteMessage(context) ?: return@launch
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number)))
                            .putExtra("sms_body", text))
                    }.onFailure { com.bitchat.android.mosh.MoshMonitor.failed("share_failed", it); Toast.makeText(context, "No messaging app found.", Toast.LENGTH_SHORT).show() }
                }
            }) { Text("Text message") }
        },
        dismissButton = {
            TextButton(onClick = {
                onDone()
                scope.launch {
                    val text = myInviteMessage(context) ?: return@launch
                    val digits = number.filter { it.isDigit() }
                    // WhatsApp's link needs the full international number; otherwise let the person choose the app.
                    val intent = if (number.trim().startsWith("+") && digits.length >= 8)
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits?text=" + Uri.encode(text)))
                    else Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Send your invite")
                    runCatching { context.startActivity(intent) }.onFailure {
                        com.bitchat.android.mosh.MoshMonitor.failed("share_failed", it)
                        Toast.makeText(context, "No app found to send it with.", Toast.LENGTH_SHORT).show()
                    }
                }
            }) { Text("WhatsApp or other") }
        },
    )
}

/** "Stop my old invite links now", on What friends can see. */
@Composable
fun StopOldLinksButton() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var askNew by remember { mutableStateOf(false) }
    Text("Stop my old invite links now", fontSize = 15.sp, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(MoshShapes.Pill).clickable(role = Role.Button) { askNew = true }.heightIn(min = 44.dp).padding(vertical = 12.dp))
    if (askNew) {
        AlertDialog(
            onDismissRequest = { askNew = false },
            title = { Text("Stop old links working?") },
            text = { Text("Links you already sent stop working. Use this if a link went somewhere it shouldn't. Friends you already have stay friends.") },
            confirmButton = {
                TextButton(onClick = {
                    askNew = false
                    scope.launch { if (myLinkOrToast(context, fresh = true) != null) Toast.makeText(context, "Old links no longer work.", Toast.LENGTH_SHORT).show() }
                }) { Text("Stop old links") }
            },
            dismissButton = { TextButton(onClick = { askNew = false }) { Text("Cancel") } },
        )
    }
}

/** A card on Add a friend: an icon, a title, one line, then its buttons. */
@Composable
internal fun AddCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, line: String, content: @Composable ColumnScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(MoshShapes.Card).background(cs.surface).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(cs.primary.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = cs.primary, modifier = Modifier.size(20.dp))
            }
            Text(title, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
        }
        Text(line, fontSize = 15.sp, color = cs.onSurfaceVariant)
        content()
    }
}

@Composable
internal fun PillButton(label: String, primary: Boolean, modifier: Modifier = Modifier.fillMaxWidth(),
                        icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(modifier.heightIn(min = 50.dp).clip(MoshShapes.Pill)
        .background(if (primary) cs.primary else Color.Transparent)
        .border(1.5.dp, if (primary) cs.primary else cs.outline, MoshShapes.Pill)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        val fg = if (primary) cs.onPrimary else cs.onSurface
        if (icon != null) Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
        Text(label, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = fg)
    }
}

@Composable
internal fun RequestRow(r: InviteRequest) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val view = androidx.compose.ui.platform.LocalView.current
    val cs = MaterialTheme.colorScheme
    val ago = agoShort(System.currentTimeMillis() - r.atMs)
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MoshAvatar(r.name, r.noiseKeyHex, 44.dp)
        Column(Modifier.weight(1f)) {
            Text(if (r.inPerson) "${r.name} added you" else "${r.name} wants to add you", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, maxLines = 2)
            Text((if (r.inPerson) "Scanned your code" else "Used your invite link") + " · $ago", fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1)
        }
        var confirm by remember(r.noiseKeyHex) { mutableStateOf(false) }
        val sameName = remember(r.name) { com.bitchat.android.mosh.MoshRuntime.friends.friends().any { it.displayName.equals(r.name, ignoreCase = true) } }
        val accept = { friendAddedHaptic(view); scope.launch {
            if (withContext(Dispatchers.IO) { MoshInvites.accept(context, r) })
                com.bitchat.android.mosh.JustAdded.mark(r.noiseKeyHex, r.name.takeUnless { it == com.bitchat.android.mosh.InviteBook.UNKNOWN_NAME } ?: "")
        }; Unit }
        if (confirm) {
            // Anyone nearby can claim "added you" over Bluetooth, and anyone can use any name; adding shares my location and Alerts.
            AlertDialog(onDismissRequest = { confirm = false },
                title = { Text(if (r.inPerson) "Add ${r.name} back?" else "Add ${r.name}?") },
                text = {
                    Text((if (sameName) "You already have a friend called ${r.name}. Check it's really them.\n\n" else "") +
                        (if (r.inPerson) "Only if you just showed ${r.name} your code. " else "") + "Friends see where you are and get your Alerts.\n\n" +
                        "Their key starts ${com.bitchat.android.mosh.shortKey(r.noiseKeyHex)}.")
                },
                confirmButton = { TextButton(onClick = { confirm = false; accept() }) { Text(if (r.inPerson) "Add back" else "Add") } },
                dismissButton = { TextButton(onClick = { confirm = false }) { Text("Not now") } })
        }
        // Icon-only decline, so Accept is the one clear action. Always left of it: no on the left, yes on the right.
        Box(Modifier.size(48.dp).clip(MoshShapes.Pill).border(1.5.dp, cs.outline, MoshShapes.Pill)
            .clickable(role = Role.Button, onClickLabel = "Decline ${r.name}") { MoshInvites.decline(context, r) }
            .semantics { contentDescription = "Decline ${r.name}" },
            contentAlignment = Alignment.Center) { Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(18.dp)) }
        Box(Modifier.heightIn(min = 48.dp).clip(MoshShapes.Pill).background(cs.primary)
            .clickable(role = Role.Button) { if (r.needsConfirm || sameName) confirm = true else accept() }
            .padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            Text(if (r.inPerson) "Add back" else "Accept", color = cs.onPrimary, fontWeight = FontWeight.ExtraBold)
        }
    }
}

internal fun agoShort(ms: Long): String = when {
    ms < 60_000 -> "just now"
    ms < 3_600_000 -> "${ms / 60_000} min ago"
    ms < 86_400_000 -> "${ms / 3_600_000} h ago"
    else -> "${ms / 86_400_000} d ago"
}

/** A short confirm buzz: a code was read. Follows the phone's touch-vibration setting. */
internal fun scanHaptic(view: android.view.View) {
    view.performHapticFeedback(if (android.os.Build.VERSION.SDK_INT >= 30) android.view.HapticFeedbackConstants.CONFIRM
        else android.view.HapticFeedbackConstants.VIRTUAL_KEY)
}

/** A double tick: a friend was added. */
internal fun friendAddedHaptic(view: android.view.View) {
    scanHaptic(view)
    view.postDelayed({ scanHaptic(view) }, 120)
}

/** The tapped contact's name and number, read through the picker's one-off grant (no contacts permission). */
private fun readPhone(context: Context, uri: Uri): Pair<String, String>? = runCatching {
    context.contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
        ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { c ->
        if (!c.moveToFirst()) null else (c.getString(0) ?: "them") to (c.getString(1) ?: return@use null)
    }
}.getOrNull()

/**
 * "Paste invite": reads the clipboard once, only on this tap (never silently), for a friend's invite
 * copied on the invite page before installing MoshGrid.
 */
fun pasteInvite(context: Context) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
    val text = runCatching { cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString() }.getOrNull()
    if (text.isNullOrBlank() || !MoshInvites.open(context, text, fromClipboard = true)) {
        Toast.makeText(context, "That's not a MoshGrid invite link. Copy the whole link your friend sent, then try again.",
            Toast.LENGTH_LONG).show()
    }
}

/** Sends my request to whoever's invite is open, and says how it went. */
internal suspend fun sendOpenedInvite(context: Context, l: InviteLink): MoshInvites.SendResult {
    val r = withContext(Dispatchers.IO) { MoshInvites.sendRequest(context, l) }
    if (r == MoshInvites.SendResult.Sent) com.bitchat.android.mosh.JustAdded.mark(l.noiseKeyHex, l.name)
    Toast.makeText(context, when (r) {
        MoshInvites.SendResult.Sent -> "Request sent. ${l.name} shows as waiting until they accept."
        MoshInvites.SendResult.AlreadyFriends -> "You're already friends."
        MoshInvites.SendResult.Mine -> "That's your own invite link."
        MoshInvites.SendResult.Expired -> "This invite has expired. Ask ${l.name} to share their link again."
        MoshInvites.SendResult.NotReady -> "Couldn't send yet. Check your connection and try again."
    }, Toast.LENGTH_LONG).show()
    if (r != MoshInvites.SendResult.NotReady) MoshInvites.dismissOpened()
    return r
}

/** Shown after tapping someone's invite link: confirm, then the request goes to them. */
@Composable
fun OpenedInviteDialog() {
    val link by MoshInvites.opened.collectAsState()
    val l = link ?: return
    val pasted = MoshInvites.openedFromClipboard
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val expired = l.expiresAtSec * 1000 < System.currentTimeMillis()
    AlertDialog(
        onDismissRequest = { MoshInvites.dismissOpened() },
        title = { Text(if (expired) "This invite has expired" else if (pasted) "Invite from your clipboard: add ${l.name}?" else "Add ${l.name}?") },
        text = {
            Text(when {
                expired -> "Ask ${l.name} to share their link again. Their MoshGrid makes a new one."
                !MoshRuntime.prefs.internet -> "Invites travel over the internet. Turn Internet on in Network, then open the link again."
                else -> "${l.name} gets your request. Once they accept, you're friends: you can find each other and get each other's Alerts."
            } + if (pasted && !expired) "\n\n${l.name}'s key starts ${com.bitchat.android.mosh.shortKey(l.noiseKeyHex)}. " +
                "If you weren't expecting an invite from ${l.name}, check it with them first." else "")
        },
        confirmButton = {
            if (!expired && MoshRuntime.prefs.internet) TextButton(onClick = {
                scope.launch { sendOpenedInvite(context, l) }
            }) { Text("Send request") }
        },
        dismissButton = { TextButton(onClick = { MoshInvites.dismissOpened() }) { Text(if (expired) "OK" else "Cancel") } },
    )
}

/**
 * Under a chat with someone who isn't a full friend: their request to answer (as Signal does for a
 * stranger's first message), or what is still missing.
 */
@Composable
fun FriendshipBar(friend: com.bitchat.android.mosh.Friend?, noiseKeyHex: String?) {
    val requests by MoshInvites.requests.collectAsState()
    val request = noiseKeyHex?.lowercase()?.let { k -> requests.firstOrNull { it.noiseKeyHex == k } }
    val cs = MaterialTheme.colorScheme
    when {
        friend?.status == com.bitchat.android.mosh.FriendStatus.FRIEND -> Unit
        request != null -> Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) { RequestRow(request) }
        friend != null -> Text("Waiting for ${friend.displayName} to add you back. Until then they can't see your location or get your Alerts.",
            fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
        else -> Text("Not a friend. Scan each other's codes to be friends.",
            fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
    }
}
