package com.bitchat.android.ui.mosh

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bitchat.android.mosh.KeepRunning

/** Goes up every time the person comes back to MoshGrid, so what Android allows is read again. */
@Composable
internal fun rememberReturns(): Int {
    var n by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) n++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return n
}

/**
 * Asks Android for permissions. After two refusals Android shows nothing and answers "no" at once, so the button would
 * do nothing: then MoshGrid's page in the phone's settings opens instead.
 */
@Composable
internal fun rememberAllow(onAnswer: () -> Unit = {}): (List<String>) -> Unit {
    val context = LocalContext.current
    var askedAt by remember { mutableLongStateOf(0L) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        if (stillMissing(answers) && SystemClock.elapsedRealtime() - askedAt < NO_DIALOG_MS)
            KeepRunning.openAppSettings(context)
        onAnswer()
    }
    return { wanted -> if (wanted.isNotEmpty()) { askedAt = SystemClock.elapsedRealtime(); launcher.launch(wanted.toTypedArray()) } }
}

/** Something asked for is still refused. The approximate place doesn't count as a yes to the precise one. */
internal fun stillMissing(answers: Map<String, Boolean>): Boolean {
    val goal = if (android.Manifest.permission.ACCESS_FINE_LOCATION in answers) answers - android.Manifest.permission.ACCESS_COARSE_LOCATION else answers
    return goal.isNotEmpty() && goal.values.none { it }
}

/** Nobody answers a question faster than this; slow phones need most of it to say no by themselves. */
private const val NO_DIALOG_MS = 600L

/** One permission in setup: what it is for, and Allow until it is on. */
@Composable
internal fun AllowCard(icon: ImageVector, name: String, why: String, on: Boolean, onAllow: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    MoshCard {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                IconBubble(icon, if (on) cs.primary else cs.secondary)
                Text(name, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (on) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.Check, null, tint = cs.primary, modifier = Modifier.size(20.dp))
                    Text("On", color = cs.primary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                } else Button(onClick = onAllow, modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Allow $name" }) {
                    Text("Allow", fontWeight = FontWeight.Bold)
                }
            }
            Text(why, fontSize = 15.sp, color = cs.onSurfaceVariant)
        }
    }
}

internal fun ringsOnSilent(context: Context): Boolean =
    context.getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted == true

internal fun openSilentSetting(context: Context) {
    runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { com.bitchat.android.mosh.MoshMonitor.failed("settings_open_failed", it) }
}

/** Once, after the first friend: the two settings that decide if their Alert reaches a pocket. Later it is in the bell. */
@Composable
internal fun ReadyDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val returns = rememberReturns()
    val battery = remember(returns) { KeepRunning.unrestricted(context) }
    val silent = remember(returns) { ringsOnSilent(context) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("So friends' Alerts reach your pocket") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionCard(Icons.Outlined.BatteryChargingFull, "Keep running", "Your phone may stop MoshGrid to save battery", battery, "Allow") {
                    KeepRunning.askBattery(context)
                }
                ActionCard(Icons.Outlined.NotificationsActive, "Ring on silent", "Alerts ring even in Do Not Disturb", silent, "Allow") {
                    openSilentSetting(context)
                }
                KeepRunningSteps()
                Spacer(Modifier.size(2.dp))
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(if (battery && silent) "Done" else "Later") } },
    )
}
