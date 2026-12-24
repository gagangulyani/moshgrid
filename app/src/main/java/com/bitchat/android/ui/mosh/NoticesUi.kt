package com.bitchat.android.ui.mosh

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.BluetoothDisabled
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.bitchat.android.mosh.Changes
import com.bitchat.android.mosh.HelpNotifier
import com.bitchat.android.mosh.KeepRunning
import com.bitchat.android.mosh.MoshInvites
import com.bitchat.android.mosh.MoshMonitor
import com.bitchat.android.mosh.MoshRuntime
import com.bitchat.android.mosh.MoshUpdater
import com.bitchat.android.mosh.Notices
import com.bitchat.android.mosh.TakeOver
import com.bitchat.android.mosh.UpdateCopy

/** What the phone's own settings say, read again on coming back to MoshGrid and every 3 s while it's open. */
internal fun phoneFacts(context: Context) = Notices.Facts(
    canNotify = HelpNotifier.canAlert(context),
    bluetoothAllowed = com.bitchat.android.mosh.Allowed.bluetooth(context),
    locationAllowed = com.bitchat.android.mosh.Allowed.location(context),
    bluetoothOn = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager)?.adapter?.isEnabled != false,
    locationOn = (context.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager)
        ?.let { androidx.core.location.LocationManagerCompat.isLocationEnabled(it) } != false,
    canFullScreen = TakeOver.canFullScreen(context),
    backgroundOff = KeepRunning.backgroundOff(context),
    batteryLimited = !KeepRunning.unrestricted(context),
    losesPermissions = KeepRunning.losesPermissions(context),
    nowMs = System.currentTimeMillis(),
)

/** What needs the person now. The banners, the bell and the Notifications page all read this. */
@Composable
internal fun rememberNoticeFacts(myAlertOn: Boolean): Notices.Facts {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var facts by remember { mutableStateOf(phoneFacts(context)) }
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) { facts = phoneFacts(context); kotlinx.coroutines.delay(3_000) }
        }
    }
    val alerts by MoshRuntime.store.activeHelp.collectAsState()
    val requests by MoshInvites.requests.collectAsState()
    val update by MoshUpdater.state.collectAsState()
    val stop by MoshRuntime.lastStop.collectAsState()
    val me by MoshRuntime.myLocation.collectAsState()
    return facts.copy(
        stop = stop,
        myAlertOn = myAlertOn,
        alerts = alerts.map { (peer, h) -> Notices.FriendAlert(peer, MoshRuntime.friends.displayName(peer) ?: "A friend", h.raisedAtMs, h.note, h.alertId,
            away = helpAway(me, h), noPlace = com.bitchat.android.mosh.HelpRepeater.isLocationUnknown(h)) },
        requests = requests.map { it.noiseKeyHex to it.name },
        update = update,
    )
}

/** Opens the settings screen that fixes [id]; a phone without that screen gets MoshGrid's own settings page. */
internal fun openSettingFor(context: Context, id: Notices.Id) {
    val intent = when (id) {
        Notices.Id.NOTIFICATIONS_OFF -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        Notices.Id.BLUETOOTH_OFF -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        Notices.Id.LOCATION_OFF -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        Notices.Id.FULL_SCREEN_OFF -> TakeOver.fullScreenSettings(context)
        Notices.Id.BATTERY -> return KeepRunning.askBattery(context)
        Notices.Id.NOT_ALLOWED, Notices.Id.BACKGROUND_OFF, Notices.Id.UNUSED_APP -> return KeepRunning.openAppSettings(context)
        else -> return
    }
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure {
        MoshMonitor.failed("settings_open_failed", it)
        runCatching {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

private fun iconOf(id: Notices.Id): ImageVector = when (id) {
    Notices.Id.MY_ALERT, Notices.Id.FRIENDS_ALERT -> Icons.Outlined.Warning
    Notices.Id.REQUESTS -> Icons.Outlined.PersonAdd
    Notices.Id.UPDATE -> Icons.Outlined.SystemUpdate
    Notices.Id.NOTIFICATIONS_OFF -> Icons.Outlined.NotificationsOff
    Notices.Id.BLUETOOTH_OFF -> Icons.Outlined.BluetoothDisabled
    Notices.Id.NOT_ALLOWED, Notices.Id.LOCATION_OFF -> Icons.Outlined.LocationOff
    Notices.Id.FULL_SCREEN_OFF -> Icons.Outlined.Fullscreen
    Notices.Id.BACKGROUND_OFF, Notices.Id.BATTERY, Notices.Id.UNUSED_APP, Notices.Id.STOPPED -> Icons.Outlined.BatteryAlert
}

/** One notice as a rounded tile: icon, bold title, at most one short line, and one pill action that does something. */
@Composable
internal fun NoticeTile(n: Notices.Notice, onClose: (() -> Unit)?, onTap: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val help = n.level == Notices.Level.HELP
    val bg = when (n.level) {
        Notices.Level.HELP -> MoshColors.Red
        Notices.Level.WARN -> MoshColors.Amber.copy(alpha = 0.18f).compositeOver(cs.surface)
        Notices.Level.INFO -> cs.surface
    }
    // Red Help tiles always carry white text; the others follow the theme so both themes stay readable.
    val fg = if (help) Color.White else cs.onSurface
    val button: @Composable (Modifier) -> Unit = { m ->
        Button(onClick = onTap, modifier = m.heightIn(min = 48.dp), shape = MoshShapes.Pill,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp),
            colors = if (help) ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
            else ButtonDefaults.buttonColors(containerColor = cs.primary, contentColor = cs.onPrimary)) {
            Text(n.action, fontWeight = FontWeight.Bold)
        }
    }
    // A small phone or large text: the button goes under the words instead of squeezing them.
    val tight = tightScreen()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(MoshShapes.Card).background(bg)
        .padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(iconOf(n.id), contentDescription = null, tint = fg, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(n.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = fg)
            if (n.line != null) Text(n.line, fontSize = 14.sp, color = if (help) Color.White else cs.onSurfaceVariant)
        }
        if (!tight) button(Modifier)
        if (onClose != null) IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Filled.Close, contentDescription = "Hide: ${n.title}", tint = fg)
        }
    }
    if (tight) button(Modifier.fillMaxWidth())
    }
}

/** Too little width for a word, an icon and a button side by side. */
@Composable
internal fun tightScreen(): Boolean {
    val c = androidx.compose.ui.platform.LocalConfiguration.current
    return c.screenWidthDp / c.fontScale < 350f
}

/** The bell in the Chats header, with a dot while something needs you. */
@Composable
internal fun NoticesBell(notices: List<Notices.Notice>, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    // A note from MoshGrid's maker not opened yet also lights the bell: it has no place on Chats any more.
    val news = com.bitchat.android.mosh.MoshAnnouncements.current.collectAsState().value != null
    Box {
        IconButton(onClick = onClick, modifier = Modifier.size(48.dp).semantics {
            contentDescription = if (notices.isNotEmpty()) "Notifications, ${notices.size} need you" else if (news) "Notifications, news from MoshGrid" else "Notifications"
        }) { Icon(Icons.Outlined.Notifications, contentDescription = null) }
        if (notices.isNotEmpty() || news) Box(Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 11.dp).size(10.dp).clip(CircleShape)
            .background(when {
                notices.any { it.level == Notices.Level.HELP } -> MoshColors.Red
                notices.any { it.level == Notices.Level.WARN } -> MoshColors.Amber
                else -> cs.primary
            }))
    }
}

/** Everything that needs you in one place, also what you closed as a banner. */
@Composable
internal fun NoticesPage(notices: List<Notices.Notice>, onAnnouncements: () -> Unit, onTap: (Notices.Notice) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val mine = remember { com.bitchat.android.mosh.Changes.find(com.bitchat.android.mosh.Changes.load(context), appVersion(context)) }
    var showNew by remember { mutableStateOf(false) }
    if (showNew && mine != null) WhatsNewDialog(mine) { showNew = false }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (notices.isEmpty()) Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(40.dp))
            Text("No notices right now", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("Friend requests, updates and anything that stops friends reaching you show up here.", fontSize = 15.sp,
                color = cs.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        // Friends first: an alert or a request is a person waiting.
        listOf("From friends" to notices.filter { it.id in FROM_FRIENDS }, "Needs you" to notices.filter { it.id !in FROM_FRIENDS }).forEach { (title, some) ->
            if (some.isNotEmpty()) Box(Modifier.padding(horizontal = 16.dp)) { RowHeading(title) }
            some.forEach { n -> NoticeTile(n, onClose = null) { onTap(n) } }
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.padding(horizontal = 16.dp)) {
            Column(Modifier.fillMaxWidth().clip(MoshShapes.Tile).background(cs.surface).padding(horizontal = 16.dp, vertical = 4.dp)) {
                val newest = com.bitchat.android.mosh.MoshAnnouncements.history.collectAsState().value.firstOrNull()
                MoshActionRow("From MoshGrid", newest?.let { com.bitchat.android.mosh.MessageMarkup.preview(it.text).lineSequence().first() } ?: "News from the people who make it",
                    Icons.Outlined.Campaign, onAnnouncements)
                mine?.let { v -> MoshActionRow("What's new", "In MoshGrid ${v.version}", Icons.Outlined.SystemUpdate) { showNew = true } }
            }
        }
        // Switches only this phone's maker has. No app can read or ask for them, so the steps stay here to look up.
        Box(Modifier.padding(horizontal = 16.dp)) { KeepRunningSteps() }
    }
}

private val FROM_FRIENDS = setOf(Notices.Id.FRIENDS_ALERT, Notices.Id.REQUESTS)

/** The update: which version, how far along, what it brings, and the one thing to press. */
@Composable
internal fun UpdatePage(version: String) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val state by MoshUpdater.state.collectAsState()
    val check by MoshUpdater.check.collectAsState()
    // activeHelp is watched so the page changes when an alert starts or ends.
    val alerts by MoshRuntime.store.activeHelp.collectAsState()
    val screen = UpdateCopy.of(state, check, alertLive = alerts.isNotEmpty() || MoshUpdater.alertLive(), confirms = android.os.Build.VERSION.SDK_INT < 31)
    val u = when (val s = state) {
        is MoshUpdater.State.Available -> s.update; is MoshUpdater.State.Downloading -> s.update; is MoshUpdater.State.Ready -> s.update
        is MoshUpdater.State.Installing -> s.update; is MoshUpdater.State.NeedsConfirm -> s.update; is MoshUpdater.State.Failed -> s.update
        MoshUpdater.State.Idle -> null
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.fillMaxWidth().clip(MoshShapes.Tile).background(cs.surface).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (u == null) "Version $version" else version, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = cs.onSurfaceVariant)
                if (u != null) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "to", tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    Text(u.versionName, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = cs.primary)
                }
            }
            Text(screen.title, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            (state as? MoshUpdater.State.Downloading)?.let { d ->
                LinearProgressIndicator(progress = { d.percent / 100f }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(MoshShapes.Pill))
                Text("${d.percent}%", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            if (state is MoshUpdater.State.Installing || check is MoshUpdater.Check.Checking)
                LinearProgressIndicator(Modifier.fillMaxWidth().height(8.dp).clip(MoshShapes.Pill))
            Text(screen.line, fontSize = 15.sp, color = cs.onSurfaceVariant)
            screen.button?.let { (label, what) ->
                PillButton(label, primary = true, icon = if (what == UpdateCopy.Do.CHECK || label == "Try again") Icons.Outlined.Refresh else Icons.Outlined.Download) {
                    when (what) {
                        UpdateCopy.Do.CHECK -> MoshUpdater.checkNow(context)
                        UpdateCopy.Do.START -> MoshUpdater.start(context)
                        UpdateCopy.Do.START_ANYWAY -> MoshUpdater.start(context, evenDuringAlert = true)
                        UpdateCopy.Do.CONFIRM -> MoshUpdater.openConfirm(context)
                    }
                }
            }
        }
        if (u != null && u.highlights.isNotEmpty()) Column(Modifier.fillMaxWidth().clip(MoshShapes.Tile).background(cs.surface).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("What's new in ${u.versionName}", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            u.highlights.forEach { Text("• $it", fontSize = 15.sp) }
        }
        Column(Modifier.fillMaxWidth().clip(MoshShapes.Tile).background(cs.surface).padding(horizontal = 16.dp, vertical = 4.dp)) {
            MoshActionRow("Version history", "Every update and what it brought", Icons.Outlined.SystemUpdate) { openWeb(context, Changes.HISTORY_URL) }
        }
        Spacer(Modifier.height(16.dp))
    }
}
