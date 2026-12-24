package com.bitchat.android.ui.mosh

import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Edit
import com.bitchat.android.ui.swipeToReply
import kotlinx.coroutines.launch

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import com.bitchat.android.mosh.DayLabels
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.Friend
import com.bitchat.android.mosh.FriendStatus
import com.bitchat.android.mosh.Group
import com.bitchat.android.mosh.GroupDelivery
import com.bitchat.android.mosh.GroupMember
import com.bitchat.android.mosh.GroupMessage
import com.bitchat.android.mosh.MoshCodec
import com.bitchat.android.mosh.MoshGroups
import com.bitchat.android.mosh.MoshRuntime
import com.bitchat.android.mosh.StoredGroupMessage
import com.bitchat.android.mosh.overallDelivery
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun hhmm(ms: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

/** Header used by the group pages: back arrow, then whatever goes in the middle. */
@Composable
private fun GroupTopBar(onBack: () -> Unit, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
        }
        content()
    }
}

/** Friends who scanned us back: the only people who can be put in a group. */
private fun pickableFriends(): List<Friend> = MoshRuntime.friends.friends().filter { it.status == FriendStatus.FRIEND }

/** A friend you can tick, used when making a group and when adding people to one. */
@Composable
private fun PickRow(f: Friend, picked: Boolean, enabled: Boolean, onToggle: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(value = picked, enabled = enabled, role = Role.Checkbox, onValueChange = onToggle)
        .padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        MoshAvatar(f.displayName, f.peerID, 44.dp)
        Text(f.displayName, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
        Checkbox(checked = picked, onCheckedChange = null, enabled = enabled)
    }
}

/** Big acid pill at the bottom of a page. */
@Composable
private fun BottomAction(label: String, enabled: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.navigationBarsPadding().padding(16.dp).fillMaxWidth().height(56.dp).clip(MoshShapes.Pill)
        .background(if (enabled) cs.primary else cs.surface).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Text(label, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = if (enabled) cs.onPrimary else cs.onSurfaceVariant)
    }
}

@Composable
private fun NameField(value: String, placeholder: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
                      example: String = "e.g. Camp crew") {
    val cs = MaterialTheme.colorScheme
    Box(modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(16.dp)).background(cs.surface).padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart) {
        if (value.isEmpty()) Text("$placeholder, $example", color = cs.onSurfaceVariant, fontSize = 17.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        BasicTextField(value, { v -> if (v.toByteArray().size <= 32) onChange(v) }, singleLine = true,
            textStyle = TextStyle(color = cs.onSurface, fontSize = 17.sp), cursorBrush = SolidColor(cs.primary),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder })
    }
}

/** Make a group (board NewGroup): tick friends, no name field; the name is made from them and changed with Rename (R6). */
@Composable
fun NewGroupScreen(myName: String, onBack: () -> Unit, onAddFriend: () -> Unit, onCreated: (String) -> Unit) {
    val friends = remember { pickableFriends() }
    var picked by remember { mutableStateOf(setOf<String>()) }
    var error by remember { mutableStateOf<String?>(null) }
    val max = MoshCodec.MAX_GROUP_MEMBERS - 1
    androidx.activity.compose.BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        GroupTopBar(onBack) { Text("New group", fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        if (friends.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Add friends first", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                Text("A group is made of friends who added you back.", fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                PillButton("Add a friend", primary = true, icon = Icons.Outlined.PersonAdd, onClick = onAddFriend)
            }
            return@Column
        }
        LazyColumn(Modifier.weight(1f)) {
            item {
                Text("Who's in it?", fontSize = 17.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp))
            }
            items(friends, key = { it.peerID }) { f ->
                val on = f.peerID in picked
                PickRow(f, on, enabled = on || picked.size < max) { picked = if (it) picked + f.peerID else picked - f.peerID }
            }
            error?.let { item { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(20.dp)) } }
        }
        BottomAction(if (picked.isEmpty()) "Make group" else "Make group with ${picked.size}", enabled = picked.isNotEmpty()) {
            val chosen = friends.filter { it.peerID in picked }
            val name = com.bitchat.android.mosh.GroupNames.fromMembers(chosen.map { it.displayName })
            val id = runCatching { MoshGroups.create(name, myName, chosen) }
                .onFailure { com.bitchat.android.mosh.MoshMonitor.failed("group_create_failed", it) }.getOrNull()
            if (id != null) onCreated(id) else error = "Couldn't make the group yet. Try again in a moment."
        }
    }
}

/** A group's chat. Your messages show WhatsApp-style ticks; tap one to see who has it and who read it. */
@Composable
fun GroupThreadScreen(groupId: String, onBack: () -> Unit, onInfo: () -> Unit, onCompass: () -> Unit = {}, onAddPeople: () -> Unit = onInfo) {
    val groups by MoshGroups.store.groups.collectAsState()
    val g = groups.firstOrNull { it.id == groupId }
    DisposableEffect(groupId) {
        MoshGroups.setOpen(groupId)
        onDispose { MoshGroups.setOpen(null) }
    }
    // New messages that land while the chat is open are read straight away.
    LaunchedEffect(g?.messages?.size) { if (g != null) MoshGroups.setOpen(groupId) }
    androidx.activity.compose.BackHandler(onBack = onBack)
    if (g == null) { LaunchedEffect(Unit) { onBack() }; return }
    val me = MoshGroups.myKeyHex()
    val cs = MaterialTheme.colorScheme
    val context = androidx.compose.ui.platform.LocalContext.current
    var info by remember { mutableStateOf<StoredGroupMessage?>(null) }
    // 1.8: the unsent text is kept when you leave the chat (as in 1:1 chats).
    val drafts = remember { com.bitchat.android.services.ConversationListPreferences.getInstance(context) }
    val draftKey = com.bitchat.android.mosh.GroupDraft.key(groupId)
    var menu by remember { mutableStateOf(false) }
    // Long-press on a message: its menu (1.8.1: beside the message), then who has it or the delete question.
    val messageMenu = remember(groupId) { com.bitchat.android.ui.MessageMenuState() }
    var deleteFor by remember(groupId) { mutableStateOf<StoredGroupMessage?>(null) }
    // The quote line that goes on the wire, and what the reply bar shows ("You" for my own message).
    var replyTo by remember(groupId) { mutableStateOf<Pair<String, String>?>(null) }
    fun hold(m: StoredGroupMessage) {
        // 1.8: a message deleted for everyone can only be deleted from this phone.
        val gone = m.kind == GroupMessage.DELETED
        val mine = m.fromKeyHex == me
        messageMenu.open = com.bitchat.android.ui.MessageMenuState.Open(m.fromKeyHex + m.id, mine, com.bitchat.android.ui.messageEntries(context,
            onTryAgain = null,
            onReply = if (gone) null else ({ replyTo = groupReplyLine(g, m) to groupReplyShown(g, m, me) }),
            copyText = if (gone) null else com.bitchat.android.mosh.ReplyQuote.parse(m.text)?.body ?: m.text,
            onInfo = if (mine && !gone) ({ info = m }) else null,
            onDelete = { deleteFor = m }))
    }
    deleteFor?.let { m ->
        com.bitchat.android.ui.DeleteMessageDialog(com.bitchat.android.mosh.DeletedMessage.groupConfirmBody(g.roster.name),
            onEveryone = if (m.fromKeyHex == me && m.kind == GroupMessage.TEXT && !g.closed) ({ MoshGroups.deleteForEveryone(groupId, m.id) }) else null,
            onMe = { MoshGroups.store.deleteMessage(groupId, m.fromKeyHex, m.id) }, onDismiss = { deleteFor = null },
            everyoneLabel = "Delete for everyone")
    }
    var confirm by remember { mutableStateOf<String?>(null) } // "clear" or "leave"
    val list = rememberLazyListState()
    // 1.8: deletes for everyone are kept with the messages but never shown themselves.
    val shown = remember(g.messages) { g.messages.filter { it.kind != GroupMessage.DELETE } }
    // Replies: each quote resolved against a real earlier message in this group (a typed "↩ name:" gets no box).
    val quotes = remember(g.messages) { groupQuotes(g, me) }
    val jumpScope = androidx.compose.runtime.rememberCoroutineScope()
    val jumpTo: (String) -> Unit = { key ->
        val i = shown.indexOfFirst { it.fromKeyHex + it.id == key }
        if (i >= 0) jumpScope.launch { list.animateScrollToItem(i) }
    }
    // 1.8: follow new messages only while at the end (or after I send); reading older ones isn't interrupted, and a
    // button jumps back with the count of new messages below.
    val atEnd by remember { androidx.compose.runtime.derivedStateOf {
        com.bitchat.android.mosh.JumpToLatest.atEnd(list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1, list.layoutInfo.totalItemsCount)
    } }
    var follow by remember(groupId) { mutableStateOf(true) }
    var jumpAnchor by remember(groupId) { mutableStateOf<String?>(null) }
    LaunchedEffect(atEnd) { follow = atEnd; jumpAnchor = if (atEnd) null else shown.lastOrNull()?.let { it.fromKeyHex + it.id } }
    var opened by remember(groupId) { mutableStateOf(false) }
    LaunchedEffect(shown.size) {
        if (shown.isEmpty()) return@LaunchedEffect
        // Opening the chat lands on the latest at once (no long animated scroll through the history).
        if (!opened) { list.scrollToItem(shown.size - 1); opened = true }
        else if (follow || shown.last().fromKeyHex == me) list.animateScrollToItem(shown.size - 1)
    }
    val newBelow = remember(shown, jumpAnchor) {
        com.bitchat.android.mosh.JumpToLatest.newBelow(shown.map { (it.fromKeyHex + it.id) to (it.fromKeyHex == me) }, jumpAnchor)
    }

    Column(Modifier.fillMaxSize().background(cs.background).imePadding()) {
        GroupTopBar(onBack) {
            Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Group info", onClick = onInfo).padding(4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GroupAvatar(g.roster.name, g.id, 40.dp)
                Column(Modifier.weight(1f)) {
                    Text(g.roster.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(memberLine(g, me), fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            // Board GroupChat: Find, then More. Ringing the group is on its Find page ("Ring all", board RingGroup).
            if (!g.closed) TextButton(onClick = onCompass, modifier = Modifier.heightIn(min = 48.dp)
                .semantics { contentDescription = "Find people in this group" }) {
                Text("Find", color = cs.primary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More options")
                }
                MoshMenu(menu, { menu = false }, listOfNotNull(
                    MenuEntry("Group info", Icons.Outlined.Info, onClick = onInfo),
                    if (!g.closed && g.roster.creatorKeyHex == me) MenuEntry("Add people", Icons.Outlined.GroupAdd, onClick = onAddPeople) else null,
                    if (g.muted) MenuEntry("Unmute notifications", Icons.Outlined.Notifications) { MoshGroups.store.setMuted(groupId, false) }
                    else MenuEntry("Mute notifications", Icons.Outlined.NotificationsOff) { MoshGroups.store.setMuted(groupId, true) },
                ) + null + listOfNotNull(
                    MenuEntry("Clear chat", Icons.Outlined.CleaningServices) { confirm = "clear" },
                    // 1.9 (R1): every chat shows on Chats, so Delete chat is only for a group I left (it goes from this phone).
                    if (g.closed) MenuEntry("Delete chat", Icons.Outlined.Delete, danger = true) { confirm = "delete" } else null,
                    if (!g.closed) MenuEntry("Leave group", Icons.AutoMirrored.Outlined.Logout, danger = true) { confirm = "leave" } else null,
                ))
            }
        }
        if (g.muted) Text("Notifications are muted for this group. Calls for help still ring.", fontSize = 13.sp,
            color = cs.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp))
        GroupRingStatus(groupId)
        Box(Modifier.weight(1f).fillMaxWidth()) {
        androidx.compose.runtime.CompositionLocalProvider(com.bitchat.android.ui.LocalMessageMenu provides messageMenu) {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (shown.isEmpty()) item {
                Text(if (g.roster.creatorKeyHex == me) "You made this group. Say hi.\nGroups are text only for now." else "No messages here. Say hi.\nGroups are text only for now.",
                    color = cs.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 40.dp))
            }
            itemsIndexed(shown, key = { _, it -> it.fromKeyHex + it.id }) { i, m ->
                val name = g.roster.members.firstOrNull { it.noiseKeyHex == m.fromKeyHex }?.name ?: "Someone"
                if (startsNewDay(shown.getOrNull(i - 1)?.sentAtMs, m.sentAtMs)) DayPill(DayLabels.label(m.sentAtMs))
                com.bitchat.android.ui.MessageMenuAnchor(m.fromKeyHex + m.id, m.kind) { when {
                    m.kind == GroupMessage.LEFT -> Text("$name left", fontSize = 13.sp, color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                    m.kind == GroupMessage.DELETED -> DeletedBubble(m, if (m.fromKeyHex == me) null else name to avatarColor(m.fromKeyHex),
                        mine = m.fromKeyHex == me, g = g, onLong = { hold(m) })
                    // 1.8: like 1:1, a tap on my message opens nothing; the line under it says if it's still on its
                    // way, and who has it is in long-press > Message info.
                    m.fromKeyHex == me -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                        Bubble(m, null, mine = true, onLong = { hold(m) },
                            quote = quotes[m.fromKeyHex + m.id], onJump = jumpTo, onReply = { replyTo = groupReplyLine(g, m) to groupReplyShown(g, m, me) },
                            onTap = null)
                        if (m.kind == GroupMessage.TEXT && !g.closed) GroupStatusLine(g, m) { info = m }
                    }
                    else -> Bubble(m, name to avatarColor(m.fromKeyHex), mine = false, onLong = { hold(m) },
                        quote = quotes[m.fromKeyHex + m.id], onJump = jumpTo, onReply = { replyTo = groupReplyLine(g, m) to groupReplyShown(g, m, me) }, onTap = null)
                } }
            }
        }
        }
        FloatingDayPill(list, topAtMs = { list.layoutInfo.visibleItemsInfo.minOfOrNull { it.index }?.let { shown.getOrNull(it)?.sentAtMs } },
            modifier = Modifier.align(Alignment.TopCenter))
        JumpToLatestButton(!atEnd && shown.isNotEmpty(), newBelow,
            onClick = { jumpScope.launch { list.animateScrollToItem(shown.size - 1) } },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 12.dp))
        }
        if (g.closed) {
            Text("You're not in this group any more.", color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(20.dp))
        } else {
            // Replying: the quoted message above the box, with Cancel (as in private chats).
            replyTo?.let { (_, shown) ->
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp)
                    .background(cs.surfaceVariant, RoundedCornerShape(14.dp))
                    .padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(shown, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    IconButton(onClick = { replyTo = null }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Cancel reply")
                    }
                }
            }
            GroupComposer(draftKey, remember(draftKey) { drafts.draftFor(draftKey).orEmpty() }, quote = replyTo?.first,
                saveDraft = { drafts.setDraft(draftKey, it) }, send = { MoshGroups.sendText(groupId, it) }, onSent = { replyTo = null })
        }
    }
    info?.let { m -> ReceiptSheet(g, g.messages.firstOrNull { it.id == m.id && it.fromKeyHex == m.fromKeyHex } ?: m) { info = null } }
    confirm?.let { what ->
        val kind = if (g.closed) com.bitchat.android.mosh.ChatRemovalCopy.Kind.LEFT_GROUP else com.bitchat.android.mosh.ChatRemovalCopy.Kind.GROUP
        val (title, body, ok) = when (what) {
            "clear" -> com.bitchat.android.mosh.ChatRemovalCopy.of(com.bitchat.android.mosh.ChatRemoval.CLEAR, g.roster.name, kind)
            "delete" -> com.bitchat.android.mosh.ChatRemovalCopy.of(com.bitchat.android.mosh.ChatRemoval.DELETE, g.roster.name, kind)
            else -> Triple("Leave ${g.roster.name}?", "You stop getting its messages and can't send to it. The others are told you left.", "Leave group")
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(title) }, text = { Text(body) },
            confirmButton = {
                TextButton(onClick = {
                    when (what) {
                        "clear" -> {
                            MoshGroups.clearChat(groupId)
                            com.bitchat.android.services.ConversationListPreferences.getInstance(context)
                                .showChat(com.bitchat.android.mosh.HiddenChats.groupKey(groupId))
                        }
                        // Out of the group: it goes from this phone.
                        "delete" -> { MoshGroups.store.delete(groupId); onBack() }
                        else -> MoshGroups.leave(groupId)
                    }
                    confirm = null
                }) { Text(ok, color = cs.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}

/** A reply's quote line: the real sender name (other phones resolve it themselves) and the shared snippet. */
/** What the reply bar shows: "↩ You: …" for my own message, else the sender's name. */
private fun groupReplyShown(g: Group, m: StoredGroupMessage, me: String?): String =
    if (m.fromKeyHex == me) "↩ You: " + com.bitchat.android.mosh.ReplyQuote.snippetOf(m.text) else groupReplyLine(g, m)

private fun groupReplyLine(g: Group, m: StoredGroupMessage): String {
    val name = g.roster.members.firstOrNull { it.noiseKeyHex == m.fromKeyHex }?.name ?: "Someone"
    return "↩ $name: " + com.bitchat.android.mosh.ReplyQuote.snippetOf(m.text)
}

/** Quotes in this group's messages, by fromKeyHex + id, resolved against real earlier messages. */
internal fun groupQuotes(g: Group, me: String?): Map<String, com.bitchat.android.ui.QuoteView> {
    val out = HashMap<String, com.bitchat.android.ui.QuoteView>()
    val index = com.bitchat.android.mosh.ReplyQuote.Index()
    val byKey = HashMap<String, StoredGroupMessage>()
    // After a delete for everyone the quoted text is gone: an unmatched quote with a deleted message
    // before it shows "Deleted message" (the newest such message), never the snippet it carries.
    var lastDeleted: StoredGroupMessage? = null
    for (m in g.messages) {
        val key = m.fromKeyHex + m.id
        if (m.kind == GroupMessage.TEXT) {
            com.bitchat.android.mosh.ReplyQuote.parse(m.text)?.let { p ->
                val found = index.resolve(p)?.first?.let(byKey::getValue)
                val t = found ?: lastDeleted
                if (t != null) {
                    val who = if (t.fromKeyHex == me) "You" else g.roster.members.firstOrNull { it.noiseKeyHex == t.fromKeyHex }?.name ?: "Someone"
                    val snippet = if (found == null) com.bitchat.android.ui.DELETED_QUOTE else com.bitchat.android.mosh.ReplyQuote.snippetOf(t.text)
                    out[key] = com.bitchat.android.ui.QuoteView(who, snippet, t.fromKeyHex + t.id, p.body)
                }
            }
            index.add(key, m.text)
            byKey[key] = m
        }
        if (m.kind == GroupMessage.DELETED) lastDeleted = m
    }
    return out
}

private fun memberLine(g: Group, me: String?): String =
    com.bitchat.android.mosh.GroupLines.header(g.roster.members.filter { it.noiseKeyHex != me && it.noiseKeyHex !in g.left }.map { it.name })

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Bubble(m: StoredGroupMessage, from: Pair<String, Color>?, mine: Boolean, onLong: () -> Unit,
                   quote: com.bitchat.android.ui.QuoteView? = null, onJump: ((String) -> Unit)? = null, onReply: (() -> Unit)? = null,
                   onTap: (() -> Unit)?) {
    val view = androidx.compose.ui.platform.LocalView.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val palette = com.bitchat.android.ui.theme.LocalBitchatPalette.current
    // My name in this app, so @mentions of me stand out in groups too.
    val myName = remember { com.bitchat.android.mosh.MoshInvites.myName(context) }
    val cs = MaterialTheme.colorScheme
    val bg = com.bitchat.android.ui.theme.BubbleColors.of(cs, mine)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom) {
        if (from != null) {
            MoshAvatar(from.first, m.fromKeyHex, 30.dp)
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.swipeToReply(m.fromKeyHex + m.id, onReply).widthIn(max = 280.dp).width(androidx.compose.foundation.layout.IntrinsicSize.Max)
            .clip(RoundedCornerShape(18.dp)).background(bg)
            .combinedClickable(onClickLabel = if (onTap != null) "Who has it" else null, onLongClickLabel = "Message actions",
                onClick = { onTap?.invoke() }, onLongClick = { view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); onLong() })
            .padding(horizontal = 14.dp, vertical = 8.dp)) {
            // Avatar colours are bright (made for dark mode): on a light bubble, darken the name so it reads.
            if (from != null) Text(from.first, color = readableOn(bg, from.second), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            if (quote != null) {
                androidx.compose.runtime.CompositionLocalProvider(com.bitchat.android.ui.LocalJumpTo provides onJump) {
                    com.bitchat.android.ui.QuoteBox(quote, if (quote.name == "You") cs.primary else cs.secondary,
                        Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp),
                        onLongPress = { view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); onLong() })
                }
            }
            // Same drawing as private chats: formatting, links you can tap, @names. Taps and long-press still work.
            val body = remember(m.text, quote, cs.onSurface, cs.secondary) {
                com.bitchat.android.ui.formatTextMessageBody(
                    com.bitchat.android.model.BitchatMessage(sender = from?.first ?: "", content = quote?.body ?: m.text,
                        timestamp = java.util.Date(m.sentAtMs)),
                    currentUserNickname = myName, palette = palette, contentColor = cs.onSurface, linkColor = cs.secondary,
                    includeTimestamp = false)
            }
            com.bitchat.android.core.ui.component.text.AnnotatedClickableText(
                text = body, annotationTags = listOf("url_click", "geohash_click"),
                onAnnotationClick = { tag, item -> when (tag) {
                    "url_click" -> com.bitchat.android.ui.openMessageUrl(context, item)
                    "geohash_click" -> { com.bitchat.android.ui.navigateToGeohash(context, item); true }
                    else -> false } },
                onLongPress = { view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); onLong() },
                onPlainTap = onTap,
                style = androidx.compose.ui.text.TextStyle(fontSize = 16.sp),
            )
            Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(hhmm(m.sentAtMs), fontSize = 11.sp, color = com.bitchat.android.ui.theme.BubbleColors.time(cs))
                if (mine) Ticks(overallDelivery(m.status))
            }
        }
    }
}

/**
 * 1.8: the line under my group message (as in 1:1): grey "Not delivered yet · still trying" after 90 s while a
 * member doesn't have it, red "Not sent · Tap to try again" once the 12 h of retries ended and nobody has it.
 * Re-checked every few seconds, since time passes without the message changing.
 */
@Composable
private fun GroupStatusLine(g: Group, m: StoredGroupMessage, onInfo: () -> Unit) {
    var nowMs by remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    var tries by remember(m.id) { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(m.id, tries) {
        while (true) { nowMs = System.currentTimeMillis(); kotlinx.coroutines.delay(5_000) }
    }
    val line = com.bitchat.android.mosh.groupStatusLine(m.status, g.left, MoshGroups.triedFrom(g.id, m), nowMs)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    when (line) {
        // Board GroupUnsent: "Not sent", then Try again.
        com.bitchat.android.mosh.StatusLine.NOT_SENT -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Not sent", fontSize = 12.sp, color = cs.error)
            Text("Try again", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = cs.primary,
                modifier = Modifier.heightIn(min = 48.dp).clickable(role = androidx.compose.ui.semantics.Role.Button) {
                    scope.launch(kotlinx.coroutines.Dispatchers.IO) { MoshGroups.tryAgain(g.id, m.id) }
                    tries++
                }.padding(horizontal = 6.dp, vertical = 14.dp))
        }
        com.bitchat.android.mosh.StatusLine.STILL_TRYING -> Text(com.bitchat.android.mosh.statusLineText(line) ?: return, fontSize = 12.sp,
            color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp, end = 4.dp).padding(vertical = 4.dp))
        // Board GroupChat: "Read by 2" under my message; tapping it shows who has it (board MessageInfo).
        else -> {
            val read = com.bitchat.android.mosh.GroupLines.readBy(m.status.filterKeys { it !in g.left }.values) ?: return
            Text(read, fontSize = 12.sp, color = cs.onSurfaceVariant,
                modifier = Modifier.heightIn(min = 48.dp).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onInfo)
                    .padding(horizontal = 4.dp, vertical = 14.dp))
        }
    }
}

/**
 * 1.8: a group message deleted for everyone: grey italic, no text. Under mine, where its delete is:
 * "Waiting for 2 of 5" until every member's phone has it, then "Deleted for everyone".
 */
@Composable
private fun DeletedBubble(m: StoredGroupMessage, from: Pair<String, Color>?, mine: Boolean, g: Group, onLong: () -> Unit) {
    val view = androidx.compose.ui.platform.LocalView.current
    val cs = MaterialTheme.colorScheme
    val status = if (mine) MoshGroups.store.deleteProgress(g.id, m.id)?.let { (acked, total) ->
        com.bitchat.android.mosh.DeletedMessage.groupStatusLine(acked, total) } else null
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom) {
        if (from != null) {
            MoshAvatar(from.first, m.fromKeyHex, 30.dp)
            Spacer(Modifier.width(8.dp))
        }
        Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            Column(Modifier.widthIn(max = 280.dp).clip(RoundedCornerShape(18.dp)).background(com.bitchat.android.ui.theme.BubbleColors.of(cs, mine))
                .combinedClickable(onLongClickLabel = "Message actions", onClick = {},
                    onLongClick = { view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); onLong() })
                .padding(horizontal = 14.dp, vertical = 8.dp)) {
                if (from != null) Text(from.first, color = readableOn(com.bitchat.android.ui.theme.BubbleColors.of(cs, mine), from.second),
                    fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.Block, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(16.dp))
                    Text(com.bitchat.android.mosh.DeletedMessage.text(mine), fontSize = 16.sp, color = cs.onSurfaceVariant,
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
                    Text(hhmm(m.sentAtMs), fontSize = 11.sp, color = com.bitchat.android.ui.theme.BubbleColors.time(cs))
                }
            }
            status?.let { Text(it, fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp, end = 4.dp)) }
        }
    }
}

@Composable
private fun Ticks(d: GroupDelivery, size: Int = 16) {
    val cs = MaterialTheme.colorScheme
    val (icon, tint, label) = when (d) {
        GroupDelivery.WAITING -> Triple(Icons.Filled.Schedule, cs.onSurfaceVariant, "Waiting to send")
        GroupDelivery.SENT -> Triple(Icons.Filled.Done, cs.onSurfaceVariant, "Sent")
        GroupDelivery.DELIVERED -> Triple(Icons.Filled.DoneAll, cs.onSurfaceVariant, "Delivered to everyone")
        GroupDelivery.READ -> Triple(Icons.Filled.DoneAll, cs.primary, "Read by everyone")
    }
    Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(size.dp))
}

/** Board MessageInfo, "Who has it": one row per member with where my message is on their phone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReceiptSheet(g: Group, m: StoredGroupMessage, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    com.bitchat.android.core.ui.component.sheet.BitchatBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp).padding(top = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Who has it", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(m.text, fontSize = 15.sp, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 8.dp))
            m.status.entries.sortedWith(compareByDescending<Map.Entry<String, com.bitchat.android.mosh.MemberStatus>> { it.value.state }.thenBy { it.value.atMs })
                .forEach { (key, st) ->
                    val member = g.roster.members.firstOrNull { it.noiseKeyHex == key }
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MoshAvatar(member?.name ?: "?", key, 36.dp)
                        Column(Modifier.weight(1f)) {
                            Text(member?.name ?: "Someone", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text(com.bitchat.android.mosh.GroupLines.whoHasIt(st.state, hhmm(st.atMs), key in g.left), fontSize = 14.sp, color = cs.onSurfaceVariant)
                        }
                        if (key !in g.left) Ticks(st.state, 18)
                    }
                }
        }
    }
}

/** Group info: members (with Find for friends), and for the creator renaming and adding or removing people. */
@Composable
fun GroupInfoScreen(groupId: String, onBack: () -> Unit, onDeleted: () -> Unit, onProfile: (String) -> Unit, startAdding: Boolean = false) {
    val groups by MoshGroups.store.groups.collectAsState()
    val g = groups.firstOrNull { it.id == groupId } ?: run { LaunchedEffect(Unit) { onDeleted() }; return }
    val me = MoshGroups.myKeyHex()
    val cs = MaterialTheme.colorScheme
    val isCreator = g.roster.creatorKeyHex == me && !g.closed
    val friends = remember { MoshRuntime.friends.friends() }
    val places by MoshRuntime.store.locations.collectAsState()
    val here by MoshRuntime.myLocation.collectAsState()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); now = System.currentTimeMillis() } }
    var renaming by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(startAdding) }
    var removing by remember { mutableStateOf<GroupMember?>(null) }
    var leaving by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(onBack = onBack)

    if (adding) {
        val inIt = g.roster.members.map { it.noiseKeyHex }.toSet()
        val choices = pickableFriends().filter { it.noiseKeyHex !in inIt }
        var picked by remember { mutableStateOf(setOf<String>()) }
        val room = MoshCodec.MAX_GROUP_MEMBERS - g.roster.members.size
        androidx.activity.compose.BackHandler { adding = false }
        Column(Modifier.fillMaxSize().background(cs.background)) {
            GroupTopBar({ adding = false }) { Text("Add people", fontSize = 20.sp, fontWeight = FontWeight.Bold) }
            LazyColumn(Modifier.weight(1f)) {
                item {
                    Text(if (choices.isEmpty()) "Everyone you can add is already in the group." else "Room for $room more.",
                        fontSize = 14.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                }
                items(choices, key = { it.peerID }) { f ->
                    val on = f.peerID in picked
                    PickRow(f, on, enabled = on || picked.size < room) { picked = if (it) picked + f.peerID else picked - f.peerID }
                }
            }
            BottomAction("Add", enabled = picked.isNotEmpty()) {
                MoshGroups.edit(groupId, g.roster.name, g.roster.members, choices.filter { it.peerID in picked })
                adding = false
            }
        }
        return
    }

    // Someone in the group who isn't my friend (board GroupStranger). "Ask to be friends" is 1.9.1 (owner's answer 5).
    var stranger by remember { mutableStateOf<GroupMember?>(null) }
    val heard by MoshRuntime.store.lastHeardMs.collectAsState()
    Column(Modifier.fillMaxSize().background(cs.background)) {
        GroupTopBar(onBack) { Text("Group info", fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    GroupAvatar(g.roster.name, g.id, 88.dp)
                    Text(g.roster.name, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
                    val acts = com.bitchat.android.mosh.GroupInfoActions.of(g.roster.creatorKeyHex == me, g.closed, g.roster.members.size)
                    if (acts.isNotEmpty()) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        acts.forEach { act -> when (act) {
                            com.bitchat.android.mosh.GroupInfoActions.Act.RENAME ->
                                PillButton("Rename", primary = false, modifier = Modifier.weight(1f), icon = Icons.Outlined.Edit) { renaming = true }
                            com.bitchat.android.mosh.GroupInfoActions.Act.ADD_PEOPLE ->
                                PillButton("Add people", primary = false, modifier = Modifier.weight(1f), icon = Icons.Outlined.PersonAdd) { adding = true }
                            com.bitchat.android.mosh.GroupInfoActions.Act.MUTE ->
                                PillButton(if (g.muted) "Unmute" else "Mute", primary = false, modifier = Modifier.weight(1f),
                                    icon = if (g.muted) Icons.Outlined.Notifications else Icons.Outlined.NotificationsOff) { MoshGroups.store.setMuted(groupId, !g.muted) }
                        } }
                    }
                }
            }
            item {
                Text("${g.roster.members.size} people", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            items(g.roster.members.sortedBy { it.noiseKeyHex != me }, key = { it.noiseKeyHex }) { m ->
                val friend = friends.firstOrNull { it.noiseKeyHex == m.noiseKeyHex }
                val mutual = friend != null && friend.status == FriendStatus.FRIEND
                val at = friend?.let { places[it.peerID] }?.takeIf { mutual && now - it.takenAtMs < com.bitchat.android.mosh.STALE_LOCATION_MS }
                val mine = here
                val away = if (at != null && mine != null) com.bitchat.android.mosh.distanceM(mine.lat, mine.lon, at.lat, at.lon).let { d ->
                    if (d < NEARBY_M) "Nearby" else com.bitchat.android.mosh.distanceWords(d) + " away" } else null
                val heardMin = friend?.let { heard[it.peerID] }?.let { ((now - it).coerceAtLeast(0) / 60_000).toInt() }
                val line = com.bitchat.android.mosh.GroupLines.member(me = m.noiseKeyHex == me, made = m.noiseKeyHex == g.roster.creatorKeyHex,
                    left = m.noiseKeyHex in g.left, friend = mutual, away = away, heardMinAgo = heardMin)
                var menu by remember { mutableStateOf(false) }
                val mayRemove = isCreator && m.noiseKeyHex != me
                val tap: (() -> Unit)? = when {
                    m.noiseKeyHex == me -> null
                    friend == null -> ({ stranger = m })
                    mayRemove -> ({ menu = true })
                    else -> ({ onProfile(friend.peerID) })
                }
                Box {
                    Row(Modifier.fillMaxWidth().then(if (tap != null) Modifier.clickable(role = Role.Button, onClick = tap) else Modifier)
                        .heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MoshAvatar(m.name, m.noiseKeyHex, 44.dp)
                        Column(Modifier.weight(1f)) {
                            Text(if (m.noiseKeyHex == me) "You" else m.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (m.noiseKeyHex != me) Text(line, fontSize = 14.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            else if (m.noiseKeyHex == g.roster.creatorKeyHex) Text("Made this group", fontSize = 14.sp, color = cs.onSurfaceVariant)
                        }
                    }
                    Box(Modifier.align(Alignment.BottomStart).padding(start = 76.dp)) {
                        MoshMenu(menu, { menu = false }, listOfNotNull(
                            friend?.let { f -> MenuEntry("See profile", Icons.Outlined.Person) { onProfile(f.peerID) } },
                            MenuEntry("Remove from the group", Icons.Outlined.PersonRemove, danger = true) { removing = m }))
                    }
                }
            }
            item {
                Spacer(Modifier.height(16.dp))
                if (g.closed) TextButton(onClick = { MoshGroups.store.delete(groupId); onDeleted() }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text("Delete this chat", color = cs.error, fontWeight = FontWeight.SemiBold)
                } else TextButton(onClick = { leaving = true }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text("Leave group", color = cs.error, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    stranger?.let { m -> StrangerSheet(m, g.roster.name, onRemove = if (isCreator) ({ stranger = null; removing = m }) else null) { stranger = null } }
    if (renaming) {
        var name by remember { mutableStateOf(g.roster.name) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename group") },
            text = { NameField(name, "Group name", { name = it }) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    MoshGroups.edit(groupId, name, g.roster.members, emptyList()); renaming = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }
    removing?.let { m ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${m.name}?") },
            text = { Text(if (g.roster.members.size <= 2) "You're the only two in it, so you leave and the group ends. The chat stays on both phones until you delete it."
                else "They stop getting this group's messages. Their copy of the chat stays on their phone.") },
            confirmButton = {
                TextButton(onClick = {
                    if (g.roster.members.size <= 2) MoshGroups.leave(groupId)
                    else MoshGroups.edit(groupId, g.roster.name, g.roster.members.filter { it.noiseKeyHex != m.noiseKeyHex }, emptyList())
                    removing = null
                }) { Text("Remove", color = cs.error) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
    if (leaving) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text("Leave ${g.roster.name}?") },
            text = { Text("You stop getting its messages and can't send to it. The chat stays here until you delete it.") },
            confirmButton = { TextButton(onClick = { MoshGroups.leave(groupId); leaving = false }) { Text("Leave", color = cs.error) } },
            dismissButton = { TextButton(onClick = { leaving = false }) { Text("Stay") } },
        )
    }
}

/** The message box of a group. It owns the typed text, so a letter redraws this box and not the whole chat. */
@Composable
internal fun GroupComposer(draftKey: String, initial: String, quote: String?, saveDraft: (String) -> Unit, send: (String) -> Boolean, onSent: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = androidx.compose.ui.platform.LocalContext.current
    var text by remember(draftKey) { mutableStateOf(initial) }
    val draft = com.bitchat.android.ui.rememberDraftSaver(draftKey, initial, saveDraft)
    val rowHeight = com.bitchat.android.ui.ComposerMetrics.rowHeight
    val style = com.bitchat.android.ui.ComposerMetrics.textStyle(cs.onSurface)
    val room = MoshCodec.MAX_GROUP_TEXT_BYTES - (quote?.let { it.toByteArray().size + 1 } ?: 0)
    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f).heightIn(min = rowHeight).clip(RoundedCornerShape(24.dp)).background(cs.surface)
            .padding(horizontal = 18.dp, vertical = (rowHeight - com.bitchat.android.ui.ComposerMetrics.line) / 2), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) Text("Message", style = style, color = cs.onSurfaceVariant)
            BasicTextField(text, { v -> if (v.toByteArray().size <= room) { text = v; draft.typed(v) } },
                textStyle = style, cursorBrush = SolidColor(cs.primary), maxLines = 5,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Message" })
        }
        val canSend = text.isNotBlank()
        Box(Modifier.height(rowHeight), contentAlignment = Alignment.Center) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(if (canSend) cs.primary else cs.surface)
                .clickable(enabled = canSend, role = Role.Button) {
                    val whole = quote?.let { "$it\n$text" } ?: text
                    if (whole.trim().toByteArray().size > MoshCodec.MAX_GROUP_TEXT_BYTES) {
                        android.widget.Toast.makeText(context, "Too long to send with the reply. Shorten it a little.", android.widget.Toast.LENGTH_SHORT).show()
                    } else if (send(whole)) { text = ""; draft.typed(""); draft.flush(); onSent() }
                }
                .semantics { contentDescription = "Send" }, contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = if (canSend) cs.onPrimary else cs.onSurfaceVariant,
                    modifier = Modifier.size(22.dp))
            }
        }
    }
}


private const val NEARBY_M = 20.0

/** Board GroupStranger: someone in the group who isn't my friend. Only the group's creator can remove them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StrangerSheet(m: GroupMember, group: String, onRemove: (() -> Unit)?, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    com.bitchat.android.core.ui.component.sheet.BitchatBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MoshAvatar(m.name, m.noiseKeyHex, 72.dp)
            Text(m.name, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Text(com.bitchat.android.mosh.GroupLines.stranger(group), fontSize = 15.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
            if (onRemove != null) TextButton(onClick = onRemove, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("Remove from the group", color = cs.error, fontWeight = FontWeight.Bold)
            }
        }
    }
}
