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
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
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
 * Add a friend and Swap socials, one page (1.9, boards AddFriend, SendLink, SwapSocials): a Friend / Socials switch,
 * each with my code, what it gives away, and "Scan their code". One scanner takes every MoshGrid code (board Scan).
 * Back from the scanner returns here; Back from here closes the page.
 */
@Composable
fun FriendCodePage(chatViewModel: ChatViewModel, startWithScan: Boolean, startSocials: Boolean, onBack: () -> Unit,
                   onWhatShared: () -> Unit, onMyLinks: () -> Unit, onPeopleMet: () -> Unit) {
    val context = LocalContext.current
    var scanning by rememberSaveable { mutableStateOf(startWithScan) }
    var socials by rememberSaveable { mutableStateOf(startSocials) }
    val name = chatViewModel.nickname.collectAsState().value
    if (scanning) {
        MoshPage("Scan", { scanning = false }) {
            ScanAnyCode(chatViewModel, onShowMine = { scanning = false }) {
                PillButton("Paste a link", primary = false, icon = Icons.Outlined.ContentPaste) { pasteInvite(context) }
            }
        }
        return
    }
    MoshPage(if (socials) "Swap socials" else "Add a friend", onBack, action = {
        if (socials) androidx.compose.material3.TextButton(onClick = onPeopleMet, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("People I met", fontWeight = FontWeight.Bold)
        }
    }) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.padding(horizontal = 16.dp)) { TwoWayTabs("Friend", "Socials", socials) { socials = it } }
            Spacer(Modifier.height(12.dp))
            if (socials) SocialsTab(name, onMyLinks = onMyLinks, onScan = { scanning = true })
            else {
                var code by remember { mutableStateOf<String?>(null) }
                LaunchedEffect(name) {
                    // A code works for 5 minutes, so one left on screen is made again.
                    while (true) {
                        code = withContext(Dispatchers.IO) { runCatching { chatViewModel.buildMyQRString(name, chatViewModel.getCurrentNpub()) }.getOrNull() }
                        delay(120_000)
                    }
                }
                MyCodeTab(code, name, MoshRuntime.prefs.internet, rememberInviteActions(), onWhatShared, onScan = { scanning = true })
            }
        }
    }
}

/** The Friend side: my code for a friend next to me, what friends get, Scan their code, or my link for one who isn't. */
@Composable
internal fun MyCodeTab(code: String?, name: String, internetOn: Boolean, invite: InviteActions, onWhatShared: () -> Unit, onScan: () -> Unit) {
    var sendLink by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        FullBrightness()
        CodeCard(code, name, emptyList(), codeSize = 196.dp, what = "Your friend code")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Friends can see where you are", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("What exactly?", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.clickable(role = Role.Button, onClick = onWhatShared).heightIn(min = 48.dp).padding(vertical = 14.dp))
        }
        PillButton("Scan their code", primary = true, icon = Icons.Outlined.QrCodeScanner, onClick = onScan)
        PillButton("Send a link instead", primary = false, icon = Icons.Outlined.Link) { sendLink = true }
    }
    if (sendLink) SendLinkSheet(internetOn, invite, onDismiss = { sendLink = false })
}

/** Board SendLink: what a link does, then Send it or Make a new link. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun SendLinkSheet(internetOn: Boolean, invite: InviteActions, onDismiss: () -> Unit) {
    com.bitchat.android.core.ui.component.sheet.BitchatBottomSheet(onDismissRequest = onDismiss) {
        SendLinkBody(internetOn, invite, onDismiss)
    }
}

@Composable
internal fun SendLinkBody(internetOn: Boolean, invite: InviteActions, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Your link", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Text("Whoever opens it can ask to be friends. A new link stops the old one.", fontSize = 16.sp, color = cs.onSurfaceVariant)
            if (!internetOn) Text("Invites need Internet on, for both of you.", fontSize = 13.sp, color = amberText())
            PillButton("Send it", primary = true, icon = Icons.Outlined.Share) { onDismiss(); invite.share() }
            PillButton("Make a new link", primary = false, icon = Icons.Outlined.Refresh) { onDismiss(); invite.renew() }
            Spacer(Modifier.height(8.dp))
        }
}

/** Board WhatTheySee: what friends see, and what they never see. */
@Composable
fun WhatFriendsSeePage(onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SeeCard("They see", cs.primary, true, listOf(
            "Where you are" to "You can switch it off. Calling for help always shows it",
            "Your name and photo" to null,
            "Your battery" to "So they know why you went quiet"))
        SeeCard("They never see", cs.onSurfaceVariant, false, listOf("Your phone number or contacts" to null, "Your other chats" to null))
        PillButton("Got it", primary = true, onClick = onDone)
    }
}

@Composable
private fun SeeCard(title: String, color: Color, yes: Boolean, lines: List<Pair<String, String?>>) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(MoshShapes.Card).background(cs.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, color = color, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
        lines.forEach { (l, sub) ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(if (yes) Icons.Filled.Check else Icons.Filled.Close, null, tint = color, modifier = Modifier.size(20.dp))
                Column {
                    Text(l, fontSize = 16.sp)
                    if (sub != null) Text(sub, fontSize = 14.sp, color = cs.onSurfaceVariant)
                }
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
