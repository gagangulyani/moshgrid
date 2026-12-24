package com.bitchat.android.ui.mosh

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.HelpAlert
import com.bitchat.android.mosh.HelpRepeater
import com.bitchat.android.mosh.LocationUpdate
import com.bitchat.android.mosh.MoshRuntime

private fun HelpAlert.place(): LocationUpdate? =
    if (HelpRepeater.isLocationUnknown(this)) null else LocationUpdate(lat, lon, accuracyM, raisedAtMs, 0)

/** How far the friend behind a Help is ("64 m"), for the red strip and the two-friends page; null without both places. */
internal fun helpAway(me: LocationUpdate?, alert: HelpAlert): String? {
    val there = alert.place() ?: return null
    return me?.let { com.bitchat.android.mosh.distanceWords(com.bitchat.android.mosh.distanceM(it.lat, it.lon, there.lat, there.lon)) }
}

/** Two or more friends need help (board HelpTwo): one row each, how far and what to look for, then Find, or Message when no place came. */
@Composable
internal fun NeedHelpPage(help: Map<String, HelpAlert>, me: LocationUpdate?, now: Long, onFind: (String) -> Unit, onMessage: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (help.isEmpty()) Text("Nobody needs help right now.", fontSize = 17.sp, modifier = Modifier.padding(8.dp))
        else MoshCard {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                help.entries.sortedByDescending { it.value.raisedAtMs }.forEach { (peer, h) ->
                    val name = MoshRuntime.friends.displayName(peer) ?: "A friend"
                    val noPlace = h.place() == null
                    val line = com.bitchat.android.mosh.Notices.helpLine(helpAway(me, h), noPlace, h.note, (now - h.raisedAtMs).coerceAtLeast(0) / 60_000)
                    Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                        MoshAvatar(name, peer, 44.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(name, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            if (line != null) Text(line, fontSize = 15.sp, color = if (noPlace) amberText() else cs.onSurfaceVariant)
                        }
                        if (noPlace) androidx.compose.material3.Button(onClick = { onMessage(peer) }, modifier = Modifier.heightIn(min = 48.dp), shape = MoshShapes.Pill,
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = cs.surfaceVariant, contentColor = cs.onSurface)) {
                            Text("Message", fontWeight = FontWeight.Bold)
                        }
                        else androidx.compose.material3.Button(onClick = { onFind(peer) }, modifier = Modifier.heightIn(min = 48.dp), shape = MoshShapes.Pill) {
                            Text("Find", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

/** From the bell: what Android was not allowed, what each is for, and one button. Closes by itself once both are on. */
@Composable
internal fun FixPage(bluetooth: Boolean, location: Boolean, onAllow: () -> Unit, onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    LaunchedEffect(bluetooth, location) { if (bluetooth && location) onClose() }
    Column(Modifier.fillMaxSize().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Until both are on, MoshGrid only works with internet. Android needs the precise location for Bluetooth too.", fontSize = 17.sp,
                modifier = Modifier.padding(horizontal = 6.dp))
            MoshCard { Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                FixRow(Icons.Outlined.Bluetooth, "Bluetooth", "Reaches friends nearby without signal", bluetooth)
                FixRow(Icons.Outlined.LocationOn, "Precise location", "Needed to find each other", location)
            } }
        }
        PillButton("Allow", primary = true, onClick = onAllow)
        PillButton("Not now", primary = false, onClick = onClose)
    }
}

@Composable
private fun FixRow(icon: ImageVector, name: String, why: String, on: Boolean) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        IconBubble(icon, if (on) cs.primary else amberText())
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(why, fontSize = 14.sp, color = cs.onSurfaceVariant)
        }
        Text(if (on) "On" else "Off", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (on) cs.primary else amberText())
    }
}
