package com.bitchat.android.ui.mosh

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.MoshRuntime
import com.bitchat.android.ui.ChatViewModel

/**
 * MoshGrid's top level: first-run setup, then Chats as home, and a bottom bar of three equal tabs
 * (Chats, Find, You; 1.9). Friends live in Chats; New adds friends, groups and messages to several.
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
    // Saved by name, so a tab 1.8 saved that is gone now (Friends, Socials) restores as Chats.
    var savedTab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(HomeTab.CHATS.name) }
    val tab = ShellRoute.tab(savedTab)
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Page?>(null) }
    // Add a friend (1.8: one page, FRIEND_CODE): open on the scanner (true) or on my code. Back closes it, so you land
    // where you opened it. "What friends can see" returns to [whatFrom].
    var codeScan by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var whatFrom by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Page?>(null) }
    // Swap socials returns to [socialsFrom] (Add a friend, or Chats).
    var socialsFrom by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Page?>(null) }
    var newSheet by remember { mutableStateOf(false) }
    val addFriend = { codeScan = false; page = Page.FRIEND_CODE }
    // The one profile page, over everything (from Chats, a chat header or Find).
    var profileOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    // Safety code page, over the profile.
    var safetyFor by remember { mutableStateOf<String?>(null) }
    // Groups: the open chat, its info page, and the new-group page.
    var groupOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var groupInfo by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var groupCompass by remember { mutableStateOf(false) }
    LaunchedEffect(groupOpen) { groupCompass = false }
    var newGroup by remember { mutableStateOf(false) }
    var showHelp by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // 1.9 Phase 8: a quiet friend's page (QuietJo, QuietWait), and asking friends near there (QuietAsk).
    var quietFor by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var askNear by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    // "Turn off MoshGrid?" (You page, or the service notification's Turn off).
    var turnOffAsk by remember { mutableStateOf(false) }
    LaunchedEffect(askTurnOff) { if (askTurnOff != null) turnOffAsk = true }
    // "What's new" once after an update (1.6), never on a fresh install.
    var whatsNewRow by remember { mutableStateOf<com.bitchat.android.mosh.Changes.Version?>(null) }
    val shellContext = LocalContext.current
    LaunchedEffect(Unit) {
        val prefs = shellContext.getSharedPreferences("moshgrid_whats_new", android.content.Context.MODE_PRIVATE)
        val current = appVersion(shellContext)
        // Phones coming from 1.5 or older never wrote "seen": an app updated since it was installed counts as an update.
        val updated = runCatching { shellContext.packageManager.getPackageInfo(shellContext.packageName, 0).let { it.lastUpdateTime > it.firstInstallTime } }
            .getOrDefault(false)
        val lastSeen = prefs.getString("seen", null) ?: if (updated) "older" else null
        // 1.9: no pop-up. A "What's new" row in the bell's Good to know until it is opened (board LeftOut).
        whatsNewRow = com.bitchat.android.mosh.Changes.whatsNew(lastSeen, current)
            ?.let { com.bitchat.android.mosh.Changes.find(com.bitchat.android.mosh.Changes.load(shellContext), current) }
        if (whatsNewRow == null) prefs.edit().putString("seen", com.bitchat.android.mosh.Changes.plain(current)).apply()
    }
    // Everything drawn over the tabs. Whatever asks for a tab from outside must close all of it, or the tab stays hidden.
    val closeOverlays = {
        showHelp = false; page = null; newGroup = false; newSheet = false; groupOpen = null; groupInfo = false; groupCompass = false
        profileOpen = null; safetyFor = null; quietFor = null; askNear = null
        chatViewModel.hidePrivateChatSheet(); chatViewModel.endPrivateChat()
    }
    // The same, and a socials card someone left open. Not for opening a card itself.
    val closeAll = { closeOverlays(); com.bitchat.android.mosh.MoshSocials.closeOpened() }
    LaunchedEffect(openGroup) { if (openGroup != null) { closeAll(); groupOpen = openGroup.first } }
    // 1.9: the ways into the old Friends and Socials tabs open a page over Chats (ShellRoute).
    val go: (ShellRoute.Entry) -> Unit = { entry ->
        val r = ShellRoute.of(entry)
        // A socials card someone just opened stays open over the page. Opened again over Swap socials (a card or
        // link while it is up), Back still goes where Swap socials came from.
        if (r.page == Page.SOCIALS) { socialsFrom = ShellRoute.socialsBack(page, socialsFrom); closeOverlays() } else closeAll()
        savedTab = r.tab.name; codeScan = r.scan; page = r.page
    }
    LaunchedEffect(openFriends) { if (openFriends != null) go(ShellRoute.Entry.REQUESTS_NOTIFICATION) }
    // After I add someone (1.7.5): Chats, with them highlighted. Not on a later recomposition of an old add.
    val justAdded by com.bitchat.android.mosh.JustAdded.added.collectAsState()
    LaunchedEffect(justAdded?.seq) { 
        val new = com.bitchat.android.mosh.JustAdded.take() ?: return@LaunchedEffect
        // Added from inside their own chat: that is already the right place.
        val open = chatViewModel.privateChatSheetPeer.value
        if (open == null || MoshRuntime.friendFor(open)?.noiseKeyHex != new.noiseKeyHex) { closeOverlays(); savedTab = HomeTab.CHATS.name }
    }
    val openCode by PeopleRequests.openFriendCode.collectAsState()
    LaunchedEffect(openCode) { PeopleRequests.take()?.let { scan -> go(if (scan) ShellRoute.Entry.SCAN_CODE else ShellRoute.Entry.ADD_FRIEND) } }
    // Friend to focus on Find, from a tapped Help notification. Cleared when Find is opened by hand.
    var findFocus by remember { mutableStateOf(openFind?.first?.takeIf { it != com.bitchat.android.mosh.HelpNotifier.OPEN_MY_ALERT }) }
    val findView = remember { mutableStateOf(FindView.AROUND) }
    // Bumped whenever a banner asks Find to open on someone, so Find refocuses even if already open.
    var findRequest by remember { mutableStateOf(0) }
    var findAgain by remember { mutableStateOf(0) }
    LaunchedEffect(openFind) {
        if (openFind?.first == com.bitchat.android.mosh.HelpNotifier.OPEN_MY_ALERT) { closeAll(); showHelp = true }
        // findRequest with findFocus, in one go: keyed on the intent instead, an open Find was made again before
        // findFocus changed, and stayed on the compass (a Help notification's Find tapped while on Find).
        else if (openFind != null) { closeAll(); findFocus = openFind.first; findRequest++; savedTab = HomeTab.FIND.name }
    }
    var findMeeting by remember { mutableStateOf(false) }
    // The app icon shortcut and socials links (https://moshgrid.vercel.app/s#…) open Swap socials.
    val shareRequest by com.bitchat.android.mosh.MoshSocials.shareRequests.collectAsState()
    val openedCard by com.bitchat.android.mosh.MoshSocials.opened.collectAsState()
    LaunchedEffect(shareRequest) { if (shareRequest != 0L) { com.bitchat.android.mosh.MoshSocials.shareTaken(); go(ShellRoute.Entry.SOCIALS_SHORTCUT) } }
    LaunchedEffect(openedCard) { if (openedCard != null) go(ShellRoute.Entry.SOCIALS_LINK) }
    // 1.8: "Alert friends" from the app icon or the Quick Settings tile: the Alert screen over everything.
    val alertRequest by com.bitchat.android.mosh.AlertShortcut.requests.collectAsState()
    LaunchedEffect(alertRequest) {
        if (alertRequest == 0L) return@LaunchedEffect
        com.bitchat.android.mosh.AlertShortcut.taken()
        closeAll(); showHelp = true
    }
    val help by MoshRuntime.store.activeHelp.collectAsState()
    // Banners closed with their X. They come back when they change (a newer alert, another version), and the bell lists them.
    var hiddenNotices by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(emptySet<String>()) }
    var pageFrom by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Page?>(null) }  // where Back from the Update page goes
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
            else -> { findFocus = null; findMeeting = false; savedTab = HomeTab.CHATS.name }
        }
    }

    // Our own Help: easy to forget it is still on after closing the Help screen.
    var ownHelpOn by remember { mutableStateOf(MoshRuntime.help.activeAlertId != null) }
    LaunchedEffect(showHelp) { while (true) { ownHelpOn = MoshRuntime.help.activeAlertId != null; kotlinx.coroutines.delay(2_000) } }

    val facts = rememberNoticeFacts(ownHelpOn)
    val notices = com.bitchat.android.mosh.Notices.of(facts)
    var noticesSeen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { com.bitchat.android.mosh.MoshAnnouncements.loadHistory(context) }
    // "Until 06:00" passed while MoshGrid wasn't running: sharing is off before anything draws it.
    LaunchedEffect(Unit) { com.bitchat.android.mosh.ShareUntil.check(prefs, System.currentTimeMillis()) }
    val needYou = com.bitchat.android.mosh.Notices.dot(notices, noticesSeen)
    // A group's chat, info or Find page drawn over the tabs would hide the Find tab: close them, so Find opens on [peer].
    val goFind: (String?, Boolean) -> Unit = { peer, meeting ->
        groupOpen = null; groupInfo = false; groupCompass = false
        findFocus = peer; findMeeting = meeting; findRequest++; page = null; savedTab = HomeTab.FIND.name
    }
    val onNotice: (com.bitchat.android.mosh.Notices.Notice) -> Unit = { n ->
        when (n.id) {
            com.bitchat.android.mosh.Notices.Id.MY_ALERT -> showHelp = true
            com.bitchat.android.mosh.Notices.Id.FRIENDS_ALERT ->
                if (n.peer == null) page = Page.NEED_HELP else goFind(n.peer, false)
            com.bitchat.android.mosh.Notices.Id.REQUESTS -> go(ShellRoute.Entry.REQUESTS_NOTICE)
            com.bitchat.android.mosh.Notices.Id.UPDATE -> { pageFrom = page; page = Page.UPDATE }
            com.bitchat.android.mosh.Notices.Id.NOT_ALLOWED -> page = Page.FIX
            // "N things to fix" (Lane A's fold) opens Phone check too: each fix is there with its one button.
            com.bitchat.android.mosh.Notices.Id.FIX -> page = Page.FIX
            // 1.9: "MoshGrid was off" and what Android wasn't allowed both open Phone check; Back returns to the bell.
            com.bitchat.android.mosh.Notices.Id.STOPPED -> { MoshRuntime.stopSeen(); page = Page.FIX }
            else -> openSettingFor(context, n.id)
        }
    }
    // Only a friend's Alert gets a strip (owner, 2026-12-12; board ChatsHelp). Settings, updates and requests are in the bell.
    val banners: @Composable () -> Unit = {
        com.bitchat.android.mosh.Notices.banners(facts, hiddenNotices).filter { it.id == com.bitchat.android.mosh.Notices.Id.FRIENDS_ALERT }
            .forEach { n -> NoticeTile(n, onClose = if (n.hideKeys.isEmpty()) null else ({ hiddenNotices = hiddenNotices + n.hideKeys })) { onNotice(n) } }
    }

    Box(Modifier.fillMaxSize().statusBarsPadding()) {
        OpenedInviteDialog()
        when {
            showHelp -> HelpScreen(onClose = { showHelp = false }, onAddFriend = { showHelp = false; addFriend() })
            newGroup -> NewGroupScreen(chatViewModel.nickname.collectAsState().value, onBack = { newGroup = false }, onAddFriend = { newGroup = false; addFriend() }) { id ->
                newGroup = false; groupOpen = id
            }
            groupOpen != null && groupInfo -> GroupInfoScreen(groupOpen!!, onBack = { groupInfo = false },
                onDeleted = { groupInfo = false; groupOpen = null }, onProfile = { profileOpen = it })
            // The group's Find (board FindGroup): the Find page with only its members; Back returns to the group chat.
            groupOpen != null && groupCompass -> FindScreen(groupId = groupOpen!!, onBack = { groupCompass = false },
                onMessage = { peer -> chatViewModel.showPrivateChatSheet(peer) }, helpOn = ownHelpOn, onHelp = { showHelp = true },
                onSend = { peer, text -> chatViewModel.sendPrivateTo(peer, text) }, onOfflineMaps = { groupCompass = false; groupOpen = null; page = Page.MAPS },
                onAddFriend = { groupCompass = false; groupOpen = null; addFriend() }, onLookFor = { quietFor = it })
            groupOpen != null -> GroupThreadScreen(groupOpen!!, onBack = { groupOpen = null }, onInfo = { groupInfo = true },
                onCompass = { groupCompass = true })
            // 1.9 (task 6.2): one code page with a Friend / Socials switch; Swap socials is the same page on Socials.
            page == Page.FRIEND_CODE -> FriendCodePage(chatViewModel, codeScan, startSocials = false, onBack = { page = null },
                onWhatShared = { whatFrom = Page.FRIEND_CODE; page = Page.WHAT_SHARED },
                onMyLinks = { socialsFrom = null; page = Page.LINKS }, onPeopleMet = { socialsFrom = null; page = Page.MET })
            page == Page.REQUESTS -> MoshPage(requestsTitle(com.bitchat.android.mosh.MoshInvites.requests.collectAsState().value.size), { page = null }) {
                RequestsPage(onWhatShared = { whatFrom = Page.REQUESTS; page = Page.WHAT_SHARED })
            }
            page == Page.WHAT_SHARED -> MoshPage("What friends can see", { page = whatFrom }) { WhatFriendsSeePage(onDone = { page = whatFrom }) }
            // 1.9 (R13): the Network page and the Fix page are Phone check now. From the bell (FIX), Back returns to it.
            page == Page.PHONE_CHECK || page == Page.NETWORK || page == Page.FIX ->
                MoshPage("Phone check", { page = if (page == Page.FIX) Page.NOTICES else null }) {
                    PhoneCheckPage(chatViewModel, onBatterySteps = { pageFrom = page; page = Page.BATTERY_STEPS })
                }
            page == Page.BATTERY_STEPS -> MoshPage("Keep MoshGrid running", { page = pageFrom }) { BatteryStepsPage(onClose = { page = pageFrom }) }
            page == Page.LOCATION -> MoshPage("Who can see me", { page = null }) { LocationPage(onFriend = { profileOpen = it }) }
            page == Page.ME -> MoshPage("Name and photo", { page = null }) { MePage(chatViewModel.nickname.collectAsState().value) { chatViewModel.setNickname(it); page = null } }
            page == Page.MAPS -> MoshPage("Offline maps", { page = null }) { OfflineMapsScreen(onAdd = { page = Page.MAP_ADD }) }
            page == Page.MAP_ADD -> MoshPage("Add a map", { page = Page.MAPS }) {
                MapAddPage(onPickArea = { page = Page.MAP_AREA }, onSaved = { page = Page.MAPS })
            }
            page == Page.MAP_AREA -> MoshPage("Pick an area", { page = Page.MAP_ADD }) { MapAreaPage(onSaved = { page = Page.MAPS }) }
            // Help improve and Preferences are one Settings page (1.9).
            page == Page.SETTINGS || page == Page.PROBLEMS || page == Page.PREFERENCES -> MoshPage("Settings", { page = null }) {
                SettingsPage(chatViewModel, onBlocked = { page = Page.BLOCKED }, onErase = { chatViewModel.panicClearAllData() })
            }
            page == Page.BLOCKED -> MoshPage("Blocked", { page = Page.SETTINGS }) { BlockedPage(chatViewModel) }
            page == Page.ANNOUNCEMENTS -> MoshPage("News from MoshGrid", { page = Page.NOTICES }) { AnnouncementsPage() }
            page == Page.REPORT -> MoshPage("Report a problem", { page = Page.ABOUT }) { ReportPage() }
            page == Page.ABOUT -> MoshPage("Help and about", { page = null }) {
                AboutPage(onUpdate = { pageFrom = Page.ABOUT; page = Page.UPDATE }, onReport = { page = Page.REPORT })
            }
            page == Page.NOTICES -> MoshPage("Notifications", { page = null }) {
                val newest = com.bitchat.android.mosh.MoshAnnouncements.history.collectAsState().value.firstOrNull()
                val pageFacts = facts.copy(whatsNew = whatsNewRow?.version,
                    news = newest?.let { com.bitchat.android.mosh.Notices.newsLine(com.bitchat.android.mosh.MessageMarkup.preview(it.text), it.atSec * 1000, clockNow) })
                NoticesPage(com.bitchat.android.mosh.Notices.sections(pageFacts), whatsNewRow,
                    onWhatsNewSeen = {
                        whatsNewRow = null
                        shellContext.getSharedPreferences("moshgrid_whats_new", android.content.Context.MODE_PRIVATE).edit()
                            .putString("seen", com.bitchat.android.mosh.Changes.plain(appVersion(shellContext))).apply()
                    },
                    onAnnouncements = { com.bitchat.android.mosh.MoshAnnouncements.dismiss(context); page = Page.ANNOUNCEMENTS }, onTap = onNotice)
            }
            page == Page.UPDATE -> MoshPage("Update", { page = pageFrom }) { UpdatePage(appVersion(context), onLater = { page = pageFrom }) }
            page == Page.NEED_HELP -> MoshPage(if (help.size > 1) "${help.size} friends need help" else "A friend needs help", { page = null }, action = { Call112() }) {
                NeedHelpPage(help, MoshRuntime.myLocation.collectAsState().value, clockNow, onFind = { goFind(it, false) },
                    onMessage = { page = null; chatViewModel.showPrivateChatSheet(it) })
            }
            page == Page.SOCIALS -> FriendCodePage(chatViewModel, startWithScan = false, startSocials = true, onBack = { page = socialsFrom },
                onWhatShared = { whatFrom = Page.SOCIALS; page = Page.WHAT_SHARED },
                onMyLinks = { page = Page.LINKS }, onPeopleMet = { page = Page.MET })
            page == Page.LINKS -> MoshPage("My links", { page = Page.SOCIALS }) { EditLinksPage() }
            page == Page.MET -> MoshPage("People I met", { page = Page.SOCIALS }) { PeopleMetPage() }
            page == Page.BROADCAST -> BroadcastPage(chatViewModel, onBack = { page = null })
            else -> Column(Modifier.fillMaxSize()) {
                androidx.compose.runtime.key(tab) { Box(Modifier.weight(1f).riseIn()) {
                    when (tab) {
                        HomeTab.CHATS -> ChatsHome(
                            chatViewModel = chatViewModel,
                            onOpenChat = { peer -> chatViewModel.showPrivateChatSheet(peer) },
                            onOpenFriend = { profileOpen = it },
                            onAddFriend = addFriend,
                            onNew = { newSheet = true },
                            helpOn = ownHelpOn, onHelp = { showHelp = true },
                            notices = needYou,
                            onNotices = { noticesSeen = true; page = Page.NOTICES },
                            onOpenGroup = { groupOpen = it },
                            banners = { Column { banners() } },
                        )
                        HomeTab.FIND -> Column {
                            banners()
                            LookingStrips(onOpen = { quietFor = it })
                            Box(Modifier.weight(1f)) {
                                androidx.compose.runtime.key(findRequest) {
                                    FindScreen(focusPeerID = findFocus, focusMeeting = findMeeting, tabAgain = findAgain, lastView = findView,
                                        helpOn = ownHelpOn, onHelp = { showHelp = true },
                                        onAddFriend = addFriend,
                                        onMessage = { peer -> chatViewModel.showPrivateChatSheet(peer) },
                                        onSend = { peer, text -> chatViewModel.sendPrivateTo(peer, text) },
                                        onOfflineMaps = { page = Page.MAPS }, onLookFor = { quietFor = it })
                                }
                            }
                        }
                        HomeTab.YOU -> YouScreen(
                            name = chatViewModel.nickname.collectAsState().value,
                            phoneCheck = com.bitchat.android.mosh.PhoneCheck.broken(rememberPhoneCheck(chatViewModel)),
                            onMe = { page = Page.ME },
                            onWhoSees = { page = Page.LOCATION },
                            onPhoneCheck = { page = Page.PHONE_CHECK },
                            onMaps = { page = Page.MAPS },
                            onSettings = { page = Page.SETTINGS },
                            onAbout = { page = Page.ABOUT },
                            onTurnOff = { turnOffAsk = true },
                        )
                    }
                } }
                MoshHomeNav(tab) { t ->
                    // Find again, with someone's compass open: back to Find's first page.
                    if (t == HomeTab.FIND && tab == HomeTab.FIND) findAgain++
                    findMeeting = false; findFocus = null; savedTab = t.name
                }
            }
        }
    }
    // What's new and the battery page never cover an alert, mine or a friend's: they wait, and are back once it is over.
    // A friend's alert not heard for half an hour (their phone died) no longer holds them back.
    val alerting = showHelp || ownHelpOn || remember(help, clockNow) { com.bitchat.android.mosh.MoshUpdater.alertLive() }
    if (turnOffAsk) TurnOffDialog { turnOffAsk = false }
    if (newSheet) NewSheet(onDismiss = { newSheet = false }, onAddFriend = addFriend, onNewGroup = { newGroup = true },
        onSeveral = { page = Page.BROADCAST })
    val invite by com.bitchat.android.mosh.MoshInvites.opened.collectAsState()
    // Never over something someone is doing: typing in a chat, making a group, a friend's page.
    val onATab = page == null && !newGroup && !newSheet && groupOpen == null && profileOpen == null && safetyFor == null && chatPeer == null
    // From the phone notice "MoshGrid was off": Phone check, as from the bell (1.9).
    val keepOnAsk by com.bitchat.android.mosh.StopAlert.openRequest.collectAsState()
    LaunchedEffect(keepOnAsk) {
        if (keepOnAsk != null) { MoshRuntime.stopSeen(); closeAll(); page = Page.PHONE_CHECK; com.bitchat.android.mosh.StopAlert.openRequest.value = null }
    }
    // Open: the bell says it, so the phone notice goes.
    LaunchedEffect(Unit) { com.bitchat.android.mosh.StopAlert.clear(context) }
    // People who set up before 1.8.2 never saw the keep-running step: once, when nothing else is in the way.
    var keepOnOnce by remember { mutableStateOf(false) }
    LaunchedEffect(clockNow / 30_000, showHelp, invite) {
        if (!prefs.keepOnAsked && !keepOnOnce && !alerting && onATab && invite == null) {
            val left = com.bitchat.android.mosh.KeepOn.left(com.bitchat.android.mosh.KeepOn.read(context,
                prefs.keepOnConfirmed.mapNotNull { n -> com.bitchat.android.mosh.KeepOn.Row.entries.find { it.name == n } }.toSet()))
            if (com.bitchat.android.mosh.KeepOn.askExisting(prefs.keepOnAsked, left)) keepOnOnce = true else prefs.keepOnAsked = true
        }
    }
    if (keepOnOnce && !alerting) KeepOnDialog(stopped = false) { keepOnOnce = false; prefs.keepOnAsked = true }
    // Anything asking for the old "Add a friend" sheet (bitchat's VerificationSheet) opens the one Add a friend page on Scan.
    LaunchedEffect(showVerification) {
        if (showVerification) { chatViewModel.hideVerificationSheet(); codeScan = true; page = Page.FRIEND_CODE }
    }
    val openedCode by com.bitchat.android.mosh.MoshInvites.openedCode.collectAsState()
    openedCode?.let { qr -> AddScannedFriend(chatViewModel, qr) { com.bitchat.android.mosh.MoshInvites.openedCode.value = null } }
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
                onRemoved = { profileOpen = null; closeChat() },
                onLookFor = { profileOpen = null; quietFor = peer })
        }
    }
    quietFor?.let { peer ->
        val name = MoshRuntime.friends.displayName(peer) ?: "a friend"
        Box(Modifier.fillMaxSize().statusBarsPadding().background(MaterialTheme.colorScheme.background)) {
            if (askNear == peer) {
                MoshPage("Ask friends", { askNear = null }) {
                    QuietAskPage(peer, onSend = { to, text -> chatViewModel.sendPrivateTo(to, text) }, onDone = { askNear = null })
                }
            } else {
                MoshPage("Look for $name", { quietFor = null }) {
                    QuietPage(peer, onAsk = { askNear = peer },
                        onMessage = { quietFor = null; chatViewModel.showPrivateChatSheet(peer) },
                        onFind = { quietFor = null; goFind(peer, false) })
                }
            }
        }
    }
    // Close-range Find: a friend asked this phone to flash and I said yes. Over everything.
    val flashing by com.bitchat.android.mosh.MoshFlash.active.collectAsState()
    flashing?.let { FlashScreen(it) }
    safetyFor?.let { peer ->
        Box(Modifier.fillMaxSize().statusBarsPadding().background(MaterialTheme.colorScheme.background)) {
            androidx.activity.compose.BackHandler { safetyFor = null }
            MoshPage("Check it's really them", { safetyFor = null }) {
                SafetyCodePage(peer, onRemove = {
                    MoshRuntime.friendFor(peer)?.let { MoshRuntime.removeFriend(context, it) }
                    safetyFor = null; profileOpen = null
                })
            }
        }
    }
}

/** What a version brought: its highlights, and a link to the full history on the website (1.6). */
@Composable
internal fun WhatsNewDialog(v: com.bitchat.android.mosh.Changes.Version, onClose: () -> Unit) {
    val context = LocalContext.current
    androidx.compose.material3.AlertDialog(onDismissRequest = onClose,
        title = { Text("What's new in ${v.version}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                v.highlights.forEach { Text("• $it", fontSize = 15.sp) }
                Text("See everything that changed", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) { openWeb(context, com.bitchat.android.mosh.Changes.HISTORY_URL) }
                        .heightIn(min = 48.dp).padding(vertical = 14.dp))
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("OK") } })
}
