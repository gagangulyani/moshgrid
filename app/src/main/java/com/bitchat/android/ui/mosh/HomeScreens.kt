package com.bitchat.android.ui.mosh

import androidx.compose.ui.semantics.heading
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Person
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.FrontHand
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.bitchat.android.model.DeliveryStatus
import com.bitchat.android.mosh.FriendStatus
import com.bitchat.android.mosh.MoshRuntime
import com.bitchat.android.mosh.MoshMonitor
import com.bitchat.android.mosh.PathLabels
import com.bitchat.android.services.ContactDirectory
import com.bitchat.android.services.MessageRouter
import com.bitchat.android.services.PathChooser
import com.bitchat.android.ui.ChatViewModel
import com.bitchat.android.ui.ConversationSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** The three places in the bottom bar (1.9, board Main): equal, none highlighted. Friends live in Chats. */
enum class HomeTab { CHATS, FIND, YOU }

/** Three equal tabs; the open one is marked by a quiet grey pill behind its icon and a bolder label. */
@Composable
fun MoshHomeNav(selected: HomeTab, onSelect: (HomeTab) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(cs.background).navigationBarsPadding()) {
        androidx.compose.material3.HorizontalDivider(color = cs.surfaceVariant)
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            NavTab("Chats", Icons.Filled.ChatBubble, Icons.Outlined.ChatBubbleOutline, selected == HomeTab.CHATS) { onSelect(HomeTab.CHATS) }
            NavTab("Find", Icons.Filled.Explore, Icons.Outlined.Explore, selected == HomeTab.FIND) { onSelect(HomeTab.FIND) }
            NavTab("You", Icons.Filled.Person, Icons.Outlined.Person, selected == HomeTab.YOU) { onSelect(HomeTab.YOU) }
        }
    }
}

@Composable
private fun RowScope.NavTab(label: String, on: ImageVector, off: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.weight(1f).heightIn(min = 58.dp).clip(RoundedCornerShape(16.dp))
            .selectable(selected = selected, role = Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Box(Modifier.size(width = 64.dp, height = 32.dp).clip(RoundedCornerShape(16.dp))
            .background(if (selected) cs.onSurface.copy(alpha = 0.18f) else Color.Transparent), contentAlignment = Alignment.Center) {
            Icon(if (selected) on else off, contentDescription = null, tint = if (selected) cs.onSurface else cs.onSurfaceVariant,
                modifier = Modifier.size(23.dp))
        }
        Text(label, fontSize = 13.sp, maxLines = 1, softWrap = false,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold, color = if (selected) cs.onSurface else cs.onSurfaceVariant)
    }
}

/**
 * Ask for help, in the top bar of Friends and Find (owner's pick B, 2026-12-12: a raised hand with the word, not "!",
 * which reads as an error). Opens the Alert page, where the 3 second hold sends it. Solid red while my alert is on.
 * [onColour]: the page is painted in a friend's colour, where a red tint disappears: dark behind it instead.
 */
@Composable
fun HelpButton(helpOn: Boolean, modifier: Modifier = Modifier, onColour: Boolean = false, onClick: () -> Unit) {
    val ink = if (helpOn) Color.White else if (onColour) Color(0xFFFF8A80) else MaterialTheme.colorScheme.error
    Row(
        modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
            .background(if (helpOn) MoshColors.Red else if (onColour) Color(0xFF111111) else MoshColors.Red.copy(alpha = 0.14f))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = if (helpOn) "Help. Your alert to friends is on. Open it." else "Help. Alert your friends" }
            .padding(start = 13.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Outlined.FrontHand, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
        Text("Help", color = ink, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
    }
}

/** "New", floating at the bottom right of Chats (board Main): the one place to add anything. */
@Composable
internal fun NewButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(modifier.padding(16.dp).heightIn(min = 58.dp).clip(RoundedCornerShape(20.dp))
        .background(cs.primary).clickable(role = Role.Button, onClick = onClick).padding(start = 18.dp, end = 24.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Icon(Icons.Filled.Add, contentDescription = null, tint = cs.onPrimary, modifier = Modifier.size(24.dp))
        Text("New", color = cs.onPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
    }
}

/** So the last row can scroll clear of [NewButton]. */
internal val NEW_BUTTON_ROOM = 92.dp

/** The sheet under New (board New): add a friend, make a group, or message several friends. */
@Composable
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
internal fun NewSheet(onDismiss: () -> Unit, onAddFriend: () -> Unit, onNewGroup: () -> Unit, onSeveral: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    com.bitchat.android.core.ui.component.sheet.BitchatBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("New", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f).semantics { heading() })
                Box(Modifier.size(48.dp).clip(CircleShape).background(cs.surfaceVariant).clickable(role = Role.Button, onClick = onDismiss)
                    .semantics { contentDescription = "Close" }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(22.dp))
                }
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cs.surface).padding(horizontal = 16.dp, vertical = 4.dp)) {
                NewRow(Icons.Outlined.PersonAdd, "Add a friend", "Or swap socials with someone new") { onDismiss(); onAddFriend() }
                NewRow(Icons.Outlined.GroupAdd, "New group", "Chat and find each other together") { onDismiss(); onNewGroup() }
                NewRow(Icons.Outlined.Campaign, "Message several friends", "One message, separate chats") { onDismiss(); onSeveral() }
            }
        }
    }
}

@Composable
private fun NewRow(icon: ImageVector, title: String, line: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 62.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(cs.surfaceVariant), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 16.5.sp)
            Text(line, fontSize = 14.5.sp, color = cs.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = cs.onSurfaceVariant)
    }
}

/** One row of the home list: a friend, and their latest message if you have talked. */
private data class ChatRow(
    val peerID: String,
    val conversationID: String,
    val name: String,
    val mutual: Boolean,
    val preview: String?,
    val outgoing: Boolean,
    val status: DeliveryStatus?,
    val at: Long,
    val unread: Int,
    /** A group chat: [peerID] holds the group id. */
    val isGroup: Boolean = false,
    val sender: String? = null,
    val noiseKeyHex: String = "",
    /** Notifications muted (1.8: 1:1 chats too). */
    val muted: Boolean = false,
)

/**
 * Chats (1.9, boards Main, ChatsMany, ChatsEmpty, ChatsHelp): Help and the bell on top, a friend's call for help as
 * the only strip, requests, then one row per friend or group, and New. Friends live here: the Friends tab is gone.
 * Search and chips only past [SEARCH_FROM] rows. No hold menu: Mute and Clear chat are in the chat's ⋮.
 */
@Composable
fun ChatsHome(
    chatViewModel: ChatViewModel,
    onOpenChat: (String) -> Unit,
    onOpenFriend: (String) -> Unit,
    onAddFriend: () -> Unit,
    onNew: () -> Unit,
    helpOn: Boolean,
    onHelp: () -> Unit,
    onSeeAllRequests: () -> Unit,
    notices: List<com.bitchat.android.mosh.Notices.Notice> = emptyList(),
    onNotices: () -> Unit = {},
    onOpenGroup: (String) -> Unit = {},
    banners: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val conversations by chatViewModel.conversations.collectAsState()
    var friends by remember { mutableStateOf(MoshRuntime.friends.friends()) }
    LaunchedEffect(Unit) { while (true) { delay(5_000); friends = MoshRuntime.friends.friends() } }
    val requests by com.bitchat.android.mosh.MoshInvites.requests.collectAsState()
    // Someone I just added (1.7.5): their row is highlighted at the top of the list and scrolled into view.
    val justAdded by com.bitchat.android.mosh.JustAdded.added.collectAsState()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var query by remember { mutableStateOf("") }
    val context = androidx.compose.ui.platform.LocalContext.current

    val groups by com.bitchat.android.mosh.MoshGroups.store.groups.collectAsState()
    // Mute changes don't touch the conversations list's identity; collect them so rows recompute.
    val mutedAlways by chatViewModel.mutedChats.collectAsState()
    val mutedUntil by chatViewModel.mutedChatsUntil.collectAsState()
    val rows = remember(conversations, friends, groups, mutedAlways, mutedUntil) {
        (buildRows(friends, conversations) { chatViewModel.chatMutedUntil(it) != null } + groupRows(groups)).sortedWith(compareByDescending<ChatRow> { it.at }.thenBy { it.name.lowercase() })
    }
    var chip by remember { mutableStateOf(ChatsListRules.Chip.ALL) }
    val searching = ChatsListRules.searchShown(rows.size)
    val shown = rows.filter { ChatsListRules.shown(rows.size, query, chip, it.name, it.unread, it.isGroup) }

    val highlightKey = justAdded?.takeIf { com.bitchat.android.mosh.JustAdded.current() != null }?.noiseKeyHex
    LaunchedEffect(justAdded?.seq) {
        if (justAdded == null) return@LaunchedEffect
        friends = MoshRuntime.friends.friends()
        query = ""; chip = ChatsListRules.Chip.ALL
        delay(300)
        val i = shown.indexOfFirst { !it.isGroup && it.noiseKeyHex == justAdded?.noiseKeyHex }
        if (i >= 0) listState.animateScrollToItem(i + 1)
        delay(com.bitchat.android.mosh.JustAdded.SHOW_MS)
        com.bitchat.android.mosh.JustAdded.dismiss()
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = NEW_BUTTON_ROOM)) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 12.dp, top = 14.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Chats", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f).semantics { heading() })
                    HelpButton(helpOn, onClick = onHelp)
                    NoticesBell(notices, onNotices)
                }
            }
            item { banners() }
            if (requests.isNotEmpty()) item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(MoshShapes.Card).background(cs.surface).padding(vertical = 4.dp)) {
                    WaitingRequests(requests, onSeeAllRequests)
                }
            }
            if (searching) {
                item { MoshSearch("Search chats", query, { query = it }, Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp)) }
                item {
                    // Slides sideways when larger text makes the chips wider than the phone.
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChatsListRules.Chip.entries.forEach { c ->
                            val on = chip == c
                            Box(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp))
                                .background(if (on) cs.onSurface else cs.surfaceVariant)
                                .selectable(selected = on, role = Role.RadioButton) { chip = c }.padding(horizontal = 15.dp),
                                contentAlignment = Alignment.Center) {
                                Text(c.label, fontSize = 15.sp, maxLines = 1, softWrap = false, fontWeight = FontWeight.Bold,
                                    color = if (on) cs.background else cs.onSurface)
                            }
                        }
                    }
                }
            }
            items(shown, key = { (if (it.isGroup) "g:" else "p:") + it.peerID }) { r ->
                val lit = !r.isGroup && highlightKey != null && r.noiseKeyHex == highlightKey
                Column(if (lit) Modifier.background(cs.primaryContainer).semantics { stateDescription = "Just added" } else Modifier) {
                    if (lit) Text("Just added. Say hi!", fontSize = 13.sp,
                        fontWeight = FontWeight.Bold, color = cs.onPrimaryContainer, modifier = Modifier.padding(start = 20.dp, top = 8.dp))
                    ChatRowItem(r) {
                        if (lit) com.bitchat.android.mosh.JustAdded.dismiss()
                        when {
                            r.isGroup -> onOpenGroup(r.peerID)
                            // Not added back yet: their page says so and can send the link again (board ProfileWaiting).
                            !r.mutual && r.preview == null -> onOpenFriend(r.peerID)
                            else -> onOpenChat(r.peerID)
                        }
                    }
                }
            }
            if (rows.isNotEmpty() && shown.isEmpty()) {
                item {
                    Text(when {
                        query.isNotBlank() -> "No chats match \"$query\""
                        chip == ChatsListRules.Chip.UNREAD -> "No unread messages."
                        else -> "No groups yet. Make one with New."
                    }, color = cs.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(32.dp))
                }
            }
            if (rows.isEmpty()) {
                item {
                    // Kept short so Add a friend shows without scrolling on a small phone with large text.
                    Column(Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 20.dp, bottom = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(72.dp).clip(CircleShape).background(cs.surfaceVariant), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Group, contentDescription = null, tint = cs.primary, modifier = Modifier.size(36.dp))
                        }
                        Text("Add your first friend", fontSize = 25.sp, fontWeight = FontWeight.ExtraBold,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Text("Then you can chat and find each other, even without signal.",
                            color = cs.onSurfaceVariant, fontSize = 17.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        PillButton("Add a friend", primary = true, icon = Icons.Outlined.PersonAdd, onClick = onAddFriend)
                        PillButton("Paste an invite link", primary = false, icon = Icons.Outlined.ContentPaste) { pasteInvite(context) }
                    }
                }
            }
        }
        if (rows.isNotEmpty()) {
            NewButton(Modifier.align(Alignment.BottomEnd), onNew)
        }
    }
}

private fun buildRows(friends: List<com.bitchat.android.mosh.Friend>, conversations: List<ConversationSummary>,
                      isMuted: (String) -> Boolean = { false }): List<ChatRow> {
    val rows = friends.map { f ->
        val canonical = runCatching { ContactDirectory.canonicalConversationId(f.peerID) }.getOrDefault(f.peerID)
        val c = conversations.firstOrNull { it.conversationID == canonical || it.conversationID == f.peerID || f.peerID in it.identityAliases }
        ChatRow(f.peerID, c?.conversationID ?: canonical, f.displayName, f.status == FriendStatus.FRIEND,
            c?.latestMessagePreview, c?.latestMessageIsOutgoing == true, c?.latestDeliveryStatus, c?.latestMessageAt ?: 0L, c?.unreadCount ?: 0,
            noiseKeyHex = f.noiseKeyHex.lowercase(),
            muted = isMuted(c?.conversationID ?: canonical))
    }
    // Talked-to friends first, newest on top; the rest by name.
    return rows.sortedWith(compareByDescending<ChatRow> { it.at }.thenBy { it.name.lowercase() })
}

private fun groupRows(groups: List<com.bitchat.android.mosh.Group>): List<ChatRow> {
    val me = com.bitchat.android.mosh.MoshGroups.myKeyHex()
    return groups.map { g ->
        val last = g.messages.lastOrNull { it.kind == com.bitchat.android.mosh.GroupMessage.TEXT }
        val mine = last != null && last.fromKeyHex == me
        val who = last?.let { m -> if (mine) "You" else g.roster.members.firstOrNull { it.noiseKeyHex == m.fromKeyHex }?.name ?: "Someone" }
        val status = if (mine) when (com.bitchat.android.mosh.overallDelivery(last!!.status)) {
            com.bitchat.android.mosh.GroupDelivery.READ -> DeliveryStatus.Read("group", Date(last.sentAtMs))
            com.bitchat.android.mosh.GroupDelivery.DELIVERED -> DeliveryStatus.Delivered("group", Date(last.sentAtMs))
            com.bitchat.android.mosh.GroupDelivery.SENT -> DeliveryStatus.Sent
            com.bitchat.android.mosh.GroupDelivery.WAITING -> DeliveryStatus.Sending
        } else null
        ChatRow(g.id, g.id, g.roster.name, mutual = !g.closed, preview = last?.text, outgoing = mine, status = status,
            at = g.lastAtMs, unread = g.unread, isGroup = true, sender = who, muted = g.muted)
    }
}

/** Square-ish avatar for a group, so groups and people are told apart at a glance. */
@Composable
fun GroupAvatar(name: String, key: String, size: androidx.compose.ui.unit.Dp = 52.dp) {
    val initials = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "#" }
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(avatarColor(key)), contentAlignment = Alignment.Center) {
        Text(initials, color = Color.Black, fontWeight = FontWeight.ExtraBold, fontSize = (size.value * 0.3f).sp)
    }
}

@Composable
private fun ChatRowItem(r: ChatRow, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 72.dp)
        .padding(horizontal = 20.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        if (r.isGroup) GroupAvatar(r.name, r.peerID, 54.dp) else MoshAvatar(r.name, r.peerID, 54.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.name, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                if (r.muted) Icon(Icons.Outlined.NotificationsOff, contentDescription = "Muted", tint = cs.onSurfaceVariant,
                    modifier = Modifier.padding(end = 6.dp).size(16.dp))
                if (r.at > 0) Text(timeLabel(r.at), fontSize = 13.sp,
                    color = if (r.unread > 0) cs.primary else cs.onSurfaceVariant,
                    fontWeight = if (r.unread > 0) FontWeight.Bold else FontWeight.Normal)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (r.outgoing && r.status != null) StatusIcon(r.status)
                val text = when {
                    r.preview == null -> ChatsListRules.emptyLine(r.name, r.isGroup, r.mutual)
                    r.isGroup -> "${r.sender}: ${com.bitchat.android.mosh.MessageMarkup.preview(r.preview.orEmpty())}"
                    r.outgoing -> "You: ${com.bitchat.android.mosh.MessageMarkup.preview(r.preview.orEmpty())}"
                    else -> com.bitchat.android.mosh.MessageMarkup.preview(r.preview.orEmpty())
                }
                Text(text, fontSize = 15.sp, color = if (r.preview == null && !r.mutual && !r.isGroup) amberText() else cs.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (r.unread > 0) {
                    Box(Modifier.heightIn(min = 22.dp).widthIn(min = 22.dp).clip(RoundedCornerShape(11.dp)).background(cs.secondary)
                        .padding(horizontal = 7.dp), contentAlignment = Alignment.Center) {
                        Text("${r.unread}", color = cs.onSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

/** Message status as the design shows it: clock waiting, one tick sent, two delivered, two in cyan seen. */
@Composable
private fun StatusIcon(status: DeliveryStatus) {
    val cs = MaterialTheme.colorScheme
    val s = com.bitchat.android.mosh.ReadReceiptPolicy.shown(status, !com.bitchat.android.mosh.MoshRuntime.isInitialised || com.bitchat.android.mosh.MoshRuntime.prefs.readReceipts)
    val (icon, tint, label) = when (s) {
        is DeliveryStatus.Sending -> Triple(Icons.Filled.Schedule, cs.onSurfaceVariant, "Waiting to send")
        is DeliveryStatus.Sent -> Triple(Icons.Filled.Done, cs.onSurfaceVariant, "Sent")
        is DeliveryStatus.Delivered -> Triple(Icons.Filled.DoneAll, cs.onSurfaceVariant, "Delivered")
        is DeliveryStatus.Read -> Triple(Icons.Filled.DoneAll, cs.primary, "Read")   // same green as in the chat
        is DeliveryStatus.Failed -> Triple(Icons.Filled.ErrorOutline, cs.error, "Not sent")
        else -> Triple(Icons.Filled.Done, cs.onSurfaceVariant, "Sent")
    }
    Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(18.dp))
}

private fun timeLabel(at: Long): String {
    val now = Calendar.getInstance(); val then = Calendar.getInstance().apply { timeInMillis = at }
    val sameDay = now.get(Calendar.YEAR) == then.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
    return SimpleDateFormat(if (sameDay) "HH:mm" else "d MMM", Locale.getDefault()).format(Date(at))
}

/** Full-screen page with a back arrow and a title, for Friends, Network and Settings opened from home. */
@Composable
fun MoshPage(title: String, onBack: () -> Unit, action: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).semantics { heading() })
            action()
        }
        Box(Modifier.weight(1f).riseIn()) { content() }
    }
}

/** A page's content rises in once when it opens. Still when Android's "Remove animations" is on. */
@Composable
internal fun Modifier.riseIn(): Modifier {
    if (reducedMotion()) return this
    val p = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, androidx.compose.animation.core.tween(220)) }
    // Read while drawing, so the page isn't composed again for each frame.
    return graphicsLayer { alpha = p.value; translationY = (1f - p.value) * 16.dp.toPx() }
}

/** What MoshGrid's internet route is doing right now, from the phone's network and the relay connections. */
enum class NetState(val title: String, val detail: String, val good: Boolean) {
    OFF("Internet off for MoshGrid", "Friends far away can't reach you.", false),
    OFFLINE("No internet on this phone", "Messages to friends far away wait until it's back.", false),
    NOT_ANSWERING("Internet is slow here", "Messages aren't getting through. MoshGrid keeps trying.", false),
    CONNECTING("Internet connecting…", "Messages to friends far away wait until it's there.", false),
    BACKUP("Internet connected", "Through a backup server. Your messages stay locked.", true),
    CONNECTED("Internet connected", "Reaches friends far away.", true),
}

@Composable
fun rememberNetState(internetSwitch: Boolean? = null): NetState {
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val relay = remember { runCatching { com.bitchat.android.nostr.NostrRelayManager.getInstance(context) }.getOrNull() }
    val relays by (relay?.relays ?: kotlinx.coroutines.flow.MutableStateFlow(emptyList())).collectAsState()
    var online by remember { mutableStateOf(true) }
    var internetOn by remember { mutableStateOf(MoshRuntime.prefs.internet) }
    var answering by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        while (true) {
            online = cm?.getNetworkCapabilities(cm.activeNetwork)
                ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            internetOn = MoshRuntime.prefs.internet
            answering = com.bitchat.android.services.InternetHealth.relayAnswering()
            kotlinx.coroutines.delay(2_000)
        }
    }
    val up = relays.filter { it.isConnected }
    return netStateFor(internetSwitch ?: internetOn, online, up.any { it.url == com.bitchat.android.nostr.DefaultNostrRelays.own() }, up.isNotEmpty(), answering)
}

/** Pure: which internet state the Network page shows. A relay that stopped answering beats "connected". */
fun netStateFor(switchOn: Boolean, online: Boolean, ownRelayUp: Boolean, anyRelayUp: Boolean, ownRelayAnswering: Boolean): NetState = when {
    !switchOn -> NetState.OFF
    !online -> NetState.OFFLINE
    ownRelayUp && !ownRelayAnswering -> NetState.NOT_ANSWERING
    ownRelayUp -> NetState.CONNECTED
    anyRelayUp -> NetState.BACKUP
    else -> NetState.CONNECTING
}

/** Network: who is near, whether the internet works, one switch per route, and how each friend would be reached now. */
@Composable
fun NetworkScreen(chatViewModel: ChatViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = MoshRuntime.prefs
    val nearby by chatViewModel.connectedPeers.collectAsState()
    val friendsNear = remember(nearby) { val mine = MoshRuntime.mutualFriends().map { it.peerID }.toSet(); nearby.count { it in mine } }
    var bluetooth by remember { mutableStateOf(prefs.bluetooth) }
    var internet by remember { mutableStateOf(prefs.internet) }
    val net = rememberNetState(internet)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RowCard {
            val others = nearby.size - friendsNear
            NetworkLine(Icons.Outlined.People, nearby.isNotEmpty(), when (nearby.size) { 0 -> "No phones nearby"; 1 -> "1 phone nearby"; else -> "${nearby.size} phones nearby" }, when {
                nearby.isEmpty() -> "Other MoshGrid phones show up here"
                others == 0 -> if (friendsNear == 1) "A friend" else "All friends"
                friendsNear == 0 -> if (others == 1) "Not a friend. It passes messages on" else "Not friends. They pass messages on"
                else -> "$friendsNear ${if (friendsNear == 1) "is a friend" else "are friends"}, $others ${if (others == 1) "passes" else "pass"} messages on"
            })
            NetworkLine(Icons.Outlined.Public, net.good, net.title, net.detail)
        }
        RowHeading("Use")
        RowCard {
            MoshSwitchRow("Bluetooth", "Works with no signal", bluetooth) {
                bluetooth = it; prefs.bluetooth = it; com.bitchat.android.mosh.MoshNetworkGate.apply(context, prefs)
            }
            WifiAwareRow()
            MoshSwitchRow("Internet", "Reaches friends far away", internet) {
                internet = it; prefs.internet = it; com.bitchat.android.mosh.MoshNetworkGate.apply(context, prefs)
            }
        }
        FriendPathsSection()
    }
}

@Composable
private fun NetworkLine(icon: androidx.compose.ui.graphics.vector.ImageVector, good: Boolean, title: String, detail: String) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 8.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(icon, contentDescription = null, tint = if (good) cs.primary else cs.onSurfaceVariant, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(detail, fontSize = 14.sp, color = cs.onSurfaceVariant)
        }
    }
}

/** How each friend would be reached right now. Refreshes every 5 s while the page is open. */
@Composable
private fun FriendPathsSection() {
    val cs = MaterialTheme.colorScheme
    var rows by remember { mutableStateOf<List<Triple<String, String, String>>>(emptyList()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                try {
                    rows = withContext(Dispatchers.Default) {
                        val router = MessageRouter.tryGetInstance()
                        MoshRuntime.mutualFriends().map { f ->
                            val order = router?.let { PathChooser.order(it.linkSnapshot(f.peerID, f.noiseKeyHex)) } ?: emptyList()
                            Triple(f.peerID, f.displayName, PathLabels.label(order))
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    MoshMonitor.failed("network_paths_failed", e)
                }
                delay(5_000)
            }
        }
    }
    if (rows.isEmpty()) return
    RowHeading("How we reach your friends")
    RowCard {
        rows.forEach { (peer, name, label) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                MoshAvatar(name, peer, 40.dp)
                Column(Modifier.weight(1f)) {
                    Text(name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text(label, fontSize = 14.sp, color = cs.onSurfaceVariant)
                }
            }
        }
    }
}

/**
 * Wi-Fi Aware (longer range): on by default on phones that have it. Turning it on asks for the
 * Nearby Wi-Fi permission once; a denial leaves it on with "Needs Nearby Wi-Fi permission", and
 * tapping the row asks again. Never loops: it only asks when tapped.
 */
@Composable
private fun WifiAwareRow() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val aware = com.bitchat.android.wifiaware.WifiAwareController
    val enabled by aware.enabled.collectAsState()
    val supported by aware.supported.collectAsState()
    val available by aware.available.collectAsState()
    val resting by aware.resting.collectAsState()
    val needed = remember { com.bitchat.android.onboarding.PermissionManager(context).wifiAwarePermissions() }
    fun granted() = needed.all {
        androidx.core.content.ContextCompat.checkSelfPermission(context, it) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }
    var hasPermission by remember { mutableStateOf(granted()) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { hasPermission = granted(); onPauseOrDispose { } }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) {
        hasPermission = granted()
        // The controller waits for the permission; nudge it now that it may have been granted.
        if (hasPermission) runCatching { aware.startIfPossible() }
    }
    fun setOn(on: Boolean) = runCatching { com.bitchat.android.ui.debug.DebugSettingsManager.getInstance().setWifiAwareEnabled(on) }
        .onFailure { com.bitchat.android.mosh.MoshMonitor.failed("wifi_aware_toggle_failed", it) }
    val status = com.bitchat.android.wifiaware.WifiAwareStatusLine.of(supported, enabled, hasPermission, available, resting)
    MoshSwitchRow("Wi-Fi nearby", status, checked = supported && enabled, enabled = supported) { on ->
        setOn(on)
        if (on && !hasPermission) ask.launch(needed.toTypedArray())
    }
    if (supported && enabled && !hasPermission) {
        MoshActionRow("Allow Nearby Wi-Fi", "So MoshGrid can reach phones further away") { ask.launch(needed.toTypedArray()) }
    }
}

/** All announcements from MoshGrid's maker, newest first (1.7.5). Only ones signed with the maker's key get here. */
@Composable
internal fun AnnouncementsPage() {
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { com.bitchat.android.mosh.MoshAnnouncements.loadHistory(context) }
    val all by com.bitchat.android.mosh.MoshAnnouncements.history.collectAsState()
    val cs = MaterialTheme.colorScheme
    val palette = com.bitchat.android.ui.theme.LocalBitchatPalette.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Notes from the people who make MoshGrid: new versions, and news for gigs. Only MoshGrid can post here, and every note is checked on your phone.",
                fontSize = 15.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(vertical = 4.dp))
        }
        if (all.isEmpty()) item { Text("Nothing yet.", fontSize = 16.sp, modifier = Modifier.padding(vertical = 24.dp)) }
        items(all, key = { it.id }) { a ->
            Column(Modifier.fillMaxWidth().clip(MoshShapes.Card).background(cs.surface).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(a.atSec * 1000)),
                    fontSize = 13.sp, color = cs.onSurfaceVariant)
                val body = remember(a.text, cs.onSurface, cs.secondary) { com.bitchat.android.ui.formatPlainBody(a.text, palette, cs.onSurface, cs.secondary) }
                com.bitchat.android.core.ui.component.text.AnnotatedClickableText(
                    text = body, annotationTags = listOf("url_click"),
                    onAnnotationClick = { _, url -> runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }; true },
                    style = androidx.compose.ui.text.TextStyle(fontSize = 16.sp, color = cs.onSurface))
                a.link?.let { link ->
                    Text("Open", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = cs.primary,
                        modifier = Modifier.clickable(role = Role.Button) {
                            runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(link))) }
                        }.heightIn(min = 44.dp).padding(vertical = 12.dp))
                }
            }
        }
    }
}
