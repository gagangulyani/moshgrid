package com.bitchat.android.ui.mosh

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.Allowed
import com.bitchat.android.mosh.KeepRunning
import com.bitchat.android.mosh.MoshRuntime
import com.bitchat.android.mosh.Notices
import com.bitchat.android.mosh.PhoneCheck
import com.bitchat.android.ui.ChatViewModel

/** Bumped by Phone check's own switches, so their rows change at once and not at the next 2 s look. */
private val switchChanges = androidx.compose.runtime.mutableIntStateOf(0)

/** Phone check's rows right now, read again on coming back from the phone's settings and every 2 s while shown. */
@Composable
internal fun rememberPhoneCheck(chatViewModel: ChatViewModel): List<PhoneCheck.Row> {
    val context = LocalContext.current
    val prefs = MoshRuntime.prefs
    val phone = rememberNoticeFacts(myAlertOn = false)
    val keepOn = rememberKeepOn().first
    val returns = rememberReturns()
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(2_000); tick++ } }
    val nearby by chatViewModel.connectedPeers.collectAsState()
    val aware = com.bitchat.android.wifiaware.WifiAwareController
    val wifiSupported by aware.supported.collectAsState()
    val wifiOn by aware.enabled.collectAsState()
    val switched = switchChanges.intValue
    val internet = remember(tick, returns, switched) { prefs.internet }
    val net = rememberNetState(internet)
    val permissions = remember { com.bitchat.android.onboarding.PermissionManager(context) }
    val facts = remember(phone, keepOn, nearby, wifiSupported, wifiOn, net, tick, returns, switched) {
        PhoneCheck.Facts(
            phone = phone, keepOn = keepOn, useBluetooth = prefs.bluetooth, useInternet = internet,
            wifi = if (wifiSupported) wifiOn else null, roughLocation = Allowed.roughLocation(context), ringsOnSilent = ringsOnSilent(context),
            restartsWithLocation = permissions.getBackgroundLocationPermission()?.let { permissions.isBackgroundLocationGranted() },
            phonesNearby = nearby.size, internetProblem = net.title.takeIf { internet && !net.good },
        )
    }
    return PhoneCheck.rows(facts)
}

/**
 * Phone check (boards PhoneCheck, PhoneOk): what's wrong on top, each with its one fix, then "Everything else" with its
 * state. The Network page's switches live here now (R13). [onBatterySteps] opens "Keep MoshGrid running".
 */
@Composable
internal fun PhoneCheckPage(chatViewModel: ChatViewModel, onBatterySteps: () -> Unit) {
    val context = LocalContext.current
    val prefs = MoshRuntime.prefs
    val cs = MaterialTheme.colorScheme
    val rows = rememberPhoneCheck(chatViewModel)
    val allow = rememberAllow()
    var keepOn by remember { mutableStateOf(false) }
    val permissions = remember { com.bitchat.android.onboarding.PermissionManager(context) }
    val fix: (PhoneCheck.Fix) -> Unit = { f ->
        when (f) {
            PhoneCheck.Fix.ALLOW_NEARBY -> allow(Allowed.BLUETOOTH + permissions.nearbyWifi())
            PhoneCheck.Fix.BLUETOOTH_SETTINGS -> openSettingFor(context, Notices.Id.BLUETOOTH_OFF)
            PhoneCheck.Fix.ALLOW_LOCATION -> allow(Allowed.LOCATION)
            PhoneCheck.Fix.LOCATION_SETTINGS -> openSettingFor(context, Notices.Id.LOCATION_OFF)
            PhoneCheck.Fix.NOTIFICATIONS -> if (!Allowed.notifications(context)) allow(Allowed.NOTIFICATIONS) else openSettingFor(context, Notices.Id.NOTIFICATIONS_OFF)
            PhoneCheck.Fix.BATTERY_STEPS -> onBatterySteps()
            PhoneCheck.Fix.KEEP_ON -> keepOn = true
            PhoneCheck.Fix.SILENT -> openSilentSetting(context)
            PhoneCheck.Fix.FULL_SCREEN -> openSettingFor(context, Notices.Id.FULL_SCREEN_OFF)
            PhoneCheck.Fix.BACKGROUND_LOCATION -> permissions.getBackgroundLocationPermission()?.let { allow(listOf(it)) }
            PhoneCheck.Fix.UNUSED_APPS -> openSettingFor(context, Notices.Id.UNUSED_APP)
        }
    }
    val flip: (PhoneCheck.Id, Boolean) -> Unit = { id, on ->
        when (id) {
            PhoneCheck.Id.BLUETOOTH, PhoneCheck.Id.USE_BLUETOOTH -> prefs.bluetooth = on
            PhoneCheck.Id.INTERNET -> prefs.internet = on
            else -> Unit
        }
        com.bitchat.android.mosh.MoshNetworkGate.apply(context, prefs)
        switchChanges.intValue++
    }
    val broken = rows.filter { it.broken }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(PhoneCheck.header(rows), fontSize = 22.sp, fontWeight = FontWeight.ExtraBold,
            color = if (broken.isEmpty()) cs.onSurface else amberText(), modifier = Modifier.padding(horizontal = 8.dp).semantics { heading() })
        if (broken.isNotEmpty()) {
            RowCard { broken.forEach { CheckLine(it, fix, flip) } }
            RowHeading("Everything else")
        }
        RowCard { rows.filterNot { it.broken }.forEach { CheckLine(it, fix, flip) } }
    }
    if (keepOn) KeepOnDialog(stopped = false) { keepOn = false }
}

/** One row of Phone check: a switch row, or a name with its state word or its one button. */
@Composable
private fun CheckLine(row: PhoneCheck.Row, fix: (PhoneCheck.Fix) -> Unit, flip: (PhoneCheck.Id, Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    if (row.id == PhoneCheck.Id.WIFI) return WifiAwareRow()
    row.switch?.let { on -> return MoshSwitchRow(row.title, row.line, on) { flip(row.id, it) } }
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 8.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (row.broken) Box(Modifier.size(10.dp).clip(CircleShape).background(amberText()))
        Column(Modifier.weight(1f)) {
            Text(row.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            row.line?.let { Text(it, fontSize = 14.sp, color = cs.onSurfaceVariant) }
        }
        val f = row.fix
        // Plain text on the card colour with a clear outline: the theme's default read as a greyed-out, disabled button.
        if (f != null && row.action != null) OutlinedButton(onClick = { fix(f) }, modifier = Modifier.heightIn(min = 48.dp),
            colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = cs.onSurface),
            border = androidx.compose.foundation.BorderStroke(1.5.dp, cs.outline)) {
            Text(row.action, fontWeight = FontWeight.Bold)
        }
        else row.state?.let { Text(it, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = cs.onSurfaceVariant) }
    }
}

/**
 * "Keep MoshGrid running" (board BatterySteps): three steps, the button that opens the phone's battery setting, and
 * this maker's extra steps. Closes by itself once the phone lets MoshGrid run.
 */
@Composable
internal fun BatteryStepsPage(onClose: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val returns = rememberReturns()
    val restricted = remember(returns) { KeepRunning.backgroundOff(context) }
    val fine = remember(returns) { KeepRunning.unrestricted(context) && !restricted }
    LaunchedEffect(fine) { if (fine) onClose() }
    Column(Modifier.fillMaxSize().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Phones like yours close apps in your pocket. Do this once.", fontSize = 17.sp, modifier = Modifier.padding(horizontal = 6.dp))
            RowCard {
                listOf("Tap the button below", "Choose Unrestricted", "Come back. We check it for you").forEachIndexed { i, step ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(Modifier.size(32.dp).clip(CircleShape).background(cs.surfaceVariant), contentAlignment = Alignment.Center) {
                            Text("${i + 1}", fontWeight = FontWeight.ExtraBold)
                        }
                        Text(step, fontSize = 17.sp)
                    }
                }
            }
            KeepRunningSteps()
        }
        PillButton("Open battery settings", primary = true) {
            if (restricted) KeepRunning.openAppSettings(context) else KeepRunning.askBattery(context)
        }
        PillButton("Not now", primary = false, onClick = onClose)
    }
}

/**
 * Wi-Fi Aware (longer range): on by default on phones that have it. Turning it on asks for the
 * Nearby Wi-Fi permission once; a denial leaves it on with "Needs Nearby Wi-Fi permission", and
 * tapping the row asks again. Never loops: it only asks when tapped.
 */
@Composable
internal fun WifiAwareRow() {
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
    MoshSwitchRow("Wi-Fi nearby", status, checked = supported && enabled, enabled = supported) { on ->
        setOn(on)
        if (on && !hasPermission) ask.launch(needed.toTypedArray())
    }
    if (supported && enabled && !hasPermission) {
        MoshActionRow("Allow Nearby Wi-Fi", "So MoshGrid can reach phones further away") { ask.launch(needed.toTypedArray()) }
    }
}

