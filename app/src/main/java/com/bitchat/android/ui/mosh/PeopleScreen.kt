package com.bitchat.android.ui.mosh

import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Info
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/** People who want to be friends, as rows at the top of Chats: the newest three, then the way to the rest. */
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

/** Board Requests: every waiting request, newest first. Its title says how many ([requestsTitle]). */
internal fun requestsTitle(n: Int) = when (n) { 0 -> "Friend requests"; 1 -> "1 wants to be friends"; else -> "$n want to be friends" }

@Composable
fun RequestsPage(onWhatShared: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val requests by MoshInvites.requests.collectAsState()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (requests.isEmpty()) Text("No requests right now.", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        else Column(Modifier.fillMaxWidth().clip(MoshShapes.Card).background(cs.surface).padding(horizontal = 14.dp, vertical = 6.dp)) {
            requests.sortedByDescending { it.atMs }.forEach { androidx.compose.runtime.key(it.noiseKeyHex) { RequestRow(it) } }
        }
        // Board Requests: the one rule, under the list.
        Text("Friends can see where you are. Accept only people you know.", fontSize = 15.sp, color = cs.onSurfaceVariant)
        InfoLink("What does adding back share?", onWhatShared)
    }
}

/**
 * Add a friend (1.8, plan W6.1): the one page every "Add a friend", scan icon and "my code" opens. Two tabs:
 * My code (to scan when together, then my link to send) and Scan (any MoshGrid code, or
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
            PillButton("Paste a link", primary = false, icon = Icons.Outlined.ContentPaste) { pasteInvite(context) }
        }
        else MyCodeTab(code, name, MoshRuntime.prefs.internet, invite, onWhatShared, onSocials)
    }
}

/** Add a friend's My code tab: my code for a friend next to me, then my link for one who isn't. */
@Composable
internal fun MyCodeTab(code: String?, name: String, internetOn: Boolean, invite: InviteActions, onWhatShared: () -> Unit, onSocials: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        FullBrightness()
        CodeCard(code, name, emptyList(), codeSize = 196.dp, what = "Your friend code")
        Text("Together? Scan each other's code.", fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        PillButton("Share invite link", primary = true, icon = Icons.Outlined.Share, onClick = invite.share)
        PillButton("Copy link", primary = false, icon = Icons.Outlined.ContentCopy, onClick = invite.copy)
        InviteLinkNote(internetOn, invite.renew)
        InfoLink("What can friends see?", onWhatShared)
        // Until the Friend / Socials switch (6.2): the way to Swap socials, which had its own tab before 1.9.
        PillButton("Swap socials with someone new", primary = false, icon = Icons.Outlined.QrCode, onClick = onSocials)
    }
}

/** More info: what friends get, what they never get, and what you control. */
@Composable
fun WhatFriendsSeePage(onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SeeCard("Friends get", cs.primary, true, listOf("Where you are, on Find", "Your calls for help, always with your place", "Meeting points you set", "Your name, photo, messages and rings"))
        SeeCard("Never", cs.onSurfaceVariant, false, listOf("Your phone number or contacts", "Your chats with anyone else", "Anything once you remove them"))
        Column(Modifier.fillMaxWidth().clip(MoshShapes.Card).background(cs.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("You're in control", color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
            listOf("Pause your location for one friend, any time.", "Remove a friend from their profile.",
                "Make a new link and the old ones stop working.").forEach { Text(it, fontSize = 16.sp, color = cs.onSurfaceVariant) }
        }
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
    Row(Modifier.clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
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
                .selectable(selected = on, role = Role.Tab) { onChange(isRight) }, contentAlignment = Alignment.Center) {
                Text(label, fontWeight = if (on) FontWeight.ExtraBold else FontWeight.Bold, fontSize = 15.sp,
                    color = if (on) cs.onPrimary else cs.onSurface)
            }
        }
    }
}
