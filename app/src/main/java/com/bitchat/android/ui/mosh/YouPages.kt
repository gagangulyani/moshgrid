package com.bitchat.android.ui.mosh

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.bitchat.android.mosh.Allowed
import com.bitchat.android.mosh.Changes
import com.bitchat.android.mosh.MoshImprove
import com.bitchat.android.mosh.MoshMonitor
import com.bitchat.android.mosh.MoshRuntime
import com.bitchat.android.mosh.MoshUpdater
import com.bitchat.android.onboarding.PermissionManager
import com.bitchat.android.ui.ChatViewModel
import com.bitchat.android.ui.theme.ThemePreference
import com.bitchat.android.ui.theme.ThemePreferenceManager

/** A rounded group of rows on the You pages. */
@Composable
internal fun RowCard(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(MoshShapes.Tile).background(MaterialTheme.colorScheme.surface).padding(horizontal = 16.dp, vertical = 4.dp)) { content() }
}

/** The small heading over a group of rows. */
@Composable
internal fun RowHeading(text: String) {
    Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 8.dp, top = 8.dp).semantics { heading() })
}

@Composable
private fun YouPage(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
}

/** You (1.8.1): me, three groups of rows, and the two ways to stop. Each row says only what its page doesn't make obvious. */
@Composable
internal fun YouScreen(
    name: String, onMe: () -> Unit, onLocation: () -> Unit, onMaps: () -> Unit, onNetwork: () -> Unit, onNotices: () -> Unit,
    onPreferences: () -> Unit, onImprove: () -> Unit, onAbout: () -> Unit, onTurnOff: () -> Unit, onErase: () -> Unit, notices: Int,
) {
    val prefs = MoshRuntime.prefs
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    LaunchedEffect(Unit) { com.bitchat.android.mosh.OfflineMaps.ensure(context) }
    val maps = com.bitchat.android.mosh.OfflineMaps.maps.collectAsState().value.size
    var erasing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        MoshTitle("You")
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().clip(MoshShapes.Tile).background(cs.surface).clickable(role = Role.Button, onClick = onMe).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                MoshAvatar(name.ifBlank { "?" }, com.bitchat.android.mosh.ProfilePhotoBook.ME, 56.dp)
                Column(Modifier.weight(1f)) {
                    Text(name.ifBlank { "No name yet" }, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                    Text("Edit name and photo", fontSize = 15.sp, color = cs.onSurfaceVariant)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = cs.onSurfaceVariant)
            }
            RowCard {
                MoshActionRow("Location", if (prefs.shareLocation) "Friends can see you" else "Friends can't see you", Icons.Outlined.LocationOn, onLocation)
                MoshActionRow("Offline maps", if (maps == 0) "For when there's no signal" else "$maps saved", Icons.Outlined.Map, onMaps)
                MoshActionRow("Network", when {
                    prefs.bluetooth && prefs.internet -> "Bluetooth and internet on"
                    prefs.bluetooth -> "Bluetooth only"
                    prefs.internet -> "Internet only"
                    else -> "Off. Friends can't reach you"
                }, Icons.Outlined.SignalCellularAlt, onNetwork)
            }
            RowCard {
                MoshActionRow("Notifications", when (notices) { 0 -> null; 1 -> "1 needs you"; else -> "$notices need you" }, Icons.Outlined.Notifications, onNotices)
                MoshActionRow("Preferences", null, Icons.Outlined.Tune, onPreferences)
                MoshActionRow("Help improve", null, Icons.Outlined.BugReport, onImprove)
                MoshActionRow("About", appVersion(context), Icons.Outlined.Info, onAbout)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onTurnOff, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                    Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null, modifier = Modifier.padding(end = 8.dp).size(20.dp), tint = cs.onSurface)
                    Text("Turn off", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = cs.onSurface)
                }
                OutlinedButton(onClick = { erasing = true }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.padding(end = 8.dp).size(20.dp), tint = cs.error)
                    Text("Erase all", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = cs.error)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
    if (erasing) AlertDialog(onDismissRequest = { erasing = false },
        title = { Text("Erase everything?") },
        text = { Text("Your friends, chats, groups, photos and saved maps go from this phone for good. Friends have to add you again." +
            if (MoshRuntime.help.activeAlertId != null) " Your call for help ends, and friends are told." else "") },
        confirmButton = { TextButton(onClick = { erasing = false; onErase() }) { Text("Erase everything", color = cs.error) } },
        dismissButton = { TextButton(onClick = { erasing = false }) { Text("Cancel") } })
}

/** My name and photo, the two things friends see about me. */
@Composable
internal fun MePage(name: String, onSave: (String) -> Unit) {
    var typed by rememberSaveable { mutableStateOf(name) }
    val save = { if (typed.isNotBlank()) onSave(typed.trim()) }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        MyPhotoAvatar(typed, 112.dp)
        OutlinedTextField(value = typed, onValueChange = { typed = it.take(24) }, singleLine = true, label = { Text("Your name") },
            isError = typed.isBlank(), supportingText = { Text("Only friends you add see your name and photo.") }, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }))
        Button(onClick = save, enabled = typed.isNotBlank(), modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text("Save", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
        }
    }
}

/** Who sees where I am, and whether the phone lets them. */
@Composable
internal fun LocationPage(onFriend: (String) -> Unit) {
    val prefs = MoshRuntime.prefs
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var share by remember { mutableStateOf(prefs.shareLocation) }
    var friends by remember { mutableStateOf(MoshRuntime.mutualFriends()) }
    var paused by remember { mutableStateOf(prefs.pausedFriends) }
    // A friend's profile opens over this page and can change both.
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1_000); friends = MoshRuntime.mutualFriends(); paused = prefs.pausedFriends } }
    val off = friends.filter { it.peerID in paused }
    val returns = rememberReturns()
    var answers by remember { mutableIntStateOf(0) }
    val allow = rememberAllow { answers++ }
    val permissions = remember { PermissionManager(context) }
    val precise = remember(returns, answers) { Allowed.location(context) }
    val rough = remember(returns, answers) { Allowed.roughLocation(context) }
    val on = remember(returns, answers) {
        (context.getSystemService(android.content.Context.LOCATION_SERVICE) as? android.location.LocationManager)
            ?.let { androidx.core.location.LocationManagerCompat.isLocationEnabled(it) } != false
    }
    YouPage {
        RowCard {
            MoshSwitchRow("Share my location", when {
                !share -> "Nobody can find you"
                friends.isEmpty() -> "With friends, once you add some"
                off.isEmpty() -> if (friends.size == 1) "With ${friends[0].displayName}" else "With all ${friends.size} friends"
                else -> "With ${friends.size - off.size} of ${friends.size} friends"
            }, share) { share = it; prefs.shareLocation = it }
        }
        if (share && off.isNotEmpty()) RowCard {
            off.forEach { f ->
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button) { onFriend(f.peerID) }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    MoshAvatar(f.displayName, f.peerID, 42.dp)
                    Column(Modifier.weight(1f)) {
                        Text("Paused for ${f.displayName}", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text("They can't see where you are", fontSize = 14.sp, color = cs.onSurfaceVariant)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = cs.onSurfaceVariant)
                }
            }
        }
        Text("Friends see you while this is on, even when MoshGrid is closed. Calling for help always sends your place, also to paused friends.",
            fontSize = 15.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
        RowCard {
            MoshActionRow("Phone's Location", when {
                rough -> "Approximate only. Tap to allow the precise one"
                !precise -> "Not allowed. Tap to allow"
                !on -> "Off. Tap to turn it on"
                else -> "On, precise"
            }, Icons.Outlined.LocationOn) {
                if (!precise) allow(Allowed.LOCATION)
                else if (!on) openSettingFor(context, com.bitchat.android.mosh.Notices.Id.LOCATION_OFF)
            }
            val always = permissions.getBackgroundLocationPermission()
            val restarts = remember(returns, answers) { always != null && permissions.isBackgroundLocationGranted() }
            MoshActionRow("After a restart", when {
                restarts -> "Friends see you again by itself"
                always != null && precise -> "Tap the notification to share again. Or tap here and pick Allow all the time"
                else -> "Tap the notification to share again"
            }, Icons.Outlined.RestartAlt) { if (always != null && precise && !restarts) allow(listOf(always)) }
        }
    }
}

/** How MoshGrid looks, rings, what friends are told, and who is blocked. */
@Composable
internal fun PreferencesPage(chatViewModel: ChatViewModel) {
    val prefs = MoshRuntime.prefs
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    var ring by remember { mutableStateOf(prefs.letFriendsRing) }
    var receipts by remember { mutableStateOf(prefs.readReceipts) }
    val theme by ThemePreferenceManager.themeFlow.collectAsState()
    val returns = rememberReturns()
    val silent = remember(returns) { ringsOnSilent(context) }
    YouPage {
        RowHeading("Look")
        Row(Modifier.fillMaxWidth().clip(MoshShapes.Pill).background(cs.surface).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(ThemePreference.Dark to "Dark", ThemePreference.Light to "Light", ThemePreference.System to "Phone's").forEach { (pref, label) ->
                val on = theme == pref
                Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(MoshShapes.Pill).background(if (on) cs.primary else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton) { ThemePreferenceManager.set(context, pref) }, contentAlignment = Alignment.Center) {
                    Text(label, fontWeight = FontWeight.SemiBold, color = if (on) cs.onPrimary else cs.onSurface)
                }
            }
        }
        RowHeading("Rings and Help")
        RowCard {
            MoshSwitchRow("Let friends ring me", if (ring) "A friend can make your phone ring for 30 seconds" else "Rings arrive quietly. Calls for help still ring", ring) {
                prefs.letFriendsRing = it; ring = it
            }
            // Only Android can grant this, on its own page: the switch shows the answer and opens that page.
            MoshSwitchRow("Help rings on silent", if (silent) "Calls for help ring even in Do Not Disturb" else "Needs Do Not Disturb access", silent) { openSilentSetting(context) }
        }
        RowHeading("Privacy")
        RowCard {
            MoshSwitchRow("Show when I've read messages", if (receipts) null else "You don't see when friends have read yours either", receipts) {
                prefs.readReceipts = it; receipts = it
            }
        }
        BlockedList(chatViewModel)
    }
}

/** 1.8 (W5.4): people I blocked, each with Unblock. Unblocking doesn't make them a friend again. */
@Composable
private fun BlockedList(chatViewModel: ChatViewModel) {
    val version by chatViewModel.blockedVersion.collectAsState()
    val blocked = remember(version) { chatViewModel.blockedPeople() }
    var asking by remember { mutableStateOf<Pair<String, String>?>(null) }
    RowHeading("Blocked")
    if (blocked.isEmpty()) Text("Nobody. Block someone from their profile.", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 8.dp))
    else RowCard {
        blocked.forEach { (fp, name) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, fontSize = 17.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { asking = fp to name }, modifier = Modifier.heightIn(min = 48.dp)
                    .semantics { contentDescription = "Unblock $name" }) { Text("Unblock", fontWeight = FontWeight.SemiBold) }
            }
        }
    }
    asking?.let { (fp, name) ->
        AlertDialog(onDismissRequest = { asking = null },
            title = { Text("Unblock $name?") },
            text = { Text("Their messages can reach you again. To be friends again, add each other again.") },
            confirmButton = { TextButton(onClick = { asking = null; chatViewModel.unblock(fp) }) { Text("Unblock") } },
            dismissButton = { TextButton(onClick = { asking = null }) { Text("Cancel") } })
    }
}

/** The two reports (both off until switched on here), writing to us, and everything that is kept for them. */
@Composable
internal fun ImprovePage(onReport: () -> Unit) {
    val context = LocalContext.current
    val prefs = MoshRuntime.prefs
    val cs = MaterialTheme.colorScheme
    var monitoring by remember { mutableStateOf(prefs.monitoringOptIn) }
    var improve by remember { mutableStateOf(prefs.improveOptIn) }
    var sending by remember { mutableStateOf(prefs.improveSend) }
    var askSend by remember { mutableStateOf(MoshImprove.needsSendAnswer(prefs)) }
    var kept by remember { mutableStateOf(MoshImprove.stored(prefs)) }
    var showKept by remember { mutableStateOf(false) }
    YouPage {
        RowCard {
            MoshSwitchRow("Send crash reports", if (monitoring && !prefs.internet) "Waiting: Internet is off in Network" else "No messages, names or places", monitoring) {
                monitoring = it; prefs.monitoringOptIn = it
                com.bitchat.android.mosh.monitor.Monitoring.init(context.applicationContext as android.app.Application, prefs)
            }
            MoshSwitchRow("Share how searches went", if (improve && !sending) "Kept on this phone only" else "Only: how long, found or not", improve) {
                improve = it; MoshImprove.setOptIn(prefs, it)
                kept = MoshImprove.stored(prefs); sending = prefs.improveSend; askSend = false
            }
        }
        if (askSend) Column(Modifier.fillMaxWidth().background(cs.surfaceVariant, MoshShapes.Card).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(MoshImprove.ASK_SEND, fontSize = 15.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { MoshImprove.answerSend(prefs, false); askSend = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Keep on this phone only") }
                Button(onClick = { MoshImprove.answerSend(prefs, true); sending = true; askSend = false }, modifier = Modifier.heightIn(min = 48.dp),
                    shape = MoshShapes.Pill) { Text("Send them") }
            }
        }
        Why("What exactly is sent?", listOf("Crash reports: what went wrong in the app, your phone model and Android version. They go to MoshGrid's own server.") +
            MoshImprove.KEPT.map { "Searches: $it" } + listOf(MoshImprove.NEVER, MoshImprove.WHERE, "Turning a switch off stops it straight away."))
        RowCard {
            MoshActionRow("Report a problem", "Tell us what went wrong", Icons.Outlined.ChatBubbleOutline, onReport)
            MoshActionRow("See what's kept", if (kept.isEmpty()) "Nothing about searches" else "${kept.size} ${if (kept.size == 1) "search" else "searches"}, on this phone",
                Icons.Outlined.Info) { showKept = !showKept }
            if (showKept) Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                kept.reversed().forEach { r ->
                    Text("${r.outcome} · ${r.duration} · closest: ${r.closest} · their location: ${r.locationAge} · light: ${r.lightAnswer} · ${r.version}",
                        fontSize = 14.sp, color = cs.onSurfaceVariant)
                }
                MoshActionRow("Share diagnostics", "Counts of what happened in the app. You choose who gets it", Icons.Outlined.Share) { shareDiagnostics(context) }
            }
        }
    }
}

private fun shareDiagnostics(context: android.content.Context) {
    // Recording the share also creates the log, so the button works on a fresh install or after a wipe.
    MoshMonitor.event(context, "diagnostics_shared")
    val file = MoshMonitor.fieldLog(context).file
    if (!file.exists()) return
    runCatching {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share diagnostics").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { MoshMonitor.failed("share_failed", it) }
}

/** The version people see, e.g. "1.1.0" (the build's "-moshgrid" suffix is for Android, not for reading). */
internal fun appVersion(context: android.content.Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        ?.removeSuffix("-moshgrid") ?: ""

/** Which version, its update, sharing the app, the fine print, and who made it. */
@Composable
internal fun AboutPage(onUpdate: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val version = remember { appVersion(context) }
    val thisVersion = remember { Changes.find(Changes.load(context), version) }
    var showNew by remember { mutableStateOf(false) }
    var maker by remember { mutableStateOf(false) }
    YouPage {
        Text("MoshGrid $version", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics { heading() })
        RowCard {
            UpdateRow(onUpdate)
            MoshActionRow("What's new", null, Icons.Outlined.NewReleases) { if (thisVersion != null) showNew = true else openWeb(context, Changes.HISTORY_URL) }
            MoshActionRow("Share MoshGrid", "A link to get the app", Icons.Outlined.Share) { shareMoshGrid(context) }
        }
        RowCard {
            MoshActionRow("Privacy", null, Icons.Outlined.Shield) { openWeb(context, PRIVACY_URL) }
            MoshActionRow("Terms", null, Icons.Outlined.Info) { openWeb(context, TERMS_URL) }
            MoshActionRow("Source code", null, Icons.Outlined.Code) { openWeb(context, "https://github.com/gagangulyani/moshgrid") }
        }
        RowCard {
            MoshActionRow("Made by Gagan Deep Singh", if (maker) null else "Contact and links", null) { maker = !maker }
            if (maker) {
                MoshActionRow("Email", "gagangulyanig@gmail.com", null) {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:gagangulyanig@gmail.com"))
                            .putExtra(Intent.EXTRA_SUBJECT, "MoshGrid").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }.onFailure {
                        MoshMonitor.failed("open_link_failed", it)
                        android.widget.Toast.makeText(context, "No email app found. Write to gagangulyanig@gmail.com", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
                MoshActionRow("LinkedIn", null, null) { openWeb(context, "https://www.linkedin.com/in/gagan-gulyani") }
                MoshActionRow("X", null, null) { openWeb(context, "https://x.com/GaganGulyani") }
                MoshActionRow("Instagram", null, null) { openWeb(context, "https://www.instagram.com/life_of_gulyani") }
            }
        }
        Text("MoshGrid calls your friends, not emergency services. In danger, call 112.", fontSize = 15.sp, color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp))
    }
    if (showNew && thisVersion != null) WhatsNewDialog(thisVersion) { showNew = false }
}

/** The update's state in one line; a tap opens the Update page. */
@Composable
private fun UpdateRow(onUpdate: () -> Unit) {
    val context = LocalContext.current
    if (com.bitchat.android.BuildConfig.PLAY_STORE) {
        MoshActionRow("Updates", "Google Play keeps MoshGrid up to date", Icons.Outlined.Refresh) {
            openWeb(context, "https://play.google.com/store/apps/details?id=" + context.packageName)
        }
        return
    }
    val state by MoshUpdater.state.collectAsState()
    val check by MoshUpdater.check.collectAsState()
    val idle = state == MoshUpdater.State.Idle
    val line = if (idle && check == MoshUpdater.Check.None) "MoshGrid checks by itself every few hours"
        else com.bitchat.android.mosh.UpdateCopy.of(state, check, alertLive = false, confirms = false).title
    MoshActionRow(if (idle) "Check for updates" else "Update", line, Icons.Outlined.Refresh) {
        // "Check for updates" does what it says; the page shows the answer.
        if (idle) MoshUpdater.checkNow(context)
        onUpdate()
    }
}
