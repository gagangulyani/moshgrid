package com.bitchat.android.ui.mosh

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.FriendStatus
import com.bitchat.android.mosh.MoshInvites
import com.bitchat.android.mosh.MoshRuntime
import com.bitchat.android.ui.ChatViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.getAndUpdate

/**
 * Asks the shell to open the one Add a friend page once (setup's "We're together, scan codes": on its Scan
 * tab). The value is the tab: true = Scan, false = my code, null = nothing asked.
 */
object PeopleRequests {
    val openFriendCode = kotlinx.coroutines.flow.MutableStateFlow<Boolean?>(null)

    fun openAddFriend(scan: Boolean) { openFriendCode.value = scan }

    /** The pending ask (and clears it): true = open on Scan. */
    fun take(): Boolean? = openFriendCode.getAndUpdate { null }
}

/**
 * The Friends tab: requests first, then your friends. Help is in the top bar, Add a friend floats.
 * Mockup: canvas "MoshGrid People hub", board 1.
 */
@Composable
fun PeopleScreen(
    helpOn: Boolean, onHelp: () -> Unit, onAddFriend: () -> Unit, onSeeAllRequests: () -> Unit, onOpenFriend: (String) -> Unit,
    onBroadcast: () -> Unit, onLocation: () -> Unit, banners: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val requests by MoshInvites.requests.collectAsState()
    var friends by remember { mutableStateOf(MoshRuntime.friends.friends()) }
    var paused by remember { mutableStateOf(MoshRuntime.prefs.pausedFriends) }
    var sharing by remember { mutableStateOf(MoshRuntime.prefs.shareLocation) }
    LaunchedEffect(Unit) { while (true) { delay(3_000); friends = MoshRuntime.friends.friends(); paused = MoshRuntime.prefs.pausedFriends; sharing = MoshRuntime.prefs.shareLocation } }
    val mutual = friends.count { it.status == FriendStatus.FRIEND }
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        MoshTitle("Friends") { HelpButton(helpOn, onClick = onHelp) }
        banners()
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = if (friends.isEmpty()) 24.dp else ADD_FRIEND_ROOM),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (requests.isNotEmpty() && friends.isEmpty()) item {
                Column(Modifier.fillMaxWidth().clip(MoshShapes.Card).background(cs.surface).padding(vertical = 4.dp)) { WaitingRequests(requests, onSeeAllRequests) }
            }
            // With words while there is nobody yet; after that it floats at the bottom right.
            if (friends.isEmpty()) item {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(MoshShapes.Pill).background(cs.primary)
                    .clickable(role = Role.Button, onClick = onAddFriend), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center) {
                    Icon(Icons.Filled.Add, null, tint = cs.onPrimary)
                    Spacer(Modifier.size(8.dp))
                    Text("Add a friend", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = cs.onPrimary)
                }
            }
            if (friends.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("No friends yet", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                    Text("Find and Alerts only work with friends. Add your crew before the gig, while you have signal.",
                        fontSize = 15.sp, color = cs.onSurfaceVariant)
                    val context = androidx.compose.ui.platform.LocalContext.current
                    Text("Got an invite link? Paste it", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = cs.primary,
                        modifier = Modifier.clip(MoshShapes.Pill).clickable(role = Role.Button) { pasteInvite(context) }
                            .padding(vertical = 10.dp))
                }
            } else {
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.Bottom) {
                        Text("Your friends", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                        Text("Alert reaches $mutual of ${friends.size}", fontSize = 14.sp, fontWeight = FontWeight.Bold,
                            color = if (mutual < friends.size) amberText() else cs.onSurfaceVariant)
                    }
                }
                // The switch on the Location page, where its effect shows.
                if (!sharing) item {
                    Row(Modifier.fillMaxWidth().clip(MoshShapes.Card).background(cs.surface).clickable(role = Role.Button, onClick = onLocation)
                        .heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Your location is off for everyone", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text("Turn on", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = cs.primary)
                    }
                }
                if (friends.size > SEARCH_FROM) item { MoshSearch("Search friends", query, { query = it }) }
                item {
                    Column(Modifier.fillMaxWidth().clip(MoshShapes.Card).background(cs.surface).padding(vertical = 4.dp)) {
                        WaitingRequests(requests, onSeeAllRequests)
                        friends.filter { query.isBlank() || it.displayName.contains(query.trim(), ignoreCase = true) }.forEach { f ->
                            val waiting = f.status == FriendStatus.WAITING_FOR_THEM
                            Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Open") { onOpenFriend(f.peerID) }
                                .padding(horizontal = 14.dp, vertical = 9.dp).heightIn(min = 44.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                MoshAvatar(f.displayName, f.peerID, 40.dp)
                                Column(Modifier.weight(1f)) {
                                    Text(f.displayName, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1)
                                    Text(when {
                                        waiting -> "Waiting for them to add you"
                                        !sharing || f.peerID in paused -> "Not sharing your location"
                                        else -> "Sees your location"
                                    }, fontSize = 13.sp, color = if (waiting) amberText() else cs.onSurfaceVariant, maxLines = 1)
                                }
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = cs.onSurfaceVariant)
                            }
                        }
                    }
                }
                if (mutual > 1) item {
                    PeopleRow(Icons.Outlined.Campaign, MoshColors.Amber, "Message everyone", "One message, to everyone you tick", null, onBroadcast,
                        iconBg = broadcastWash())
                }
            }
            item {
                PeopleRow(Icons.Outlined.Share, cs.primary, "Share MoshGrid", "Send the app to anyone. Nobody is added as a friend.", null,
                    { shareMoshGrid(context) })
            }
        }
    }
    if (friends.isNotEmpty()) AddFriendButton(Modifier.align(Alignment.BottomEnd), onAddFriend)
    }
}

/** People who want to be friends, as rows at the top of the friends list: the newest three, then the way to the rest. */
@Composable
internal fun WaitingRequests(requests: List<com.bitchat.android.mosh.InviteRequest>, onSeeAll: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    requests.sortedByDescending { it.atMs }.take(SHOWN_REQUESTS).forEach { r ->
        androidx.compose.runtime.key(r.noiseKeyHex) { Box(Modifier.padding(horizontal = 14.dp)) { RequestRow(r) } }
    }
    if (requests.size > SHOWN_REQUESTS) Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onSeeAll).heightIn(min = 48.dp)
        .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("See all ${requests.size} requests", color = cs.secondary, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = cs.secondary)
    }
}

private const val SHOWN_REQUESTS = 3

@Composable
private fun PeopleRow(icon: ImageVector, tint: Color, title: String, line: String, trailing: String?, onClick: () -> Unit,
                      iconBg: Color? = null) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(MoshShapes.Card).background(cs.surface).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(iconBg ?: cs.surfaceVariant), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(line, fontSize = 13.sp, color = cs.onSurfaceVariant)
        }
        if (trailing != null) Text(trailing, fontSize = 13.sp, color = cs.onSurfaceVariant)
    }
}

/** Board 1a: every waiting request, newest first. */
@Composable
fun RequestsPage(onWhatShared: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val requests by MoshInvites.requests.collectAsState()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Newest first. Only add back people you know.", fontSize = 15.sp, color = cs.onSurfaceVariant)
        if (requests.isEmpty()) Text("No requests right now.", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        else Column(Modifier.fillMaxWidth().clip(MoshShapes.Card).background(cs.surface).padding(horizontal = 14.dp, vertical = 6.dp)) {
            requests.sortedByDescending { it.atMs }.forEach { RequestRow(it) }
        }
        InfoLink("What does adding back share?", onWhatShared)
    }
}

/**
 * Add a friend (1.8, plan W6.1): the one page every "Add a friend", scan icon and "my code" opens. Two tabs:
 * My code (share my invite link first, then my code to scan, then text a contact) and Scan (any MoshGrid code, or
 * paste a link). Replaces 1.6's "Not together yet?" / "Standing together?" page.
 */
@Composable
fun FriendCodePage(chatViewModel: ChatViewModel, startWithScan: Boolean, onWhatShared: () -> Unit, onSocials: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var scanning by rememberSaveable { mutableStateOf(startWithScan) }
    val name = chatViewModel.nickname.collectAsState().value
    var code by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(name) {
        // A code works for 5 minutes, so one left on screen is made again.
        while (true) {
            code = withContext(Dispatchers.IO) { runCatching { chatViewModel.buildMyQRString(name, chatViewModel.getCurrentNpub()) }.getOrNull() }
            delay(120_000)
        }
    }
    val invite = rememberInviteActions()
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal = 16.dp)) { TwoWayTabs("My code", "Scan", scanning) { scanning = it } }
        Spacer(Modifier.height(12.dp))
        if (scanning) ScanAnyCode(chatViewModel, onShowMine = { scanning = false }) {
            Text("Got a link? Paste it", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = cs.primary,
                modifier = Modifier.clip(MoshShapes.Pill).clickable(role = Role.Button) { pasteInvite(context) }
                    .heightIn(min = 44.dp).padding(vertical = 10.dp))
        }
        else MyCodeTab(code, name, MoshRuntime.prefs.internet, invite, onWhatShared, onSocials)
    }
}

/** Add a friend's My code tab: Share invite link first (not together), my code (together), then Text a contact. */
@Composable
internal fun MyCodeTab(code: String?, name: String, internetOn: Boolean, invite: InviteActions, onWhatShared: () -> Unit,
                       onSocials: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        FullBrightness()
        PillButton("Share invite link", primary = true, icon = Icons.Outlined.Share, onClick = invite.share)
        CodeCard(code, name, emptyList(), what = "Your friend code", badge = "FRIEND CODE")
        Text("Together? They scan this, you scan theirs. Not together? Share your link.", fontSize = 15.sp,
            color = cs.onSurfaceVariant)
        PillButton("Text a contact", primary = false, icon = Icons.Outlined.Sms, onClick = invite.textContact)
        PillButton("Copy invite link", primary = false, icon = Icons.Outlined.ContentCopy, onClick = invite.copy)
        InviteLinkNote(internetOn, invite.renew)
        Row(Modifier.fillMaxWidth().clip(MoshShapes.Tile).background(cs.surface).padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.Info, null, tint = MoshColors.Amber)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Crew only. Shares where you are.", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                InfoLink("What can friends see?", onWhatShared)
            }
        }
        Text("Meeting someone new? Swap socials instead", color = readableOn(cs.background, MoshColors.Pink), fontWeight = FontWeight.Bold, fontSize = 15.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally).clickable(role = Role.Button, onClick = onSocials).heightIn(min = 44.dp).padding(vertical = 12.dp))
    }
}

/** More info: what friends get, what they never get, and what you control. */
@Composable
fun WhatFriendsSeePage(onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SeeCard("Friends get", MoshColors.Acid, true, listOf("Where you are, on Find", "Your Help alerts", "Meeting points you drop", "Your rings, if you allow them"))
        SeeCard("Never", cs.onSurfaceVariant, false, listOf("Your phone number or contacts", "Your chats with anyone else", "Anything once you remove them"))
        Column(Modifier.fillMaxWidth().clip(MoshShapes.Card).background(cs.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("You're in control", color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
            listOf("Pause your location for one friend, any time.", "Remove a friend from their profile.",
                "Invite links stop within 7 days, or stop them now.").forEach { Text(it, fontSize = 16.sp, color = cs.onSurfaceVariant) }
        }
        StopOldLinksButton()
        PillButton("Got it", primary = true, onClick = onDone)
    }
}

@Composable
private fun SeeCard(title: String, color: Color, yes: Boolean, lines: List<String>) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(MoshShapes.Card).background(cs.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, color = color, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
        lines.forEach { l ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(if (yes) Icons.Filled.Check else Icons.Filled.Close, null, tint = color, modifier = Modifier.size(20.dp))
                Text(l, fontSize = 16.sp)
            }
        }
    }
}

@Composable
private fun InfoLink(label: String, onClick: () -> Unit) {
    Row(Modifier.clickable(role = Role.Button, onClick = onClick).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(Icons.Outlined.Info, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
        Text(label, color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
private fun TwoWayTabs(left: String, right: String, rightOn: Boolean, onChange: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(52.dp).clip(MoshShapes.Pill).background(cs.surface).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(left to false, right to true).forEach { (label, isRight) ->
            val on = rightOn == isRight
            Box(Modifier.weight(1f).fillMaxSize().clip(MoshShapes.Pill).background(if (on) cs.primary else Color.Transparent)
                .clickable(role = Role.Tab) { onChange(isRight) }, contentAlignment = Alignment.Center) {
                Text(label, fontWeight = if (on) FontWeight.ExtraBold else FontWeight.Bold, fontSize = 15.sp,
                    color = if (on) cs.onPrimary else cs.onSurface)
            }
        }
    }
}
