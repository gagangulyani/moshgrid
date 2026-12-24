package com.bitchat.android.ui.mosh

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.KeepOn
import com.bitchat.android.mosh.KeepOn.Row as KRow
import com.bitchat.android.mosh.KeepRunning
import com.bitchat.android.mosh.MoshMonitor
import com.bitchat.android.mosh.MoshRuntime

/** Bumped by every "My phone doesn't allow this", so every page that shows the rows (Phone check under its dialog too) sees it at once. */
private val keepOnChanges = androidx.compose.runtime.mutableIntStateOf(0)

/** The keep-running rows, read again each time the person comes back from the phone's settings or a row is confirmed. */
@Composable
internal fun rememberKeepOn(): Pair<KeepOn.Facts, (KRow) -> Unit> {
    val context = LocalContext.current
    val returns = rememberReturns()
    val changes = keepOnChanges.intValue
    val confirmed = remember(changes) { MoshRuntime.prefs.keepOnConfirmed.mapNotNull { n -> KRow.entries.find { it.name == n } }.toSet() }
    val facts = remember(returns, confirmed) { KeepOn.read(context, confirmed) }
    return facts to { row ->
        MoshRuntime.prefs.keepOnConfirmed = (confirmed + row).map { it.name }.toSet()
        keepOnChanges.intValue++
    }
}

/** Set-up step: every row must be done, or marked as missing on this phone, before Continue works. */
@Composable
internal fun KeepOnRows(facts: KeepOn.Facts, onConfirm: (KRow) -> Unit) {
    val context = LocalContext.current
    val maker = facts.maker.replaceFirstChar { it.uppercase() }
    // Rows whose Fix was tapped: they then offer the way out, so a phone without the switch can't trap anyone.
    var tried by remember { mutableStateOf(emptySet<KRow>()) }
    fun fix(row: KRow, open: () -> Unit) { tried = tried + row; open() }
    fun pass(row: KRow) { MoshMonitor.event(context, "keep_on_passed_" + row.name.lowercase()); onConfirm(row) }
    for (row in KeepOn.rows(facts)) {
        val done = KeepOn.done(row, facts)
        when (row) {
            KRow.BATTERY -> KeepOnCard(Icons.Outlined.BatteryChargingFull, "Battery: Unrestricted",
                "So your phone doesn't stop MoshGrid to save battery", done, row in tried,
                notHere = "My phone doesn't allow this", onFix = {
                    fix(row) { if (facts.backgroundRestricted) KeepRunning.openAppSettings(context) else KeepRunning.askBattery(context) }
                }, onDone = null, onPass = { pass(row) })
            KRow.AUTOSTART -> KeepOnCard(Icons.Outlined.RocketLaunch, "Autostart",
                "$maker phones turn this off for new apps. Turn it on for MoshGrid", done, row in tried,
                notHere = "I can't find it", onFix = { fix(row) { KeepRunning.openAppSettings(context) } },
                onDone = { onConfirm(row) }, doneLabel = "It's on", onPass = { pass(row) })
            KRow.SLEEPING -> KeepOnCard(Icons.Outlined.Bedtime, "Sleeping apps",
                "Samsung puts apps to sleep. Take MoshGrid off Sleeping and Deep sleeping apps", done, row in tried,
                notHere = "I can't find it", onFix = { fix(row) { KeepRunning.openBatterySettings(context) } },
                onDone = { onConfirm(row) }, doneLabel = "It's off the list", onPass = { pass(row) })
            KRow.UNUSED_APPS -> KeepOnCard(Icons.Outlined.PowerSettingsNew, "Pause app activity if unused",
                "Switch it off, or Android takes away location and Bluetooth between gigs", done, row in tried,
                notHere = "My phone doesn't allow this", onFix = { fix(row) { KeepRunning.openAppSettings(context) } },
                onDone = null, onPass = { pass(row) })
        }
    }
    KeepRunningSteps()
}

/**
 * One row: Fix until done, then a tick. After Fix, a switch Android can't read asks [doneLabel] / [notHere];
 * one it can read offers only [notHere], for phones that don't have it.
 */
@Composable
private fun KeepOnCard(icon: ImageVector, title: String, why: String, done: Boolean, tried: Boolean, notHere: String,
                       onFix: () -> Unit, onDone: (() -> Unit)?, onPass: () -> Unit, doneLabel: String = "Done") {
    val cs = MaterialTheme.colorScheme
    MoshCard {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                IconBubble(if (done) Icons.Filled.Check else icon, if (done) cs.primary else cs.secondary)
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (done) Text("Done", color = cs.primary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            if (!done) {
                Text(why, fontSize = 15.sp, color = cs.onSurfaceVariant)
                // Buttons under the text, so the title keeps the full width in a narrow dialog.
                Button(onClick = onFix, modifier = Modifier.heightIn(min = 48.dp)) { Text("Fix", fontWeight = FontWeight.Bold) }
                if (tried) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onDone != null) OutlinedButton(onClick = onDone, modifier = Modifier.heightIn(min = 48.dp)) { Text(doneLabel, fontWeight = FontWeight.Bold) }
                    TextButton(onClick = onPass, modifier = Modifier.heightIn(min = 48.dp)) { Text(notHere) }
                }
            }
        }
    }
}

/** From "MoshGrid was off" ([stopped]), or once for people who set up before the step: the same rows, in a dialog. */
@Composable
internal fun KeepOnDialog(stopped: Boolean = true, onClose: () -> Unit) {
    val (facts, confirm) = rememberKeepOn()
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Keep MoshGrid on in your pocket") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!stopped) Text("Phones stop apps to save battery. If yours stops MoshGrid, friends can't find you and your calls for help don't go out.", fontSize = 15.sp)
                else Text(if (KeepOn.left(facts) == 0) "Your phone stopped MoshGrid, so friends couldn't find you. Everything here is set; if it keeps happening, send a report from You."
                    else "Your phone stopped MoshGrid, so friends couldn't find you. These settings stop that.", fontSize = 15.sp)
                KeepOnRows(facts, confirm)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(if (KeepOn.left(facts) == 0) "Done" else "Later") } },
    )
}
