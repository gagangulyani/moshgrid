package com.bitchat.android.ui.mosh

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import com.bitchat.android.mosh.BroadcastBook
import com.bitchat.android.mosh.Friend
import com.bitchat.android.mosh.MessageFriends
import com.bitchat.android.mosh.MoshRuntime
import com.bitchat.android.mosh.broadcastPicks
import com.bitchat.android.mosh.broadcastUnticked
import com.bitchat.android.mosh.BroadcastSends
import com.bitchat.android.mosh.broadcastMeta
import com.bitchat.android.mosh.notSentLine
import com.bitchat.android.ui.ChatViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    var picking by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    // "Not sent to Ben" after a send that did not reach everyone.
    var notice by remember { mutableStateOf<String?>(null) }
    // Bumped when a broadcast is recorded, so the history reloads at once.
    var version by remember { mutableIntStateOf(0) }
    LaunchedEffect(picked) { MoshRuntime.prefs.broadcastUnticked = broadcastUnticked(ids, picked) }

    if (picking) {
        androidx.activity.compose.BackHandler { picking = false }
        BroadcastPickScreen(friends, picked, onPicked = { picked = it }, onDone = { picking = false })
    } else {
        androidx.activity.compose.BackHandler(onBack = onBack)
        BroadcastScreen(friends, picked, draft, sending, notice, version,
            onDraft = { draft = it.take(280); notice = null }, onBack = onBack, onChange = { picking = true },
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
                                version++
                                if (draft.trim() == text) draft = ""
                            }
                            notice = notSentLine(chosen.filter { it.peerID in out.notSent }.map { it.displayName })
                        }
                    }
                }
            })
    }
}

/** Each sent broadcast with its meta line. Status comes from open chats, else from the stored messages. Off the main thread. */
private suspend fun historyRows(book: BroadcastBook): List<Pair<BroadcastBook.Broadcast, String>> {
    val list = book.recent()
    val ids = list.flatMap { it.ids.values }.toSet()
    val live = com.bitchat.android.services.AppStateStore.privateMessageStatuses(ids)
    val stored = com.bitchat.android.services.ConversationRepository.tryGetInstance()?.deliveryStatuses(ids - live.keys) ?: emptyMap()
    val time = SimpleDateFormat("HH:mm", Locale.getDefault())
    return list.map { b -> b to broadcastMeta(b, time.format(Date(b.sentAtMs))) { live[it] ?: stored[it] } }
}

/** B1: the recipients strip, my earlier broadcasts with how many got each, a note, and the message field. */
@Composable
fun BroadcastScreen(friends: List<Friend>, picked: Set<String>, draft: String, sending: Boolean, notice: String?, version: Int,
                    onDraft: (String) -> Unit, onBack: () -> Unit, onChange: () -> Unit, onSend: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val chosen = friends.filter { it.peerID in picked }
    val n = chosen.size
    // Reloaded at once when a broadcast is recorded, then every 2 s so "got it" follows the ticks.
    var history by remember { mutableStateOf<List<Pair<BroadcastBook.Broadcast, String>>>(emptyList()) }
    LaunchedEffect(version) {
        while (true) {
            history = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { historyRows(MoshRuntime.broadcasts) }
            kotlinx.coroutines.delay(2_000)
        }
    }

    Column(Modifier.fillMaxSize().background(cs.background).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Box(Modifier.size(42.dp).clip(CircleShape).background(MoshColors.Amber), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Campaign, null, tint = Color.Black, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f)) {
                Text("Broadcast", fontWeight = FontWeight.ExtraBold, fontSize = 19.sp, modifier = Modifier.semantics { heading() })
                Text("To $n of ${friends.size} friends", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MoshColors.Amber)
            }
        }
        // Who gets it: a few faces, the names, and Change.
        Row(Modifier.padding(horizontal = 12.dp).padding(top = 8.dp).fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(20.dp))
            .background(cs.surface).clickable(role = Role.Button, onClickLabel = "Change who gets it", onClick = onChange)
            .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.widthIn(min = 32.dp)) {
                chosen.take(5).forEachIndexed { i, f ->
                    Box(Modifier.offset(x = (i * 24).dp)) { MoshAvatar(f.displayName, f.peerID, 32.dp) }
                }
            }
            Spacer(Modifier.size(((minOf(n, 5).coerceAtLeast(1) - 1) * 24 + 10).dp))
            Text(if (n == 0) "Nobody ticked" else chosen.joinToString { it.displayName }, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text("Change", color = MoshColors.Cyan, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, modifier = Modifier.padding(start = 8.dp))
        }
        // My earlier broadcasts, newest at the bottom like a chat.
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), reverseLayout = true,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val newestFirst = history.reversed()
            items(newestFirst.size) { i ->
                val (b, meta) = newestFirst[i]
                val older = newestFirst.getOrNull(i + 1)?.first
                Column {
                    if (startsNewDay(older?.sentAtMs, b.sentAtMs)) DayPill(com.bitchat.android.mosh.DayLabels.label(b.sentAtMs))
                    SentBroadcast(b.text, meta)
                }
            }
        }
        Row(Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(cs.surface)
            .padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.Info, null, tint = MoshColors.Amber, modifier = Modifier.padding(top = 2.dp).size(18.dp))
            Text("Each friend gets this in their own chat with you. They see it's a broadcast, not who else got it.",
                fontSize = 14.sp, color = cs.onSurfaceVariant)
        }
        Column(Modifier.padding(horizontal = 12.dp).padding(top = 10.dp, bottom = 18.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val one = chosen.singleOrNull()?.displayName
            val label = if (one != null) "Message to $one" else "Message to $n friends"
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = MoshColors.Amber)
            BasicTextField(draft, onDraft, modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp).semantics { contentDescription = label },
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, color = cs.onSurface), minLines = 3, maxLines = 5,
                cursorBrush = SolidColor(MoshColors.Amber),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(cs.surface)
                        .border(2.dp, MoshColors.Amber, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 12.dp)) {
                        if (draft.isEmpty()) Text("e.g. Leaving at 11, meet at the gate", fontSize = 17.sp, color = cs.onSurfaceVariant)
                        inner()
                    }
                })
            if (notice != null) {
                Text(notice, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = cs.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            val canSend = draft.isNotBlank() && n > 0 && !sending
            Row(Modifier.fillMaxWidth().height(56.dp).clip(MoshShapes.Pill)
                .background(if (canSend) MoshColors.Amber else MoshColors.Amber.copy(alpha = 0.35f))
                .clickable(enabled = canSend, role = Role.Button, onClick = onSend),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.Send, null, tint = Color.Black, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(if (one != null) "Send to $one" else "Send to $n friends", color = Color.Black, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            }
        }
    }
}

@Composable
private fun SentBroadcast(text: String, meta: String) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Column(Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(18.dp)).background(broadcastWash())
            .border(1.dp, broadcastEdge(), RoundedCornerShape(18.dp)).padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // Same drawing as chat bubbles: bullets, bold, links you can tap.
            val context = androidx.compose.ui.platform.LocalContext.current
            val cs = MaterialTheme.colorScheme
            val palette = com.bitchat.android.ui.theme.LocalBitchatPalette.current
            val body = androidx.compose.runtime.remember(text, cs.onSurface, cs.secondary) {
                com.bitchat.android.ui.formatPlainBody(text, palette, cs.onSurface, cs.secondary)
            }
            com.bitchat.android.core.ui.component.text.AnnotatedClickableText(
                text = body, annotationTags = listOf("url_click"),
                onAnnotationClick = { _, url -> runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }; true },
                style = androidx.compose.ui.text.TextStyle(fontSize = 16.sp, lineHeight = 21.sp, color = cs.onSurface))
            Text(meta, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.End))
        }
    }
}

/** B2: Everyone, Nobody, one chip per group, then each friend with a tick. The picks are remembered for next time. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BroadcastPickScreen(friends: List<Friend>, picked: Set<String>, onPicked: (Set<String>) -> Unit, onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val all = remember(friends) { friends.map { it.peerID }.toSet() }
    // Each open group, as the mutual friends in it.
    val groups = remember(friends) {
        if (!com.bitchat.android.mosh.MoshGroups.isInitialised) emptyList() else {
            val byKey = friends.associateBy { it.noiseKeyHex.lowercase() }
            com.bitchat.android.mosh.MoshGroups.store.groups.value.filter { !it.closed }.mapNotNull { g ->
                val members = g.roster.members.mapNotNull { byKey[it.noiseKeyHex.lowercase()]?.peerID }.toSet()
                members.takeIf { it.isNotEmpty() }?.let { g.roster.name to it }
            }
        }
    }
    // How each friend would be reached right now, as on the Network page.
    var reach by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    LaunchedEffect(friends) {
        reach = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val router = com.bitchat.android.services.MessageRouter.tryGetInstance()
            friends.associate { f ->
                val order = router?.let { com.bitchat.android.services.PathChooser.order(it.linkSnapshot(f.peerID, f.noiseKeyHex)) } ?: emptyList()
                f.peerID to com.bitchat.android.mosh.PathLabels.reach(order)
            }
        }
    }
    Column(Modifier.fillMaxSize().background(cs.background).padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 20.dp)
        .navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onClick = onDone, modifier = Modifier.size(48.dp).clip(CircleShape).background(cs.surface)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("Who gets it", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f).semantics { heading() })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PickChip("Everyone", picked == all && all.isNotEmpty()) { onPicked(all) }
            PickChip("Nobody", picked.isEmpty()) { onPicked(emptySet()) }
            groups.forEach { (name, members) -> PickChip(name, picked == members) { onPicked(members) } }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.Bottom) {
            Text("${picked.size} of ${friends.size} ticked", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, modifier = Modifier.weight(1f))
            Text("Remembered for next time", fontSize = 13.sp, color = cs.onSurfaceVariant)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cs.surface)
            .verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
            friends.forEach { f ->
                val on = f.peerID in picked
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .toggleable(value = on, role = Role.Checkbox) { onPicked(if (it) picked + f.peerID else picked - f.peerID) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MoshAvatar(f.displayName, f.peerID, 40.dp)
                    Column(Modifier.weight(1f)) {
                        Text(f.displayName, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        reach[f.peerID]?.let { Text(it, fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1) }
                    }
                    Checkbox(checked = on, onCheckedChange = null,
                        colors = CheckboxDefaults.colors(checkedColor = MoshColors.Amber, checkmarkColor = Color.Black))
                }
            }
        } }
        Box(Modifier.fillMaxWidth().height(56.dp).clip(MoshShapes.Pill).background(MoshColors.Amber)
            .clickable(role = Role.Button, onClick = onDone), contentAlignment = Alignment.Center) {
            Text(if (picked.size == 1) "Done · 1 friend" else "Done · ${picked.size} friends", color = Color.Black, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
        }
    }
}

@Composable
private fun PickChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.heightIn(min = 48.dp).clip(MoshShapes.Pill)
        .background(if (selected) broadcastWash() else Color.Transparent)
        .border(1.5.dp, if (selected) MoshColors.Amber else cs.outline, MoshShapes.Pill)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        Text(label, color = if (selected) MoshColors.Amber else cs.onSurface,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Bold, fontSize = 15.sp)
    }
}
