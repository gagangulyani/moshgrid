package com.bitchat.android.ui.mosh

import androidx.compose.foundation.layout.navigationBarsPadding
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.ui.semantics.heading
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.bitchat.android.mosh.MoshMonitor
import com.bitchat.android.mosh.MoshRuntime
import com.bitchat.android.ui.ChatViewModel

/** Pages opened from home (⋮ menu, network button, You), shown full screen with a back arrow. */
private enum class Page { FRIEND_CODE, REQUESTS, WHAT_SHARED, SOCIALS, NETWORK, LOCATION, MAPS, PROBLEMS, PREFERENCES, ANNOUNCEMENTS, REPORT, ABOUT, LINKS, MET, BROADCAST }

/** How loud an in-app banner is: Help is solid red, problems are amber, the rest are plain tiles. */
private enum class Tone { HELP, WARN, INFO }

/**
 * MoshGrid's top level: first-run setup, then Chats as home, and a bottom bar of four equal tabs
 * (Chats, Find, Share, You). Find has the Ask for help bar above the bottom bar.
 */
@Composable
fun MoshShell(chatViewModel: ChatViewModel, openFind: Pair<String, Long>? = null, openGroup: Pair<String, Long>? = null,
              openFriends: Long? = null, askTurnOff: Long? = null) {
    val prefs = MoshRuntime.prefs
    val wipes by MoshRuntime.wipes.collectAsState()
    var onboarded by remember(wipes) { mutableStateOf(prefs.onboardingDone) }
    if (!onboarded) {
        MoshOnboarding(prefs, chatViewModel.nickname.collectAsState().value, onName = { chatViewModel.setNickname(it) }) { onboarded = true }
        return
    }
    var tab by remember { mutableStateOf(HomeTab.CHATS) }
    var page by remember { mutableStateOf<Page?>(null) }
    // Add a friend (1.8: one page, FRIEND_CODE): open on the scanner (true) or on my code. Back closes it, so you land
    // where you opened it. "What friends can see" returns to [whatFrom].
    var codeScan by remember { mutableStateOf(false) }
    var whatFrom by remember { mutableStateOf<Page?>(null) }
    val addFriend = { codeScan = false; page = Page.FRIEND_CODE }
    // The one profile page, over everything (from Friends, a chat header or Find).
    var profileOpen by remember { mutableStateOf<String?>(null) }
    // Safety code page, over the profile.
    var safetyFor by remember { mutableStateOf<String?>(null) }
    // Groups: the open chat, its info page, and the new-group page.
    var groupOpen by remember { mutableStateOf<String?>(null) }
    var groupInfo by remember { mutableStateOf(false) }
    var groupCompass by remember { mutableStateOf(false) }
    LaunchedEffect(groupOpen) { groupCompass = false }
    var newGroup by remember { mutableStateOf(false) }
    LaunchedEffect(openGroup) { if (openGroup != null) { groupOpen = openGroup.first; groupInfo = false; page = null } }
    var showHelp by remember { mutableStateOf(false) }
    var helpList by remember { mutableStateOf(false) }
    // "Turn off MoshGrid?" (You page, Chats ⋮ menu, or the service notification's Turn off).
    var turnOffAsk by remember { mutableStateOf(false) }
    LaunchedEffect(askTurnOff) { if (askTurnOff != null) turnOffAsk = true }
    // "What's new" once after an update (1.6), never on a fresh install.
    var whatsNew by remember { mutableStateOf<com.bitchat.android.mosh.Changes.Version?>(null) }
    val shellContext = LocalContext.current
    LaunchedEffect(Unit) {
        val prefs = shellContext.getSharedPreferences("moshgrid_whats_new", android.content.Context.MODE_PRIVATE)
        val current = appVersion(shellContext)
        // Phones coming from 1.5 or older never wrote "seen": an app updated since it was installed counts as an update.
        val updated = runCatching { shellContext.packageManager.getPackageInfo(shellContext.packageName, 0).let { it.lastUpdateTime > it.firstInstallTime } }
            .getOrDefault(false)
        val lastSeen = prefs.getString("seen", null) ?: if (updated) "older" else null
        if (com.bitchat.android.mosh.Changes.showAfterUpdate(lastSeen, current))
            whatsNew = com.bitchat.android.mosh.Changes.find(com.bitchat.android.mosh.Changes.load(shellContext), current)
        prefs.edit().putString("seen", com.bitchat.android.mosh.Changes.plain(current)).apply()
    }
    val goPeople = { showHelp = false; page = null; groupOpen = null; tab = HomeTab.PEOPLE }
    LaunchedEffect(openFriends) { if (openFriends != null) goPeople() }
    // After I add someone (1.7.5): Chats, with them highlighted. Not on a later recomposition of an old add.
    val justAdded by com.bitchat.android.mosh.JustAdded.added.collectAsState()
    LaunchedEffect(justAdded?.seq) { if (justAdded != null) { showHelp = false; page = null; groupOpen = null; tab = HomeTab.CHATS } }
    val openCode by PeopleRequests.openFriendCode.collectAsState()
    LaunchedEffect(openCode) { if (openCode) { PeopleRequests.openFriendCode.value = false; tab = HomeTab.PEOPLE; codeScan = false; page = Page.FRIEND_CODE } }
    // Friend to focus on Find, from a tapped Help notification. Cleared when Find is opened by hand.
    var findFocus by remember { mutableStateOf(openFind?.first) }
    // Bumped whenever a banner asks Find to open on someone, so Find refocuses even if already open.
    var findRequest by remember { mutableStateOf(0) }
    LaunchedEffect(openFind) {
        if (openFind != null) { findFocus = openFind.first; showHelp = false; page = null; tab = HomeTab.FIND }
    }
    var findMeeting by remember { mutableStateOf(false) }
    // The app icon shortcut and socials links (https://moshgrid.vercel.app/s#…) open Swap socials.
    val shareRequest by com.bitchat.android.mosh.MoshSocials.shareRequests.collectAsState()
    val openedCard by com.bitchat.android.mosh.MoshSocials.opened.collectAsState()
    val goShare = { showHelp = false; groupOpen = null; tab = HomeTab.PEOPLE; page = Page.SOCIALS }
    LaunchedEffect(shareRequest) { if (shareRequest != 0L) goShare() }
    LaunchedEffect(openedCard) { if (openedCard != null) goShare() }
    // 1.8: "Alert friends" from the app icon or the Quick Settings tile: the Alert screen over everything.
    val alertRequest by com.bitchat.android.mosh.AlertShortcut.requests.collectAsState()
    LaunchedEffect(alertRequest) {
        if (alertRequest == 0L) return@LaunchedEffect
        com.bitchat.android.mosh.AlertShortcut.taken()
        chatViewModel.hidePrivateChatSheet(); chatViewModel.endPrivateChat()
        profileOpen = null; showHelp = true
    }
    val help by MoshRuntime.store.activeHelp.collectAsState()
    var hiddenHelp by remember { mutableStateOf(emptyMap<String, Long>()) }
    val context = LocalContext.current
    var clockNow by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); clockNow = System.currentTimeMillis() } }
    val showVerification by chatViewModel.showVerificationSheet.collectAsState()
    val chatPeer by chatViewModel.privateChatSheetPeer.collectAsState()

    // Back closes Help, then a page, then returns to Chats, and only then leaves the app.
    androidx.activity.compose.BackHandler(enabled = showHelp || page != null || tab != HomeTab.CHATS) {
        when {
            showHelp -> showHelp = false
            page != null -> page = null
            else -> { findFocus = null; findMeeting = false; tab = HomeTab.CHATS }
        }
    }

    // Our own Help: easy to forget it is still on after closing the Help screen.
    var ownHelpOn by remember { mutableStateOf(MoshRuntime.help.activeAlertId != null) }
    LaunchedEffect(showHelp) { while (true) { ownHelpOn = MoshRuntime.help.activeAlertId != null; kotlinx.coroutines.delay(2_000) } }

    val goFind: (String?, Boolean) -> Unit = { peer, meeting ->
        findFocus = peer; findMeeting = meeting; findRequest++; page = null; tab = HomeTab.FIND
    }
    val banners: @Composable () -> Unit = {
        if (ownHelpOn && tab != HomeTab.FIND) {
            Banner("Your alert is on", "Friends get an alert every minute or two.", Tone.HELP, action = "Open") { showHelp = true }
        }
        // Hidden alerts come back as soon as that friend sends a newer one (their Help keeps updating).
        val help = help.filter { (peer, h) -> hiddenHelp[peer] != h.raisedAtMs }
        if (help.isNotEmpty()) {
            val names = help.keys.joinToString { MoshRuntime.friends.displayName(it) ?: "A friend" }
            // Help is never cleared by time: a phone that stops sending may be the emergency. Show the age instead.
            val newest = help.values.maxOf { it.raisedAtMs }
            val mins = ((clockNow - newest).coerceAtLeast(0) / 60_000)
            val age = if (mins < 3) null else "Updated $mins min ago"
            val note = help.values.maxByOrNull { it.raisedAtMs }?.note?.takeIf { it.isNotBlank() }?.let { "Look for: $it" }
            val line = listOfNotNull(note, age).joinToString(" · ").ifEmpty { null }
            // Two or more at once (1.6): the banner opens a list, so nobody is hidden behind the newest.
            Banner(if (help.size > 1) "${help.size} friends asked for help" else "$names asked for help",
                if (help.size > 1) names else line, Tone.HELP, action = if (help.size > 1) "See all" else "Find",
                onClose = { hiddenHelp = hiddenHelp + help.mapValues { it.value.raisedAtMs } }) {
                if (help.size > 1) helpList = true else goFind(help.maxByOrNull { it.value.raisedAtMs }?.key, false)
            }
        }
        val requests by com.bitchat.android.mosh.MoshInvites.requests.collectAsState()
        if (requests.isNotEmpty() && tab != HomeTab.PEOPLE && page != Page.REQUESTS) {
            val names = requests.joinToString { it.name }
            Banner(if (requests.size == 1) "$names wants to add you" else "${requests.size} friend requests", names.takeIf { requests.size > 1 },
                Tone.INFO, action = "View") { goPeople() }
        }
        when (val u = com.bitchat.android.mosh.MoshUpdater.state.collectAsState().value) {
            is com.bitchat.android.mosh.MoshUpdater.State.Available ->
                Banner("MoshGrid ${u.update.versionName} is out", "Fixes and new things. Takes a minute.", Tone.INFO, action = "Update") {
                    com.bitchat.android.mosh.MoshUpdater.start(context)
                }
            is com.bitchat.android.mosh.MoshUpdater.State.Downloading ->
                Banner("Downloading MoshGrid ${u.update.versionName}", "${u.percent}%", Tone.INFO, action = "OK") {}
            is com.bitchat.android.mosh.MoshUpdater.State.Failed ->
                Banner("Update didn't finish", u.reason, Tone.WARN, action = "Try again") { com.bitchat.android.mosh.MoshUpdater.start(context) }
            else -> Unit
        }
        // Notifications off (or the Alerts channel blocked): friends' Alerts and rings can't reach you while the app is closed.
        if (clockNow >= 0 && !com.bitchat.android.mosh.HelpNotifier.canAlert(context)) {
            Banner("Notifications are off", "You won't hear friends' Alerts or rings while MoshGrid is closed.", Tone.WARN, action = "Turn on") {
                runCatching {
                    context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
        // Rings and Alerts fill the screen like a call: Android 14+ may block that for this app.
        if (clockNow >= 0 && com.bitchat.android.mosh.HelpNotifier.canAlert(context) && !com.bitchat.android.mosh.TakeOver.canFullScreen(context)) {
            Banner("Full-screen alerts are off", "Friends' rings and Alerts won't show on your lock screen.", Tone.WARN, action = "Turn on") {
                runCatching { context.startActivity(com.bitchat.android.mosh.TakeOver.fullScreenSettings(context)) }
            }
        }
        // No "show over other apps" ask: like WhatsApp, a ring while the phone is in use is a call notification
        // that stays on top with its buttons. Android greys that setting out for apps installed from an APK.
        RadioBanners()
    }

    Box(Modifier.fillMaxSize().statusBarsPadding()) {
        OpenedInviteDialog()
        when {
            showHelp -> HelpScreen { showHelp = false }
            newGroup -> NewGroupScreen(chatViewModel.nickname.collectAsState().value, onBack = { newGroup = false }) { id ->
                newGroup = false; groupOpen = id
            }
            groupOpen != null && groupInfo -> GroupInfoScreen(groupOpen!!, onBack = { groupInfo = false },
                onFind = { peer -> groupInfo = false; groupOpen = null; goFind(peer, false) },
                onDeleted = { groupInfo = false; groupOpen = null })
            // The group's compass (W7.1); Back returns to the group chat.
            groupOpen != null && groupCompass -> GroupCompassScreen(groupOpen!!, onBack = { groupCompass = false },
                onMessage = { peer -> chatViewModel.showPrivateChatSheet(peer) })
            groupOpen != null -> GroupThreadScreen(groupOpen!!, onBack = { groupOpen = null }, onInfo = { groupInfo = true },
                onCompass = { groupCompass = true })
            page == Page.FRIEND_CODE -> MoshPage("Add a friend", { page = null }) {
                FriendCodePage(chatViewModel, codeScan, onWhatShared = { whatFrom = Page.FRIEND_CODE; page = Page.WHAT_SHARED },
                    onSocials = { page = Page.SOCIALS })
            }
            page == Page.REQUESTS -> MoshPage("Friend requests", { page = null }) {
                RequestsPage(onWhatShared = { whatFrom = Page.REQUESTS; page = Page.WHAT_SHARED })
            }
            page == Page.WHAT_SHARED -> MoshPage("What friends can see", { page = whatFrom }) { WhatFriendsSeePage(onDone = { page = whatFrom }) }
            page == Page.SOCIALS -> MoshPage("Swap socials", { page = null }) {
                ShareTab(chatViewModel, onEditLinks = { page = Page.LINKS }, onPeopleMet = { page = Page.MET }, showTitle = false)
            }
            page == Page.NETWORK -> MoshPage("Network", { page = null }) { NetworkScreen(chatViewModel) }
            page == Page.LOCATION -> MoshPage("Location", { page = null }) { LocationPage() }
            page == Page.MAPS -> MoshPage("Offline maps", { page = null }) { OfflineMapsScreen() }
            page == Page.PROBLEMS -> MoshPage("Help improve MoshGrid", { page = null }) { ProblemsPage() }
            page == Page.PREFERENCES -> MoshPage("Preferences", { page = null }) { PreferencesPage(chatViewModel) }
            page == Page.ANNOUNCEMENTS -> MoshPage("From MoshGrid", { page = null }) { AnnouncementsPage() }
            page == Page.REPORT -> MoshPage("Report a problem", { page = null }) { ReportPage() }
            page == Page.ABOUT -> MoshPage("About", { page = null }) { AboutPage(onReport = { page = Page.REPORT }) }
            page == Page.LINKS -> MoshPage("My links", { page = null }) { EditLinksPage() }
            page == Page.MET -> MoshPage("People I met", { page = null }) { PeopleMetPage() }
            page == Page.BROADCAST -> BroadcastPage(chatViewModel, onBack = { page = null })
            else -> Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    when (tab) {
                        HomeTab.CHATS -> ChatsHome(
                            chatViewModel = chatViewModel,
                            onOpenChat = { peer -> chatViewModel.showPrivateChatSheet(peer) },
                            onAddFriend = addFriend,
                            onNetwork = { page = Page.NETWORK },
                            onFriends = goPeople,
                            onSettings = { tab = HomeTab.YOU },
                            onTurnOff = { turnOffAsk = true },
                            onOpenGroup = { groupOpen = it },
                            onNewGroup = { newGroup = true },
                            onAnnouncements = { page = Page.ANNOUNCEMENTS },
                            banners = { Column { banners() } },
                        )
                        HomeTab.FIND -> Column {
                            banners()
                            Box(Modifier.weight(1f)) {
                                androidx.compose.runtime.key(openFind?.second, findRequest) {
                                    FindScreen(focusPeerID = findFocus, focusMeeting = findMeeting,
                                        helpOn = ownHelpOn, onHelp = { showHelp = true },
                                        onAddFriend = addFriend,
                                        onMessage = { peer -> chatViewModel.showPrivateChatSheet(peer) },
                                        onOfflineMaps = { page = Page.MAPS },
                                        onMenu = listOf(
                                            "Add a friend" to addFriend,
                                            "People" to goPeople,
                                            "Offline maps" to { page = Page.MAPS },
                                            "Network" to { page = Page.NETWORK },
                                            "Settings" to { tab = HomeTab.YOU },
                                        ))
                                }
                            }
                        }
                        HomeTab.PEOPLE -> PeopleScreen(
                            onScan = { codeScan = true; page = Page.FRIEND_CODE }, onAddFriend = addFriend,
                            onSeeAllRequests = { page = Page.REQUESTS }, onOpenFriend = { profileOpen = it },
                            onSocials = { page = Page.SOCIALS }, onBroadcast = { page = Page.BROADCAST },
                            banners = { Column { banners() } })
                        HomeTab.YOU -> YouScreen(
                            name = chatViewModel.nickname.collectAsState().value,
                            onMyCode = { codeScan = false; page = Page.FRIEND_CODE },
                            onFriends = goPeople,
                            onLocation = { page = Page.LOCATION },
                            onMaps = { page = Page.MAPS },
                            onNetwork = { page = Page.NETWORK },
                            onProblems = { page = Page.PROBLEMS },
                            onPreferences = { page = Page.PREFERENCES },
                            onReport = { page = Page.REPORT },
                            onAbout = { page = Page.ABOUT },
                            onErase = { chatViewModel.panicClearAllData() },
                            onTurnOff = { turnOffAsk = true },
                        )
                    }
                }
                MoshHomeNav(tab) { t -> if (t != HomeTab.FIND) { findMeeting = false; findFocus = null }; tab = t }
            }
        }
    }
    whatsNew?.let { v -> WhatsNewDialog(v) { whatsNew = null } }
    if (turnOffAsk) TurnOffDialog { turnOffAsk = false }
    if (helpList) HelpListSheet(help, MoshRuntime.myLocation.collectAsState().value, clockNow,
        onFind = { peer -> helpList = false; goFind(peer, false) }, onDismiss = { helpList = false })
    // Anything asking for the old "Add a friend" sheet (bitchat's VerificationSheet) opens the one Add a friend page on Scan.
    LaunchedEffect(showVerification) {
        if (showVerification) { chatViewModel.hideVerificationSheet(); codeScan = true; page = Page.FRIEND_CODE }
    }
    // Sheets that open over any screen: a private chat.
    openedCard?.let { card ->
        SocialsCardSheet(card, savedAt = null) { com.bitchat.android.mosh.MoshSocials.closeOpened() }
    }
    val ringAction: @Composable (String) -> ((String) -> Unit)? = { peer ->
        val act = rememberRingAction(MoshRuntime.friendFor(peer)?.peerID)
        act?.let { a -> { _: String -> a() } }
    }
    chatPeer?.let { peer ->
        // WhatsApp-style: the chat is a full page over the tabs; back returns to where it was opened.
        com.bitchat.android.ui.PrivateChatSheet(isPresented = true, peerID = peer, viewModel = chatViewModel, onDismiss = {
            chatViewModel.hidePrivateChatSheet(); chatViewModel.endPrivateChat()
        }, onFind = { friend ->
            chatViewModel.hidePrivateChatSheet(); chatViewModel.endPrivateChat(); goFind(friend, false)
        }, asPage = true,
            onProfile = { friend -> profileOpen = friend },
            // No Ring while my own Help is on: everyone who could answer is already alerted.
            onRing = if (ownHelpOn) null else ringAction(peer))
    }
    profileOpen?.let { peer ->
        val closeChat = { chatViewModel.hidePrivateChatSheet(); chatViewModel.endPrivateChat() }
        Box(Modifier.fillMaxSize().statusBarsPadding()) {
            ProfilePage(peer,
                onBack = { profileOpen = null },
                onMessage = { profileOpen = null; chatViewModel.showPrivateChatSheet(peer) },
                onFind = { profileOpen = null; closeChat(); goFind(peer, false) },
                onRing = if (ownHelpOn) null else ringAction(peer)?.let { f -> { f(peer) } },
                onSafetyCode = { safetyFor = peer },
                onBlock = {
                    val f = MoshRuntime.friends.friends().firstOrNull { it.peerID == peer }
                    chatViewModel.blockFriend(peer, f?.noiseKeyHex, f?.displayName)
                },
                onRemoved = { profileOpen = null; closeChat() })
        }
    }
    // Close-range Find: a friend asked this phone to flash and I said yes. Over everything.
    val flashing by com.bitchat.android.mosh.MoshFlash.active.collectAsState()
    flashing?.let { FlashScreen(it) }
    safetyFor?.let { peer ->
        Box(Modifier.fillMaxSize().statusBarsPadding().background(MaterialTheme.colorScheme.background)) {
            androidx.activity.compose.BackHandler { safetyFor = null }
            MoshPage("Safety code", { safetyFor = null }) {
                SafetyCodePage(peer, onRemove = {
                    MoshRuntime.friendFor(peer)?.let { MoshRuntime.removeFriend(context, it) }
                    safetyFor = null; profileOpen = null
                })
            }
        }
    }
}

/**
 * The You tab, laid out like the design's Settings: you at the top (tap for your code), then one row
 * per topic with its current state in a single grey line. Switches live on each topic's page.
 */
@Composable
private fun YouScreen(
    name: String, onMyCode: () -> Unit, onFriends: () -> Unit, onLocation: () -> Unit, onMaps: () -> Unit,
    onNetwork: () -> Unit, onProblems: () -> Unit, onPreferences: () -> Unit, onReport: () -> Unit, onAbout: () -> Unit, onErase: () -> Unit,
    onTurnOff: () -> Unit,
) {
    val prefs = MoshRuntime.prefs
    val cs = MaterialTheme.colorScheme
    var friends by remember { mutableStateOf(MoshRuntime.friends.friends()) }
    LaunchedEffect(Unit) { while (true) { friends = MoshRuntime.friends.friends(); kotlinx.coroutines.delay(3_000) } }
    val mutual = friends.count { it.status == com.bitchat.android.mosh.FriendStatus.FRIEND }
    val waiting = friends.size - mutual
    Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState())) {
        MoshTitle("You")
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().clip(MoshShapes.Tile).background(cs.surface)
                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onMyCode).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                MyPhotoAvatar(name, 56.dp)
                Column(Modifier.weight(1f)) {
                    Text(name.ifBlank { "No name yet" }, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                    Text(if (com.bitchat.android.mosh.ProfilePhotos.images.collectAsState().value.containsKey("me")) "Your name and friend code" else "Tap the circle to add a photo", fontSize = 14.sp, color = cs.onSurfaceVariant)
                }
                androidx.compose.material3.Icon(Icons.Outlined.QrCode2, contentDescription = null, tint = cs.primary,
                    modifier = Modifier.size(28.dp))
            }
            // 1.7.5: three short groups instead of one long list; switches live on each topic's page.
            YouSection("Friends and finding") {
                MoshActionRow("People", when {
                    friends.isEmpty() -> "Nobody yet"
                    waiting == 0 -> "$mutual ${if (mutual == 1) "friend" else "friends"}"
                    else -> "$mutual ${if (mutual == 1) "friend" else "friends"} · $waiting waiting"
                }, Icons.Outlined.Group, onFriends)
                MoshActionRow("Location", if (prefs.shareLocation) "Friends can see where you are" else "Not sharing",
                    Icons.Outlined.LocationOn, onLocation)
                val mapsContext = LocalContext.current
                LaunchedEffect(Unit) { com.bitchat.android.mosh.OfflineMaps.ensure(mapsContext) }
                val saved = com.bitchat.android.mosh.OfflineMaps.maps.collectAsState().value.size
                MoshActionRow("Offline maps", if (saved == 0) "Save a street map for when there's no signal"
                    else "$saved saved on this phone", Icons.Outlined.Map, onMaps)
            }
            YouSection("This phone") {
                val net = rememberNetState()
                MoshActionRow("Network", listOf(
                    "Bluetooth " + if (prefs.bluetooth) "on" else "off",
                    when (net) { NetState.OFF -> "Internet off"; NetState.OFFLINE -> "No internet"; NetState.CONNECTING -> "Connecting…"; NetState.NOT_ANSWERING -> "Internet slow"
                        else -> "Relay connected" },
                ).joinToString(" · "), Icons.Outlined.SignalCellularAlt, onNetwork)
                val theme by com.bitchat.android.ui.theme.ThemePreferenceManager.themeFlow.collectAsState()
                MoshActionRow("Preferences", listOf(
                    when (theme) { com.bitchat.android.ui.theme.ThemePreference.Light -> "Light"
                        com.bitchat.android.ui.theme.ThemePreference.System -> "Looks like your phone"; else -> "Dark" },
                    if (prefs.letFriendsRing) "rings on" else "rings quiet",
                    if (prefs.readReceipts) "read receipts on" else "read receipts off",
                ).joinToString(" · "), Icons.Outlined.Tune, onPreferences)
                MoshActionRow("Turn off MoshGrid", "Friends can't find you or send you Help until you turn it back on.",
                    Icons.Outlined.PowerSettingsNew, onTurnOff)
            }
            YouSection("Privacy and help") {
                MoshActionRow("Help improve MoshGrid", listOf(
                    "Find results " + when { !prefs.improveOptIn -> "off"; prefs.improveSend -> "sent"; else -> "kept" },
                    "crash reports " + if (prefs.monitoringOptIn) "on" else "off",
                ).joinToString(" · "), Icons.Outlined.BugReport, onProblems)
                MoshActionRow("Report a problem", "Tell us what didn't work", Icons.Outlined.ChatBubbleOutline, onReport)
                MoshActionRow("About", "Version ${appVersion(LocalContext.current)} · open source", Icons.Outlined.Info, onAbout)
            }
            EraseRow(onErase)
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** A labelled group of rows on the You page. */
@Composable
private fun YouSection(label: String, rows: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, top = 4.dp).semantics { heading() })
        Column(Modifier.fillMaxWidth().clip(MoshShapes.Tile).background(cs.surface).padding(horizontal = 16.dp, vertical = 4.dp)) { rows() }
    }
}

/** Rings, read receipts and how MoshGrid looks (moved off the You page in 1.7.5). */
@Composable
private fun PreferencesPage(chatViewModel: ChatViewModel) {
    val prefs = MoshRuntime.prefs
    val cs = MaterialTheme.colorScheme
    var ring by remember { mutableStateOf(prefs.letFriendsRing) }
    var receipts by remember { mutableStateOf(prefs.readReceipts) }
    val theme by com.bitchat.android.ui.theme.ThemePreferenceManager.themeFlow.collectAsState()
    val themeContext = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Appearance", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp).semantics { heading() })
        Row(Modifier.fillMaxWidth().clip(MoshShapes.Pill).background(cs.surface).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(com.bitchat.android.ui.theme.ThemePreference.Dark to "Dark",
                com.bitchat.android.ui.theme.ThemePreference.Light to "Light",
                com.bitchat.android.ui.theme.ThemePreference.System to "Like phone").forEach { (pref, label) ->
                val on = theme == pref
                Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(MoshShapes.Pill)
                    .background(if (on) cs.primary else androidx.compose.ui.graphics.Color.Transparent)
                    .selectable(selected = on, role = androidx.compose.ui.semantics.Role.RadioButton) {
                        com.bitchat.android.ui.theme.ThemePreferenceManager.set(themeContext, pref)
                    }, contentAlignment = Alignment.Center) {
                    Text(label, fontWeight = FontWeight.SemiBold, color = if (on) cs.onPrimary else cs.onSurface)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        MoshSwitchRow("Let friends ring me",
            if (ring) "A friend can make your phone ring for 30 s, or ask it to light up. Silence one friend for an hour from the alert. Help always rings."
            else "Rings and light-up asks arrive as a normal notification. Help always rings.",
            ring, onChange = { on -> prefs.letFriendsRing = on; ring = on })
        MoshSwitchRow("Read receipts",
            if (receipts) "Friends see when you've read their messages, and you see when they've read yours."
            else "Off: friends don't see when you've read their messages, and you don't see theirs.",
            receipts, onChange = { on -> prefs.readReceipts = on; receipts = on })
        BlockedList(chatViewModel)
    }
}

/** 1.8 (W5.4): people I blocked, each with Unblock. Unblocking doesn't make them a friend again. */
@Composable
private fun BlockedList(chatViewModel: ChatViewModel) {
    val cs = MaterialTheme.colorScheme
    val version by chatViewModel.blockedVersion.collectAsState()
    val blocked = remember(version) { chatViewModel.blockedPeople() }
    var asking by remember { mutableStateOf<Pair<String, String>?>(null) }
    Text("Blocked", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp).semantics { heading() })
    if (blocked.isEmpty()) Text("Nobody. Block someone from their profile.", fontSize = 14.sp, color = cs.onSurfaceVariant)
    blocked.forEach { (fp, name) ->
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, fontSize = 16.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { asking = fp to name }, modifier = Modifier.heightIn(min = 48.dp)
                .semantics { contentDescription = "Unblock $name" }) { Text("Unblock", fontWeight = FontWeight.SemiBold) }
        }
    }
    asking?.let { (fp, name) ->
        androidx.compose.material3.AlertDialog(onDismissRequest = { asking = null },
            title = { Text("Unblock $name?") },
            text = { Text("Their messages can reach you again. To be friends again, add each other again.") },
            confirmButton = { TextButton(onClick = { asking = null; chatViewModel.unblock(fp) }) { Text("Unblock") } },
            dismissButton = { TextButton(onClick = { asking = null }) { Text("Cancel") } })
    }
}

/** Panic wipe: erases everything MoshGrid keeps on this phone, after one confirmation. */
@Composable
private fun EraseRow(onErase: () -> Unit) {
    var ask by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(MoshShapes.Tile)
        .clickable(role = androidx.compose.ui.semantics.Role.Button) { ask = true }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("Erase everything on this phone", color = Color(0xFFFF6B6B), fontWeight = FontWeight.Bold, fontSize = 16.sp)
    }
    if (ask) androidx.compose.material3.AlertDialog(onDismissRequest = { ask = false },
        title = { Text("Erase everything?") },
        text = { Text("Deletes your friends, chats, photos, saved maps, socials links, people you met and your MoshGrid identity, " +
            "then starts setup again. If your alert is on, friends get one last message that it's off. This can't be undone.") },
        confirmButton = { TextButton(onClick = { ask = false; onErase() }) { Text("Erase everything", color = Color(0xFFFF6B6B)) } },
        dismissButton = { TextButton(onClick = { ask = false }) { Text("Cancel") } })
}

/** Location sharing: one switch and what it means. */
@Composable
private fun LocationPage() {
    val prefs = MoshRuntime.prefs
    var share by remember { mutableStateOf(prefs.shareLocation) }
    Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MoshSwitchRow("Share my location", if (share) "Friends you added see where you are." else "Friends can't find you on the compass or map.", share) {
            share = it; prefs.shareLocation = it
        }
        Why("Who sees my location?", listOf(
            "Only friends you added by scanning codes. Nobody else, not even MoshGrid.",
            "It's locked so only they can open it.",
            "Help alerts always include where you are, even with sharing off.",
        ))
    }
}

/** Crash reports and sharing the field log by hand. */
@Composable
private fun ProblemsPage() {
    val context = LocalContext.current
    val prefs = MoshRuntime.prefs
    var monitoring by remember { mutableStateOf(prefs.monitoringOptIn) }
    var improve by remember { mutableStateOf(prefs.improveOptIn) }
    var kept by remember { mutableStateOf(com.bitchat.android.mosh.MoshImprove.stored(prefs)) }
    var showKept by remember { mutableStateOf(false) }
    var askSend by remember { mutableStateOf(com.bitchat.android.mosh.MoshImprove.needsSendAnswer(prefs)) }
    var sending by remember { mutableStateOf(prefs.improveSend) }
    Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val waiting = com.bitchat.android.mosh.MoshImprove.unsent(prefs).size
        MoshSwitchRow("Send how Find searches went",
            when {
                !improve -> "Off. Nothing is kept or sent."
                !sending -> "${kept.size} ${if (kept.size == 1) "search" else "searches"} kept on this phone only."
                waiting > 0 -> "$waiting waiting to be sent."
                else -> "On. Nothing waiting to be sent."
            }, improve) {
            improve = it; com.bitchat.android.mosh.MoshImprove.setOptIn(prefs, it)
            kept = com.bitchat.android.mosh.MoshImprove.stored(prefs); sending = prefs.improveSend; askSend = false
        }
        if (askSend) Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, MoshShapes.Card).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(com.bitchat.android.mosh.MoshImprove.ASK_SEND, fontSize = 15.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { com.bitchat.android.mosh.MoshImprove.answerSend(prefs, true); sending = true; askSend = false },
                    modifier = Modifier.heightIn(min = 48.dp), shape = MoshShapes.Pill) { Text("Send them") }
                TextButton(onClick = { com.bitchat.android.mosh.MoshImprove.answerSend(prefs, false); askSend = false },
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("Keep on this phone only") }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            com.bitchat.android.mosh.MoshImprove.KEPT.forEach { Text("• $it", fontSize = 15.sp) }
            Text(com.bitchat.android.mosh.MoshImprove.NEVER, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(if (improve && !sending) com.bitchat.android.mosh.MoshImprove.PHONE_ONLY else com.bitchat.android.mosh.MoshImprove.WHERE,
                fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (kept.isNotEmpty()) {
            MoshActionRow(if (showKept) "Hide what's kept" else "See what's kept", "Every line, exactly as stored", null) { showKept = !showKept }
            if (showKept) kept.reversed().forEach { r ->
                Text("${r.outcome} · ${r.duration} · closest: ${r.closest} · their location: ${r.locationAge} · light: ${r.lightAnswer} · ${r.version}",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(8.dp))
        MoshSwitchRow("Send crash reports",
            if (prefs.internet) "Helps fix MoshGrid. No personal data." else "Only sent when Internet is on.", monitoring) {
            monitoring = it; prefs.monitoringOptIn = it
            com.bitchat.android.mosh.monitor.Monitoring.init(context.applicationContext as android.app.Application, prefs)
        }
        Why("What's in a crash report?", listOf(
            "What went wrong in the app (a crash, or something that failed without crashing), plus your phone model and Android version.",
            "Never your location, messages, names or friends.",
            "Goes to MoshGrid's own server, only when Internet is on.",
            "Turning it off stops it straight away.",
        ))
        MoshActionRow("Privacy policy", "What MoshGrid collects and why", Icons.Outlined.Info) { openWeb(context, PRIVACY_URL) }
        MoshActionRow("Share diagnostics", "Event counts only. You choose where to send it.", Icons.Outlined.Share) {
            // Recording the share also creates the log, so the button works on a fresh install or after a wipe.
            MoshMonitor.event(context, "diagnostics_shared")
            val file = MoshMonitor.fieldLog(context).file
            if (file.exists()) {
                val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                runCatching { context.startActivity(Intent.createChooser(send, "Share diagnostics").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { com.bitchat.android.mosh.MoshMonitor.failed("share_failed", it) }
            }
        }
    }
}

/** The version people see, e.g. "1.1.0" (the build's "-moshgrid" suffix is for Android, not for reading). */
private fun appVersion(context: android.content.Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        ?.removeSuffix("-moshgrid") ?: ""

/**
 * About (1.6, cleaner): who and which version, the update card first (the thing people come here for),
 * then one-line rows; how it works and the maker's details open on a tap instead of filling the page.
 */
@Composable
private fun AboutPage(onReport: () -> Unit) {
    val context = LocalContext.current
    val version = remember { appVersion(context) }
    val cs = MaterialTheme.colorScheme
    var how by remember { mutableStateOf(false) }
    var maker by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.padding(top = 4.dp)) {
            // The app icon's two vector layers (painterResource can't load the adaptive mipmap). A launcher shows
            // the middle 72 of the layers' 108 dp, so draw them at 56 * 108 / 72 = 84 dp inside a 56 dp tile.
            Box(Modifier.size(56.dp).clip(MoshShapes.Tile), contentAlignment = Alignment.Center) {
                for (layer in listOf(com.bitchat.android.R.drawable.ic_launcher_background, com.bitchat.android.R.drawable.ic_launcher_foreground))
                    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(layer), contentDescription = null,
                        modifier = Modifier.requiredSize(84.dp))
            }
            Column {
                Text("MoshGrid $version", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                Text("Find your friends when the network gives up", fontSize = 15.sp, color = cs.onSurfaceVariant)
            }
        }
        var showNew by remember { mutableStateOf(false) }
        val thisVersion = remember { com.bitchat.android.mosh.Changes.find(com.bitchat.android.mosh.Changes.load(context), version) }
        Column(Modifier.fillMaxWidth().clip(MoshShapes.Tile).background(cs.surface).padding(horizontal = 16.dp, vertical = 4.dp)) {
            UpdateRow()
            MoshActionRow("What's new in ${com.bitchat.android.mosh.Changes.plain(version)}", thisVersion?.highlights?.firstOrNull(), Icons.Outlined.Info) { showNew = true }
            MoshActionRow("Version history", "Every update and what it brought", Icons.Outlined.Info) { openWeb(context, com.bitchat.android.mosh.Changes.HISTORY_URL) }
        }
        if (showNew && thisVersion != null) WhatsNewDialog(thisVersion) { showNew = false }
        Column(Modifier.fillMaxWidth().clip(MoshShapes.Tile).background(cs.surface).padding(horizontal = 16.dp, vertical = 4.dp)) {
            MoshActionRow("How it works", if (how) null else "Three lines", Icons.Outlined.Info) { how = !how }
            if (how) Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "Phones pass messages to each other over Bluetooth, so it works with no signal.",
                    "With signal, messages also go over the internet to friends out of range.",
                    "Everything is locked so only the friend it's for can open it.",
                ).forEach { Text(it, fontSize = 15.sp, color = cs.onSurfaceVariant) }
            }
            MoshActionRow("Privacy policy", null, Icons.Outlined.Info) { openWeb(context, PRIVACY_URL) }
            MoshActionRow("Terms of use", null, Icons.Outlined.Info) { openWeb(context, TERMS_URL) }
            MoshActionRow("Open source", "GPL-3.0 · based on bitchat-android", Icons.Outlined.Info) { openWeb(context, "https://github.com/gagangulyani/moshgrid") }
            MoshActionRow("Report a problem", null, Icons.Outlined.ChatBubbleOutline, onReport)
        }
        Column(Modifier.fillMaxWidth().clip(MoshShapes.Tile).background(cs.surface).padding(horizontal = 16.dp, vertical = 4.dp)) {
            MoshActionRow("Made by Gagan Deep Singh", if (maker) null else "Contact and links", null) { maker = !maker }
            if (maker) {
                Text("Product engineer and indie hacker, based in Noida. I built MoshGrid so friends can find each other at gigs and festivals, even when the phone network gives up.",
                    fontSize = 14.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
                MoshActionRow("Email", "gagangulyanig@gmail.com", null) {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:gagangulyanig@gmail.com"))
                            .putExtra(Intent.EXTRA_SUBJECT, "MoshGrid").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }.onFailure {
                        com.bitchat.android.mosh.MoshMonitor.failed("open_link_failed", it)
                        android.widget.Toast.makeText(context, "No email app found. Write to gagangulyanig@gmail.com", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
                MoshActionRow("LinkedIn", null, null) { openWeb(context, "https://www.linkedin.com/in/gagan-gulyani") }
                MoshActionRow("X", null, null) { openWeb(context, "https://x.com/GaganGulyani") }
                MoshActionRow("Instagram", null, null) { openWeb(context, "https://www.instagram.com/life_of_gulyani") }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** "Check for updates": checks now instead of waiting for the automatic check, and asks before downloading. */
@Composable
private fun UpdateRow() {
    val context = LocalContext.current
    if (com.bitchat.android.BuildConfig.PLAY_STORE) {
        MoshActionRow("Updates", "Google Play keeps MoshGrid up to date", Icons.Outlined.Refresh) {
            openWeb(context, "https://play.google.com/store/apps/details?id=" + context.packageName)
        }
        return
    }
    val updater = com.bitchat.android.mosh.MoshUpdater
    val state = updater.state.collectAsState().value
    val check = updater.check.collectAsState().value
    val line = when {
        state is com.bitchat.android.mosh.MoshUpdater.State.Downloading -> "Downloading ${state.update.versionName}… ${state.percent}%"
        state is com.bitchat.android.mosh.MoshUpdater.State.Installing -> "Installing ${state.update.versionName}…"
        state is com.bitchat.android.mosh.MoshUpdater.State.Available -> "Version ${state.update.versionName} is ready. Tap to update."
        state is com.bitchat.android.mosh.MoshUpdater.State.Failed -> state.reason + " Tap to try again."
        check is com.bitchat.android.mosh.MoshUpdater.Check.Checking -> "Checking…"
        check is com.bitchat.android.mosh.MoshUpdater.Check.UpToDate -> "You have the newest version."
        check is com.bitchat.android.mosh.MoshUpdater.Check.Error -> check.reason
        else -> "MoshGrid checks by itself every few hours. Tap to check now."
    }
    if (check is com.bitchat.android.mosh.MoshUpdater.Check.Found) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { updater.dismissOffer() },
            title = { Text("Version ${check.update.versionName} is available") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (check.update.highlights.isNotEmpty()) {
                        Text("What's in it:", fontWeight = FontWeight.Bold)
                        check.update.highlights.forEach { Text("• $it") }
                        Text("Full details", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { openWeb(context, com.bitchat.android.mosh.Changes.HISTORY_URL) }.padding(vertical = 6.dp))
                    }
                    Text(if (android.os.Build.VERSION.SDK_INT >= 31)
                        "It downloads and installs by itself. The app closes while it updates; open it again after. Your friends and chats stay."
                    else "It downloads, then Android asks you to tap Install. Your friends and chats stay.")
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { updater.start(context) }) { Text("Download and install") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { updater.dismissOffer() }) { Text("Later") }
            },
        )
    }
    MoshActionRow("Check for updates", line, Icons.Outlined.Refresh) {
        when (state) {
            is com.bitchat.android.mosh.MoshUpdater.State.Available -> updater.offer()
            is com.bitchat.android.mosh.MoshUpdater.State.Failed -> updater.start(context)
            is com.bitchat.android.mosh.MoshUpdater.State.Downloading, is com.bitchat.android.mosh.MoshUpdater.State.Installing -> Unit
            else -> updater.checkNow(context)
        }
    }
}

/** Bluetooth or Location switched off: say what it costs and offer to turn it on, without blocking. */
@Composable
private fun RadioBanners() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var btOn by remember { mutableStateOf(true) }
    var locOn by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        while (true) {
            btOn = (context.getSystemService(android.content.Context.BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager)?.adapter?.isEnabled != false
            locOn = (context.getSystemService(android.content.Context.LOCATION_SERVICE) as? android.location.LocationManager)
                ?.let { androidx.core.location.LocationManagerCompat.isLocationEnabled(it) } != false
            kotlinx.coroutines.delay(3_000)
        }
    }
    fun open(action: String) = runCatching { context.startActivity(android.content.Intent(action).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { com.bitchat.android.mosh.MoshMonitor.failed("settings_open_failed", it) }
    if (!btOn) Banner("Bluetooth is off", "Friends nearby can't reach you, or you them.", Tone.WARN, action = "Turn on") {
        open(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
    }
    if (!locOn) Banner("Location is off", "Friends can't see you, and Help has no position.", Tone.WARN, action = "Turn on") {
        open(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)
    }
}

/** In-app banner as a rounded tile: bold title, at most one short line, and one pill action. */
@Composable
private fun Banner(title: String, line: String?, tone: Tone, action: String = "OK", onClose: (() -> Unit)? = null, onTap: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val bg = when (tone) {
        Tone.HELP -> MoshColors.Red
        Tone.WARN -> MoshColors.Amber.copy(alpha = 0.18f).compositeOver(cs.surface)
        Tone.INFO -> cs.surface
    }
    // Red Help tiles always carry white text; the others follow the theme so both themes stay readable.
    val fg = if (tone == Tone.HELP) Color.White else cs.onSurface
    val soft = if (tone == Tone.HELP) Color.White.copy(alpha = 0.85f) else cs.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(MoshShapes.Card).background(bg)
        .padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = fg)
            if (line != null) Text(line, fontSize = 14.sp, color = soft)
        }
        Button(onClick = onTap, modifier = Modifier.heightIn(min = 48.dp), shape = MoshShapes.Pill,
            colors = if (tone == Tone.HELP) ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
            else ButtonDefaults.buttonColors(containerColor = cs.primary, contentColor = cs.onPrimary)) {
            Text(action, fontWeight = FontWeight.Bold)
        }
        if (onClose != null) {
            androidx.compose.material3.IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                androidx.compose.material3.Icon(Icons.Filled.Close, contentDescription = "Hide this alert", tint = fg)
            }
        }
    }
}

/** Two or more friends need help (1.6, board A4): each one with distance, what to look for, age, and Find. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun HelpListSheet(help: Map<String, com.bitchat.android.mosh.HelpAlert>, me: com.bitchat.android.mosh.LocationUpdate?, now: Long,
                          onFind: (String) -> Unit, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    com.bitchat.android.core.ui.component.sheet.BitchatBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("${help.size} friends need help", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Text("Newest first. Tap Find for an arrow to them.", fontSize = 14.sp, color = cs.onSurfaceVariant)
            help.entries.sortedByDescending { it.value.raisedAtMs }.forEach { (peer, h) ->
                val name = MoshRuntime.friends.displayName(peer) ?: "A friend"
                val mins = ((now - h.raisedAtMs).coerceAtLeast(0) / 60_000)
                val dist = me?.takeIf { !com.bitchat.android.mosh.HelpRepeater.isLocationUnknown(h) }
                    ?.let { m -> com.bitchat.android.mosh.distanceM(m.lat, m.lon, h.lat, h.lon).toInt() }
                Row(Modifier.fillMaxWidth().clip(MoshShapes.Card).background(cs.surface).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MoshAvatar(name, peer, 44.dp)
                    Column(Modifier.weight(1f)) {
                        Text(name, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = MoshColors.Red)
                        Text(listOfNotNull(dist?.let { if (it < 1000) "$it m away" else "%.1f km away".format(it / 1000.0) },
                            if (mins < 1) "just now" else "$mins min ago").joinToString(" · "), fontSize = 13.sp, color = cs.onSurfaceVariant)
                        if (h.note.isNotBlank()) Text("Look for: ${h.note}", fontSize = 14.sp)
                    }
                    Box(Modifier.heightIn(min = 44.dp).clip(MoshShapes.Pill).background(MoshColors.Red)
                        .clickable(role = androidx.compose.ui.semantics.Role.Button) { onFind(peer) }.padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center) { Text("Find", color = Color.White, fontWeight = FontWeight.ExtraBold) }
                }
            }
        }
    }
}

/** What a version brought: its highlights, and a link to the full history on the website (1.6). */
@Composable
private fun WhatsNewDialog(v: com.bitchat.android.mosh.Changes.Version, onClose: () -> Unit) {
    val context = LocalContext.current
    androidx.compose.material3.AlertDialog(onDismissRequest = onClose,
        title = { Text("What's new in ${v.version}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                v.highlights.forEach { Text("• $it", fontSize = 15.sp) }
                Text("See everything that changed", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) { openWeb(context, com.bitchat.android.mosh.Changes.HISTORY_URL) }
                        .heightIn(min = 44.dp).padding(vertical = 12.dp))
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("OK") } })
}
