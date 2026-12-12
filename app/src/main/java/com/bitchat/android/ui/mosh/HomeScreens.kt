package com.bitchat.android.ui.mosh

import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.background
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Person
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.FrontHand
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.SolidColor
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

/** The five places in the bottom bar (owner, 2026-12-12). Find is in the middle and larger: it is why people open MoshGrid. */
enum class HomeTab { CHATS, FRIENDS, FIND, SOCIALS, YOU }

/** The open tab is one green block, icon and label together; Find keeps a green outline when it isn't open. */
@Composable
fun MoshHomeNav(selected: HomeTab, onSelect: (HomeTab) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.navigationBarsPadding().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 14.dp).fillMaxWidth()
            .clip(RoundedCornerShape(30.dp)).background(cs.surface).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        NavTab("Chats", Icons.Filled.ChatBubble, Icons.Outlined.ChatBubbleOutline, selected == HomeTab.CHATS) { onSelect(HomeTab.CHATS) }
        NavTab("Friends", Icons.Filled.Group, Icons.Outlined.Group, selected == HomeTab.FRIENDS) { onSelect(HomeTab.FRIENDS) }
        NavTab("Find", Icons.Filled.Explore, Icons.Outlined.Explore, selected == HomeTab.FIND, main = true) { onSelect(HomeTab.FIND) }
        NavTab("Socials", Icons.Filled.QrCode, Icons.Outlined.QrCode, selected == HomeTab.SOCIALS) { onSelect(HomeTab.SOCIALS) }
        NavTab("You", Icons.Filled.Person, Icons.Outlined.Person, selected == HomeTab.YOU) { onSelect(HomeTab.YOU) }
    }
}

@Composable
private fun RowScope.NavTab(label: String, on: ImageVector, off: ImageVector, selected: Boolean, main: Boolean = false, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val ink = if (selected) cs.onPrimary else if (main) cs.primary else cs.onSurfaceVariant
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier.weight(if (main) 1.25f else 1f).heightIn(min = if (main) 66.dp else 58.dp).clip(shape)
            .background(if (selected) cs.primary else Color.Transparent)
            .then(if (main) Modifier.border(2.dp, cs.primary, shape) else Modifier)
            .clickable(role = Role.Tab, onClick = onClick).semantics { this.selected = selected }.padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(if (selected) on else off, contentDescription = null, tint = ink, modifier = Modifier.size(if (main) 28.dp else 23.dp))
        Text(label, fontSize = if (main) 13.sp else 12.sp, maxLines = 1, softWrap = false,
            fontWeight = if (selected || main) FontWeight.ExtraBold else FontWeight.Bold, color = ink)
    }
}

/**
 * Ask for help, in the top bar of Friends and Find (owner's pick B, 2026-12-12: a raised hand with the word, not "!",
 * which reads as an error). Opens the Alert page, where the 3 second hold sends it. Solid red while my alert is on.
 */
@Composable
fun HelpButton(helpOn: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val ink = if (helpOn) Color.White else MaterialTheme.colorScheme.error
    Row(
        modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
            .background(if (helpOn) MoshColors.Red else MoshColors.Red.copy(alpha = 0.18f))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = if (helpOn) "Help. Your alert to friends is on. Open it." else "Help. Alert your friends" }
            .padding(start = 13.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Outlined.FrontHand, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
        Text("Help", color = ink, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
    }
}

/** Add a friend, floating at the bottom right of Chats and Friends. Lists under it need [ADD_FRIEND_ROOM] at the end. */
@Composable
internal fun AddFriendButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(modifier.padding(16.dp).size(60.dp).clip(RoundedCornerShape(18.dp))
        .background(cs.primary).clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = "Add a friend" }, contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.PersonAdd, contentDescription = null, tint = cs.onPrimary, modifier = Modifier.size(26.dp))
    }
}

/** So the last row can scroll clear of [AddFriendButton]. */
internal val ADD_FRIEND_ROOM = 92.dp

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
    /** Has messages on this phone (a deleted chat comes back with one). */
    val hasMessages: Boolean = false,
    /** [com.bitchat.android.mosh.HiddenChats] key, for Delete chat. */
    val hideKey: String = "",
    /** Notifications muted (1.8: 1:1 chats too). */
    val muted: Boolean = false,
)

/** Home: MoshGrid title, network button, ⋮ menu, search, one row per friend, and the add-friend button. */
@Composable
fun ChatsHome(
    chatViewModel: ChatViewModel,
    onOpenChat: (String) -> Unit,
    onAddFriend: () -> Unit,
    onNetwork: () -> Unit,
    onSettings: () -> Unit,
    notices: List<com.bitchat.android.mosh.Notices.Notice> = emptyList(),
    onNotices: () -> Unit = {},
    onTurnOff: () -> Unit = {},
    onOpenGroup: (String) -> Unit = {},
    onNewGroup: () -> Unit = {},
    onAnnouncements: () -> Unit = {},
    banners: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val conversations by chatViewModel.conversations.collectAsState()
    val announceContext = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { com.bitchat.android.mosh.MoshAnnouncements.loadHistory(announceContext) }
    val announcements by com.bitchat.android.mosh.MoshAnnouncements.history.collectAsState()
    var friends by remember { mutableStateOf(MoshRuntime.friends.friends()) }
    LaunchedEffect(Unit) { while (true) { delay(5_000); friends = MoshRuntime.friends.friends() } }
    // Someone I just added (1.7.5): their row is highlighted at the top of the list and scrolled into view.
    val justAdded by com.bitchat.android.mosh.JustAdded.added.collectAsState()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var query by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    // Long-pressed chat (WhatsApp-style actions) and the action waiting for a yes.
    var held by remember { mutableStateOf<ChatRow?>(null) }
    var confirm by remember { mutableStateOf<Pair<ChatRow, String>?>(null) }
    // 1.8: chats deleted from this list; each comes back with a new message.
    val hidden by chatViewModel.hiddenChats.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current

    val groups by com.bitchat.android.mosh.MoshGroups.store.groups.collectAsState()
    // Mute changes don't touch the conversations list's identity; collect them so rows recompute.
    val mutedAlways by chatViewModel.mutedChats.collectAsState()
    val mutedUntil by chatViewModel.mutedChatsUntil.collectAsState()
    val rows = remember(conversations, friends, groups, mutedAlways, mutedUntil) {
        (buildRows(friends, conversations) { chatViewModel.chatMutedUntil(it) != null } + groupRows(groups)).sortedWith(compareByDescending<ChatRow> { it.at }.thenBy { it.name.lowercase() })
    }
    var chip by remember { mutableStateOf(0) }
    val locations by MoshRuntime.store.locations.collectAsState()
    val me by MoshRuntime.myLocation.collectAsState()
    // Close by: a fresh location (under 10 min) within 200 m of you.
    fun isClose(peer: String): Boolean {
        val l = locations[peer] ?: return false; val m = me ?: return false
        return System.currentTimeMillis() - l.takenAtMs < 600_000 && com.bitchat.android.mosh.distanceM(m.lat, m.lon, l.lat, l.lon) <= 200
    }
    val shown = rows.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
        .filter { com.bitchat.android.mosh.HiddenChats.shown(it.hideKey, it.hasMessages, hidden, searching = query.isNotBlank()) }
        .filter { when (chip) { 1 -> it.unread > 0; 2 -> !it.isGroup && isClose(it.peerID); 3 -> it.isGroup; else -> true } }

    val highlightKey = justAdded?.takeIf { com.bitchat.android.mosh.JustAdded.current() != null }?.noiseKeyHex
    LaunchedEffect(justAdded?.seq) {
        if (justAdded == null) return@LaunchedEffect
        // Added again after I deleted our chat: show it.
        justAdded?.noiseKeyHex?.let { chatViewModel.showChat(com.bitchat.android.mosh.HiddenChats.personKey(it)) }
        friends = MoshRuntime.friends.friends()
        query = ""; chip = 0
        delay(300)
        val i = shown.indexOfFirst { !it.isGroup && it.noiseKeyHex == justAdded?.noiseKeyHex }
        if (i >= 0) listState.animateScrollToItem(i + 1)
        delay(com.bitchat.android.mosh.JustAdded.SHOW_MS)
        com.bitchat.android.mosh.JustAdded.dismiss()
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("MoshGrid", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                    NoticesBell(notices, onNotices)
                    Box(Modifier.size(48.dp).clip(CircleShape).background(cs.surface).clickable(role = Role.Button, onClick = onNetwork)
                        .semantics { contentDescription = "Network" }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.SignalCellularAlt, contentDescription = null)
                    }
                    Box {
                        IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "More options")
                        }
                        MoshMenu(menu, { menu = false }, listOf(
                            MenuEntry("New group", Icons.Outlined.GroupAdd, onClick = onNewGroup),
                            MenuEntry("Add a friend", Icons.Outlined.PersonAdd, onClick = onAddFriend),
                            MenuEntry("Share MoshGrid", Icons.Outlined.Share) { shareMoshGrid(context) },
                            null,
                            MenuEntry("Settings", Icons.Outlined.Settings, onClick = onSettings),
                            MenuEntry("Turn off MoshGrid", Icons.Outlined.PowerSettingsNew, danger = true, onClick = onTurnOff),
                        ))
                    }
                }
            }
            item { banners() }
            item { AnnouncementCard() }
            if (rows.isNotEmpty()) {
                item {
                    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp).fillMaxWidth().height(48.dp)
                        .clip(RoundedCornerShape(24.dp)).background(cs.surface).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Outlined.Search, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        Box(Modifier.weight(1f)) {
                            if (query.isEmpty()) Text("Search chats", color = cs.onSurfaceVariant, fontSize = 16.sp)
                            BasicTextField(query, { query = it }, singleLine = true,
                                textStyle = TextStyle(color = cs.onSurface, fontSize = 16.sp), cursorBrush = SolidColor(cs.primary),
                                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search chats" })
                        }
                    }
                }
            }
            if (rows.isNotEmpty()) {
                item {
                    Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("All", "Unread", "Close by", "Groups").forEachIndexed { i, label ->
                            val on = chip == i
                            Box(Modifier.height(40.dp).clip(RoundedCornerShape(20.dp))
                                .background(if (on) cs.primary.copy(alpha = 0.16f) else cs.surface)
                                .selectable(selected = on, role = Role.RadioButton) { chip = i }.padding(horizontal = 16.dp),
                                contentAlignment = Alignment.Center) {
                                Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (on) cs.primary else cs.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            // "From MoshGrid" (1.7.5): the official announcements, pinned above the chats once there is one.
            if (announcements.isNotEmpty() && query.isBlank() && chip == 0) item(key = "from_moshgrid") {
                OfficialRow(announcements.first(), announcements.size, onAnnouncements)
            }
            items(shown, key = { (if (it.isGroup) "g:" else "p:") + it.peerID }) { r ->
                val lit = !r.isGroup && highlightKey != null && r.noiseKeyHex == highlightKey
                Column(if (lit) Modifier.background(cs.primaryContainer).semantics { stateDescription = "Just added" } else Modifier) {
                    if (lit) Text("Just added. Say hi!", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = cs.onPrimaryContainer,
                        modifier = Modifier.padding(start = 20.dp, top = 8.dp))
                    ChatRowItem(r, onLongClick = { held = r }) {
                        if (lit) com.bitchat.android.mosh.JustAdded.dismiss()
                        if (r.isGroup) onOpenGroup(r.peerID) else onOpenChat(r.peerID)
                    }
                }
            }
            if (rows.isNotEmpty() && shown.isEmpty()) {
                item {
                    Text(when {
                        query.isNotBlank() -> "No chats match \"$query\""
                        chip == 1 -> "No unread messages."
                        chip == 3 -> "No groups yet. Make one from ⋮ → New group."
                        chip == 0 -> "No chats. Search for a friend's name to write to them."
                        else -> "Nobody within 200 m right now."
                    }, color = cs.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(32.dp))
                }
            }
            if (rows.isEmpty()) {
                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(72.dp).clip(CircleShape).background(cs.surface), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.PersonAdd, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(34.dp))
                        }
                        Text("No friends yet", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text("Add friends before you get separated: send them your link, or scan each other's code.",
                            color = cs.onSurfaceVariant, fontSize = 16.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Box(Modifier.padding(top = 8.dp).height(52.dp).clip(RoundedCornerShape(26.dp)).background(cs.primary)
                            .clickable(role = Role.Button, onClick = onAddFriend).padding(horizontal = 28.dp),
                            contentAlignment = Alignment.Center) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Outlined.PersonAdd, contentDescription = null, tint = cs.onPrimary, modifier = Modifier.size(20.dp))
                                Text("Add a friend", color = cs.onPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            }
                        }
                    }
                }
            }
        }
        held?.let { r ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { held = null },
                title = { Text(r.name) },
                text = {
                    Column {
                        if (r.unread > 0 && !r.isGroup) ChatAction("Mark as read") { chatViewModel.markChatRead(r.conversationID); held = null }
                        ChatAction("Clear chat") { confirm = r to "clear"; held = null }
                        ChatAction("Delete chat") { confirm = r to "delete"; held = null }
                        if (!r.isGroup) ChatAction("Remove friend", danger = true) { confirm = r to "remove"; held = null }
                    }
                },
                confirmButton = {},
                dismissButton = { androidx.compose.material3.TextButton(onClick = { held = null }) { Text("Cancel") } },
            )
        }
        confirm?.let { (r, what) ->
            val remove = what == "remove"
            val action = if (what == "clear") com.bitchat.android.mosh.ChatRemoval.CLEAR else com.bitchat.android.mosh.ChatRemoval.DELETE
            val (title, body, ok) = if (remove) Triple("Remove ${r.name}?",
                "They stop seeing where you are and stop getting your Help alerts. To be friends again you scan each other's codes.", "Remove")
                else com.bitchat.android.mosh.ChatRemovalCopy.of(action, r.name, when {
                    !r.isGroup -> com.bitchat.android.mosh.ChatRemovalCopy.Kind.PERSON
                    r.mutual -> com.bitchat.android.mosh.ChatRemovalCopy.Kind.GROUP
                    else -> com.bitchat.android.mosh.ChatRemovalCopy.Kind.LEFT_GROUP
                })
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { confirm = null },
                title = { Text(title) },
                text = { Text(body) },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = {
                        confirm = null
                        when {
                            remove -> friends.firstOrNull { it.peerID == r.peerID }?.let { f ->
                                MoshRuntime.removeFriend(context, f); friends = MoshRuntime.friends.friends()
                            }
                            // A group I'm out of: Delete removes it from this phone (as in its ⋮ menu).
                            r.isGroup && !r.mutual && action == com.bitchat.android.mosh.ChatRemoval.DELETE ->
                                com.bitchat.android.mosh.MoshGroups.store.delete(r.peerID)
                            r.isGroup -> {
                                com.bitchat.android.mosh.MoshGroups.clearChat(r.peerID)
                                if (action == com.bitchat.android.mosh.ChatRemoval.DELETE) chatViewModel.hideChat(r.hideKey)
                                else chatViewModel.showChat(r.hideKey)
                            }
                            action == com.bitchat.android.mosh.ChatRemoval.CLEAR -> chatViewModel.clearChat(r.conversationID, r.noiseKeyHex)
                            else -> chatViewModel.deleteChat(r.conversationID, r.noiseKeyHex)
                        }
                    }) { Text(ok, color = cs.error) }
                },
                dismissButton = { androidx.compose.material3.TextButton(onClick = { confirm = null }) { Text("Cancel") } },
            )
        }
        if (rows.isNotEmpty()) {
            AddFriendButton(Modifier.align(Alignment.BottomEnd), onAddFriend)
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
            noiseKeyHex = f.noiseKeyHex.lowercase(), hasMessages = c != null,
            hideKey = com.bitchat.android.mosh.HiddenChats.personKey(f.noiseKeyHex),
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
            at = g.lastAtMs, unread = g.unread, isGroup = true, sender = who, hasMessages = last != null,
            hideKey = com.bitchat.android.mosh.HiddenChats.groupKey(g.id), muted = g.muted)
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
private fun ChatAction(label: String, danger: Boolean = false, onClick: () -> Unit) {
    Text(label, fontSize = 17.sp, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp))
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ChatRowItem(r: ChatRow, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Chat options")
        .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (r.isGroup) GroupAvatar(r.name, r.peerID) else MoshAvatar(r.name, r.peerID, 52.dp)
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
                    r.isGroup && r.preview == null -> if (r.mutual) "Group made. Say hi." else "You're no longer in this group"
                    r.isGroup -> "${r.sender}: ${com.bitchat.android.mosh.MessageMarkup.preview(r.preview.orEmpty())}"
                    r.preview == null -> if (r.mutual) "Say hi" else "Waiting for them to add you"
                    r.outgoing -> "You: ${com.bitchat.android.mosh.MessageMarkup.preview(r.preview.orEmpty())}"
                    else -> com.bitchat.android.mosh.MessageMarkup.preview(r.preview.orEmpty())
                }
                Text(text, fontSize = 15.sp, color = if (r.preview == null && !r.mutual && !r.isGroup) amberText() else cs.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (r.unread > 0) {
                    Box(Modifier.heightIn(min = 22.dp).widthIn(min = 22.dp).clip(RoundedCornerShape(11.dp)).background(cs.secondary)
                        .padding(horizontal = 7.dp), contentAlignment = Alignment.Center) {
                        Text("${r.unread}", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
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
        is DeliveryStatus.Read -> Triple(Icons.Filled.DoneAll, cs.primary, "Seen")   // same green as in the chat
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
fun MoshPage(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.weight(1f)) { content() }
    }
}

/** What MoshGrid's internet route is doing right now, from the phone's network and the relay connections. */
enum class NetState(val title: String, val detail: String, val good: Boolean) {
    OFF("Internet off for MoshGrid", "Only Bluetooth is used. Turn Internet on below to reach friends who are far away.", false),
    OFFLINE("No internet on this phone", "No Wi-Fi or mobile data right now. Bluetooth still works; messages wait and go when signal returns.", false),
    NOT_ANSWERING("Internet is slow here", "Your phone shows signal, but messages aren't getting through. Bluetooth goes first; anything else waits and keeps trying.", false),
    CONNECTING("Connecting to the relay…", "The phone is online but MoshGrid hasn't reached a relay yet. Messages wait until it does.", false),
    BACKUP("Connected through a backup relay", "MoshGrid's own relay isn't reachable, so a public relay carries your locked messages.", true),
    CONNECTED("Connected to MoshGrid's relay", "Messages to friends far away go through now, locked so only they can read them.", true),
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

@Composable
private fun InternetStatus(internet: Boolean) {
    val s = rememberNetState(internet)
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(MoshShapes.Card).background(cs.surface).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.padding(top = 6.dp).size(12.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .background(if (s.good) MoshColors.Acid else if (s == NetState.CONNECTING) MoshColors.Amber else cs.outline))
        Column {
            Text(s.title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(s.detail, fontSize = 13.sp, color = cs.onSurfaceVariant)
        }
    }
}

/** Network: how messages are getting through right now, from what the app knows. */
@Composable
fun NetworkScreen(chatViewModel: ChatViewModel) {
    val cs = MaterialTheme.colorScheme
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = MoshRuntime.prefs
    val nearby by chatViewModel.connectedPeers.collectAsState()
    val relay = remember { runCatching { com.bitchat.android.nostr.NostrRelayManager.getInstance(context.applicationContext) }.getOrNull() }
    val relayUp by (relay?.isConnected ?: kotlinx.coroutines.flow.MutableStateFlow(false)).collectAsState()
    var bluetooth by remember { mutableStateOf(prefs.bluetooth) }
    var internet by remember { mutableStateOf(prefs.internet) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val net = rememberNetState(internet)
        MoshTile(when { net == NetState.NOT_ANSWERING -> "Internet is slow here"; internet && relayUp -> "Internet connected"; else -> "No internet route" },
            Modifier.fillMaxWidth().heightIn(min = 140.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${nearby.size}", fontSize = 64.sp, fontWeight = FontWeight.ExtraBold, color = cs.secondary, lineHeight = 64.sp)
                Text(if (nearby.size == 1) "phone nearby" else "phones nearby", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(bottom = 10.dp))
            }
            Text(if (nearby.isEmpty()) "No MoshGrid phones in Bluetooth range right now." else "They pass your messages along.",
                fontSize = 13.sp, color = cs.onSurfaceVariant)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MoshTile("Bluetooth", Modifier.weight(1f)) {
                Text(if (bluetooth) "On" else "Off", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
            }
            MoshTile("Internet", Modifier.weight(1f)) {
                Text(when { !internet -> "Off"; net == NetState.NOT_ANSWERING -> "Slow"; relayUp -> "On"; else -> "No signal" }, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
        InternetStatus(internet)
        Spacer(Modifier.height(4.dp))
        AtAGigRow()
        MoshSwitchRow("Bluetooth", "Phone to phone. No signal needed.", bluetooth) {
            bluetooth = it; prefs.bluetooth = it; com.bitchat.android.mosh.MoshNetworkGate.apply(context, prefs)
        }
        WifiAwareRow()
        MoshSwitchRow("Internet", if (internet) "Whenever there's signal." else "Off: nothing leaves your phone except over Bluetooth.", internet) {
            internet = it; prefs.internet = it; com.bitchat.android.mosh.MoshNetworkGate.apply(context, prefs)
        }
        Why("How do messages get through?", listOf(
            "Over Bluetooth, each MoshGrid phone passes messages on to the next, so they hop across the crowd.",
            "Wi-Fi Aware reaches MoshGrid phones further away than Bluetooth, without a Wi-Fi network or signal.",
            "With signal, they also go over the internet, locked so only your friend can read them.",
            "Anything that can't get through yet waits and is sent when a route appears.",
        ))
        FriendPathsSection()
    }
}

/** "Friends": how each mutual friend would be reached right now. Refreshes every 5 s while the screen is resumed. */
@Composable
private fun FriendPathsSection() {
    val cs = MaterialTheme.colorScheme
    var rows by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                try {
                    rows = withContext(Dispatchers.Default) {
                        val router = MessageRouter.tryGetInstance()
                        MoshRuntime.mutualFriends().map { f ->
                            val order = router?.let { PathChooser.order(it.linkSnapshot(f.peerID, f.noiseKeyHex)) } ?: emptyList()
                            f.displayName to PathLabels.label(order)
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
    Text("Friends", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = cs.onSurface)
    rows.forEach { (name, label) ->
        Box(Modifier.fillMaxWidth().heightIn(min = 44.dp), contentAlignment = Alignment.CenterStart) {
            Text("$name: $label", fontSize = 15.sp, color = cs.onSurfaceVariant)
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
    MoshSwitchRow("Wi-Fi Aware (longer range)", status, checked = supported && enabled, enabled = supported) { on ->
        setOn(on)
        if (on && !hasPermission) ask.launch(needed.toTypedArray())
    }
    if (supported && enabled && !hasPermission) {
        MoshActionRow("Allow Nearby Wi-Fi", "So MoshGrid can reach phones further away") { ask.launch(needed.toTypedArray()) }
    }
}

/** The pinned "From MoshGrid" row: the newest announcement's first line; opens all of them. */
@Composable
private fun OfficialRow(newest: com.bitchat.android.mosh.Announcements.Announcement, count: Int, onOpen: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).clickable(role = Role.Button, onClickLabel = "Open announcements", onClick = onOpen)
        .padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(MoshColors.Acid), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Campaign, contentDescription = null, tint = androidx.compose.ui.graphics.Color(0xFF0E0E10))
        }
        Column(Modifier.weight(1f)) {
            Text("From MoshGrid", fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(com.bitchat.android.mosh.MessageMarkup.preview(newest.text), fontSize = 14.sp, color = cs.onSurfaceVariant, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        Text(if (count == 1) "Official" else "Official · $count", fontSize = 12.sp, color = cs.onSurfaceVariant)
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

/** An announcement from MoshGrid's maker (1.6): one card at the top of Chats until dismissed. */
@Composable
private fun AnnouncementCard() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val a = com.bitchat.android.mosh.MoshAnnouncements.current.collectAsState().value ?: return
    val cs = MaterialTheme.colorScheme
    Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(MoshShapes.Card)
        .border(1.5.dp, MoshColors.Acid, MoshShapes.Card).background(cs.surface).padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("From MoshGrid", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = MoshColors.Acid)
            // Bullets, bold and links, drawn like a chat message.
            val palette = com.bitchat.android.ui.theme.LocalBitchatPalette.current
            val body = remember(a.text, cs.onSurface, cs.secondary) {
                com.bitchat.android.ui.formatPlainBody(a.text, palette, cs.onSurface, cs.secondary)
            }
            com.bitchat.android.core.ui.component.text.AnnotatedClickableText(
                text = body, annotationTags = listOf("url_click"),
                onAnnotationClick = { _, url -> runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }; true },
                style = androidx.compose.ui.text.TextStyle(fontSize = 15.sp, color = cs.onSurface))
            a.link?.let { link ->
                Text("Open", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = cs.primary,
                    modifier = Modifier.clickable(role = Role.Button) {
                        runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(link))) }
                    }.heightIn(min = 40.dp).padding(vertical = 10.dp))
            }
        }
        androidx.compose.material3.IconButton(onClick = { com.bitchat.android.mosh.MoshAnnouncements.dismiss(context) }, modifier = Modifier.size(44.dp)) {
            Icon(Icons.Filled.Close, contentDescription = "Dismiss announcement")
        }
    }
}
