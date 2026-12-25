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
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Smartphone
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.bitchat.android.mosh.MoshImprove
import com.bitchat.android.mosh.MoshMonitor
import com.bitchat.android.mosh.MoshRuntime
import com.bitchat.android.mosh.MoshUpdater
import com.bitchat.android.mosh.ShareUntil
import com.bitchat.android.mosh.YouLines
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

/** One row on You (board You): a round icon, the name, and one short line; [warn] colours the line amber. */
@Composable
private fun YouRow(title: String, line: String?, icon: androidx.compose.ui.graphics.vector.ImageVector, warn: Boolean = false, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        Box(Modifier.size(42.dp).clip(androidx.compose.foundation.shape.CircleShape).background(cs.surfaceVariant), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(21.dp), tint = cs.onSurface)
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.5.sp, fontWeight = FontWeight.Bold)
            if (line != null) Text(line, fontSize = 14.5.sp, color = if (warn) amberText() else cs.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = cs.onSurfaceVariant)
    }
}

/**
 * You (1.9, board You): my name and photo, then five rows, each thing in one place, and "Turn MoshGrid off".
 * [phoneCheck]: what's wrong with the phone, counted ([com.bitchat.android.mosh.PhoneCheck]).
 */
@Composable
internal fun YouScreen(
    name: String, phoneCheck: Int, onMe: () -> Unit, onWhoSees: () -> Unit, onPhoneCheck: () -> Unit, onMaps: () -> Unit,
    onSettings: () -> Unit, onAbout: () -> Unit, onTurnOff: () -> Unit,
) {
    val prefs = MoshRuntime.prefs
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    LaunchedEffect(Unit) { com.bitchat.android.mosh.OfflineMaps.ensure(context) }
    val maps = com.bitchat.android.mosh.OfflineMaps.maps.collectAsState().value
    val friends = remember { MoshRuntime.mutualFriends() }
    val paused = remember { prefs.pausedFriends }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        MoshTitle("You")
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth().clip(MoshShapes.Tile).clickable(role = Role.Button, onClick = onMe).padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(15.dp)) {
                MoshAvatar(name.ifBlank { "?" }, com.bitchat.android.mosh.ProfilePhotoBook.ME, 64.dp)
                Column(Modifier.weight(1f)) {
                    Text(name.ifBlank { "No name yet" }, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
                    Text("Edit name and photo", fontSize = 15.5.sp, color = cs.onSurfaceVariant)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = cs.onSurfaceVariant)
            }
            RowCard {
                YouRow("Who can see me", YouLines.whoSees(prefs.shareLocation, friends.size, friends.count { it.peerID in paused },
                    ShareUntil.label().takeIf { prefs.shareLocation && prefs.shareUntilMs > 0 }), Icons.Outlined.LocationOn, onClick = onWhoSees)
                YouRow("Phone check", YouLines.phoneCheck(phoneCheck), Icons.Outlined.Smartphone, warn = phoneCheck > 0, onClick = onPhoneCheck)
                YouRow("Offline maps", YouLines.maps(maps.sortedByDescending { it.savedAtMs }.map { it.name to it.bytes }), Icons.Outlined.Map, onClick = onMaps)
                YouRow("Settings", "Look, rings, privacy", Icons.Outlined.Settings, onClick = onSettings)
                YouRow("Help and about", "Report a problem, updates", Icons.Outlined.Info, onClick = onAbout)
            }
            RowCard {
                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = Role.Button, onClick = onTurnOff),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                    Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null, tint = cs.error, modifier = Modifier.size(22.dp))
                    Text("Turn MoshGrid off", fontSize = 16.5.sp, fontWeight = FontWeight.Bold, color = cs.error)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** My name and photo, the two things friends see about me (board Me). */
@Composable
internal fun MePage(name: String, onSave: (String) -> Unit) {
    var typed by rememberSaveable { mutableStateOf(name) }
    val save = { if (typed.isNotBlank()) onSave(typed.trim()) }
    val cs = MaterialTheme.colorScheme
    val (camera, gallery) = rememberPhotoTakers()
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        MyPhotoAvatar(typed, 112.dp)
        // Narrow padding and one line each: on a small phone "Gallery" broke into "Ga lle ry".
        val pad = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = camera, modifier = Modifier.heightIn(min = 48.dp), contentPadding = pad) {
                Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.padding(end = 8.dp).size(20.dp))
                Text("Camera", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }
            OutlinedButton(onClick = gallery, modifier = Modifier.heightIn(min = 48.dp), contentPadding = pad) {
                Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.padding(end = 8.dp).size(20.dp))
                Text("Gallery", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }
        }
        OutlinedTextField(value = typed, onValueChange = { typed = it.take(24) }, singleLine = true, label = { Text("Your name") },
            isError = typed.isBlank(), modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }))
        Text("Only friends see these.", fontSize = 15.sp, color = cs.onSurfaceVariant, modifier = Modifier.fillMaxWidth())
        Button(onClick = save, enabled = typed.isNotBlank(), modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text("Save", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
        }
    }
}

/**
 * Camera and Gallery for my photo. MoshGrid holds the camera permission (for codes), so Android refuses the camera app
 * until it is allowed: ask first. The shot goes to a private cache file and is gone once the photo is made from it.
 */
@Composable
private fun rememberPhotoTakers(): Pair<() -> Unit, () -> Unit> {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun use(uri: android.net.Uri, after: () -> Unit = {}) = scope.launch {
        val ok = withContext(Dispatchers.IO) { com.bitchat.android.mosh.ProfilePhotos.setMine(context, uri) }
        after()
        android.widget.Toast.makeText(context, if (ok) "Photo set. Friends get it next time they're in reach." else "Couldn't use that photo. Try another.",
            android.widget.Toast.LENGTH_SHORT).show()
    }
    val shot = remember { java.io.File(context.cacheDir, "my_photo_shot.jpg") }
    val shotUri = remember { FileProvider.getUriForFile(context, context.packageName + ".fileprovider", shot) }
    val take = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.TakePicture()) { ok ->
        if (ok) use(shotUri) { shot.delete() } else shot.delete()
    }
    fun launchCamera() = runCatching { take.launch(shotUri) }.onFailure {
        MoshMonitor.failed("camera_open_failed", it)
        android.widget.Toast.makeText(context, "No camera app found. Pick a photo from the gallery.", android.widget.Toast.LENGTH_LONG).show()
    }
    val askCamera = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { yes ->
        if (yes) launchCamera()
    }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) use(uri)
    }
    val camera = {
        val allowed = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (allowed) launchCamera() else askCamera.launch(android.Manifest.permission.CAMERA)
        Unit
    }
    val gallery = { pick.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    return camera to gallery
}

/** A choice in a group of rows: the whole row selects it, and reads as a radio button. */
@Composable
private fun ChoiceRow(label: String, on: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(selected = on, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        androidx.compose.material3.RadioButton(selected = on, onClick = null)
    }
}

/** Who can see me (board WhoSees): sharing on or off, for how long, and the friends who see it. */
@Composable
internal fun LocationPage(onFriend: (String) -> Unit) {
    val prefs = MoshRuntime.prefs
    val cs = MaterialTheme.colorScheme
    var share by remember { mutableStateOf(prefs.shareLocation) }
    var until by remember { mutableStateOf(prefs.shareUntilMs) }
    var friends by remember { mutableStateOf(MoshRuntime.mutualFriends()) }
    var paused by remember { mutableStateOf(prefs.pausedFriends) }
    // A friend's page opens over this one and can pause them; "Until 06:00" can end while it's open.
    LaunchedEffect(Unit) {
        while (true) {
            ShareUntil.check(prefs, System.currentTimeMillis())
            share = prefs.shareLocation; until = prefs.shareUntilMs
            friends = MoshRuntime.mutualFriends(); paused = prefs.pausedFriends
            kotlinx.coroutines.delay(1_000)
        }
    }
    YouPage {
        RowCard {
            MoshSwitchRow("Share where I am", "On Find, also when MoshGrid is closed", share) {
                ShareUntil.setSharing(prefs, it); share = it; until = prefs.shareUntilMs
            }
        }
        if (share) {
            RowHeading("For how long")
            RowCard {
                ChoiceRow("Until I stop", until == 0L) { ShareUntil.untilIStop(prefs); until = 0L }
                ChoiceRow(ShareUntil.label(), until > 0L) { ShareUntil.untilSix(prefs, System.currentTimeMillis()); until = prefs.shareUntilMs }
            }
        }
        if (friends.isNotEmpty()) {
            RowHeading("Friends")
            RowCard {
                friends.forEach { f ->
                    val off = f.peerID in paused
                    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = Role.Button) { onFriend(f.peerID) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        MoshAvatar(f.displayName, f.peerID, 40.dp)
                        Column(Modifier.weight(1f)) {
                            Text(f.displayName, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            if (!share || off) Text(if (off) "Paused. They can't see where you are" else "Can't see where you are",
                                fontSize = 14.sp, color = cs.onSurfaceVariant)
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = cs.onSurfaceVariant)
                    }
                }
            }
        }
        Text(when (friends.size) {
            0 -> "If you call for help, your friends see where you are."
            1 -> "If you call for help, ${friends[0].displayName} sees where you are."
            else -> "If you call for help, all ${friendsWord(friends.size)} see where you are."
        }, fontSize = 15.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
    }
}

private fun friendsWord(n: Int) = listOf("", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten").getOrElse(n) { n.toString() }

/** Settings (board Settings): look, rings and privacy, who is blocked, what we may be sent, and Erase everything. */
@Composable
internal fun SettingsPage(chatViewModel: ChatViewModel, onBlocked: () -> Unit, onErase: () -> Unit) {
    val prefs = MoshRuntime.prefs
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    var ring by remember { mutableStateOf(prefs.letFriendsRing) }
    var receipts by remember { mutableStateOf(prefs.readReceipts) }
    val theme by ThemePreferenceManager.themeFlow.collectAsState()
    val blockedVersion by chatViewModel.blockedVersion.collectAsState()
    val blocked = remember(blockedVersion) { chatViewModel.blockedPeople().size }
    var erasing by remember { mutableStateOf(false) }
    YouPage {
        RowHeading("Look")
        Row(Modifier.fillMaxWidth().clip(MoshShapes.Pill).background(cs.surface).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(ThemePreference.Dark to "Dark", ThemePreference.Light to "Light", ThemePreference.System to "Auto").forEach { (pref, label) ->
                val on = theme == pref
                Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(MoshShapes.Pill).background(if (on) cs.primary else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton) { ThemePreferenceManager.set(context, pref) }, contentAlignment = Alignment.Center) {
                    Text(label, fontWeight = FontWeight.SemiBold, color = if (on) cs.onPrimary else cs.onSurface)
                }
            }
        }
        RowHeading("Sound and privacy")
        RowCard {
            MoshSwitchRow("Friends can ring my phone", if (ring) "For 30 seconds" else "Rings arrive quietly. Calls for help still ring", ring) {
                prefs.letFriendsRing = it; ring = it
            }
            MoshSwitchRow("Show when I've read messages", if (receipts) null else "You don't see when friends have read yours either", receipts) {
                prefs.readReceipts = it; receipts = it
            }
        }
        RowCard { MoshActionRow("Blocked", YouLines.blocked(blocked), null, onBlocked) }
        SendUs()
        RowCard {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = Role.Button) { erasing = true },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = cs.error, modifier = Modifier.size(22.dp))
                Text("Erase everything", fontSize = 16.5.sp, fontWeight = FontWeight.Bold, color = cs.error)
            }
        }
    }
    if (erasing) AlertDialog(onDismissRequest = { erasing = false },
        title = { Text("Erase everything?") },
        text = { Text("Friends, chats, photos and maps go from this phone for good. Friends have to add you again." +
            if (MoshRuntime.help.activeAlertId != null) " Your call for help ends, and friends are told." else "") },
        confirmButton = { TextButton(onClick = { erasing = false; onErase() }) { Text("Erase everything", color = cs.error) } },
        dismissButton = { TextButton(onClick = { erasing = false }) { Text("Cancel") } })
}

/** Blocked people (board Blocked), each with Unblock. No date: when someone was blocked isn't kept. */
@Composable
internal fun BlockedPage(chatViewModel: ChatViewModel) {
    val version by chatViewModel.blockedVersion.collectAsState()
    val blocked = remember(version) { chatViewModel.blockedPeople() }
    val cs = MaterialTheme.colorScheme
    YouPage {
        if (blocked.isEmpty()) Text("Nobody. Block someone from their page.", fontSize = 15.sp, color = cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp))
        else RowCard {
            blocked.forEach { (fp, name) ->
                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    MoshAvatar(name, fp, 40.dp)
                    Text(name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { chatViewModel.unblock(fp) }, modifier = Modifier.heightIn(min = 48.dp)
                        .semantics { contentDescription = "Unblock $name" }) { Text("Unblock", fontWeight = FontWeight.Bold) }
                }
            }
        }
        if (blocked.isNotEmpty()) Text((if (blocked.size == 1) "Unblocking lets ${blocked[0].second} message you again." else "Unblocking lets them message you again.") +
            " To be friends, add each other again.", fontSize = 15.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
    }
}

/** "Send us": the two reports (both off until switched on here), and everything that is kept for them. */
@Composable
private fun SendUs() {
    val context = LocalContext.current
    val prefs = MoshRuntime.prefs
    val cs = MaterialTheme.colorScheme
    var monitoring by remember { mutableStateOf(prefs.monitoringOptIn) }
    var improve by remember { mutableStateOf(prefs.improveOptIn) }
    var sending by remember { mutableStateOf(prefs.improveSend) }
    var askSend by remember { mutableStateOf(MoshImprove.needsSendAnswer(prefs)) }
    var kept by remember { mutableStateOf(MoshImprove.stored(prefs)) }
    var showKept by remember { mutableStateOf(false) }
    RowHeading("Send us")
    RowCard {
        MoshSwitchRow("Crash reports", if (monitoring && !prefs.internet) "Waiting: Use internet is off in Phone check" else "No names, messages or places", monitoring) {
            monitoring = it; prefs.monitoringOptIn = it
            com.bitchat.android.mosh.monitor.Monitoring.init(context.applicationContext as android.app.Application, prefs)
        }
        MoshSwitchRow("How searches went", if (improve && !sending) "Kept on this phone only" else "Only how long, and found or not", improve) {
            improve = it; MoshImprove.setOptIn(prefs, it)
            kept = MoshImprove.stored(prefs); sending = prefs.improveSend; askSend = false
        }
        MoshActionRow("See what's kept", if (kept.isEmpty()) "Nothing about searches" else "${kept.size} ${if (kept.size == 1) "search" else "searches"}, on this phone",
            null) { showKept = !showKept }
        if (showKept) Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            kept.reversed().forEach { r ->
                Text("${r.outcome} · ${r.duration} · closest: ${r.closest} · their location: ${r.locationAge} · light: ${r.lightAnswer} · ${r.version}",
                    fontSize = 14.sp, color = cs.onSurfaceVariant)
            }
            MoshActionRow("Share diagnostics", "Counts of what happened in the app. You choose who gets it", Icons.Outlined.Share) { shareDiagnostics(context) }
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

/** Help and about (board About): report a problem, share the app, the version and its update, the fine print, the 112 line. */
@Composable
internal fun AboutPage(onUpdate: () -> Unit, onReport: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var maker by remember { mutableStateOf(false) }
    YouPage {
        RowCard {
            MoshActionRow("Report a problem", "Write to us, add screenshots", Icons.Outlined.ChatBubbleOutline, onReport)
            MoshActionRow("Share MoshGrid", "Send the app to anyone", Icons.Outlined.Share) { shareMoshGrid(context) }
        }
        RowCard { UpdateRow(onUpdate) }
        RowCard {
            MoshActionRow("Privacy", null, Icons.Outlined.Shield) { openWeb(context, PRIVACY_URL) }
            MoshActionRow("Terms", null, Icons.Outlined.Info) { openWeb(context, TERMS_URL) }
            MoshActionRow("Source code", null, Icons.Outlined.Code) { openWeb(context, "https://github.com/gagangulyani/moshgrid") }
            MoshActionRow("Who makes this", if (maker) "Gagan Deep Singh" else "Contact and links", null) { maker = !maker }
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
        Text("MoshGrid reaches friends, not emergency services. In danger, call 112.", fontSize = 15.sp, color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp))
    }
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
    val line = when {
        idle && check == MoshUpdater.Check.UpToDate -> "Newest version"
        idle && check == MoshUpdater.Check.None -> "Check for updates"
        else -> com.bitchat.android.mosh.UpdateCopy.of(state, check, alertLive = false, confirms = false).title
    }
    MoshActionRow("MoshGrid ${appVersion(context)}", line, Icons.Outlined.Refresh) {
        // "Check for updates" does what it says; the page shows the answer.
        if (idle) MoshUpdater.checkNow(context)
        onUpdate()
    }
}
