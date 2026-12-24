package com.bitchat.android.ui.mosh

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.PinDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.MeetHere

/**
 * Meet me here (boards MeetHere, MeetPicked, MeetWait): what it's near, who gets it and until when, then Send.
 * [picked]: a spot picked on the map, not where I'm standing (MeetPicked). [spot]: how sure my phone is of where I am.
 * [audience]/[paused]: names of who gets it and who doesn't. [onSend]: with the label (the chip word or what was typed).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MeetHereSheet(
    spot: MeetHere.Spot, locationOn: Boolean, picked: Boolean, audience: List<String>, paused: List<String>, until: String,
    startLabel: String, onDismiss: () -> Unit, onSend: (String) -> Unit, onPickOnMap: () -> Unit, onTurnOnLocation: () -> Unit,
    onTryAgain: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var near by remember { mutableStateOf(startLabel) }
    com.bitchat.android.core.ui.component.sheet.BitchatBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val sure = picked || spot == MeetHere.Spot.GOOD
            Row(Modifier.padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(when {
                        picked -> "What's it near?"
                        !locationOn -> "Your location is off"
                        sure -> "Where are you?"
                        else -> "Not sure where you are yet"
                    }, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.semantics { heading() })
                    Text(when {
                        sure -> "Friends get the way to this spot."
                        !locationOn -> "Turn it on, or pick the spot yourself."
                        else -> "A wrong spot is worse than none. Wait a moment, or pick the spot yourself."
                    }, fontSize = 15.sp, color = cs.onSurfaceVariant)
                }
                Box(Modifier.size(48.dp).clip(CircleShape).background(cs.surfaceVariant).clickable(role = Role.Button, onClick = onDismiss)
                    .semantics { contentDescription = "Close" }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(22.dp))
                }
            }
            if (!sure) {
                // Board MeetWait.
                PillButton("Pick it on the map", cs.primary, cs.onPrimary, Modifier.fillMaxWidth(), Icons.Outlined.Map, onPickOnMap)
                if (locationOn) PillButton("Try again", cs.surfaceVariant, cs.onSurface, Modifier.fillMaxWidth(), null, onTryAgain)
                else PillButton("Turn on location", cs.surfaceVariant, cs.onSurface, Modifier.fillMaxWidth(), Icons.Outlined.PinDrop, onTurnOnLocation)
                return@Column
            }
            if (picked) Row(Modifier.fillMaxWidth().clip(MoshShapes.Card).background(cs.surfaceVariant).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.PinDrop, contentDescription = null, tint = cs.primary, modifier = Modifier.size(24.dp))
                Column(Modifier.weight(1f)) {
                    Text("Spot picked on the map", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("Not where you're standing", fontSize = 14.sp, color = cs.onSurfaceVariant)
                }
                Box(Modifier.heightIn(min = 48.dp).clip(MoshShapes.Pill).clickable(role = Role.Button, onClick = onPickOnMap)
                    .padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                    Text("Change", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = cs.primary)
                }
            } else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MeetHere.CHIPS.forEach { c ->
                    val on = near == c
                    Box(Modifier.heightIn(min = 44.dp).clip(MoshShapes.Pill).background(if (on) cs.onSurface else cs.surfaceVariant)
                        .clickable(role = Role.Button) { near = c }.padding(horizontal = 15.dp), contentAlignment = Alignment.Center) {
                        Text(c, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (on) cs.background else cs.onSurface, maxLines = 1)
                    }
                }
            }
            MoshTextBox("What's it near?", near) { v -> if (v.toByteArray(Charsets.UTF_8).size <= com.bitchat.android.mosh.MoshCodec.MAX_LABEL_BYTES) near = v }
            Text(MeetHere.who(audience, paused, until), fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
            PillButton(MeetHere.sendLabel(audience), cs.primary, cs.onPrimary, Modifier.fillMaxWidth(), Icons.Outlined.PinDrop) {
                onSend(MeetHere.label(near))
            }
            if (!picked) PillButton("Pick another spot on the map", cs.surfaceVariant, cs.onSurface, Modifier.fillMaxWidth(), Icons.Outlined.Map, onPickOnMap)
        }
    }
}

/** A rounded one-line text box with its hint inside (board MeetHere's "What's it near?"). */
@Composable
private fun MoshTextBox(hint: String, value: String, onValue: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(MoshShapes.Pill).background(cs.surfaceVariant).padding(horizontal = 18.dp),
        contentAlignment = Alignment.CenterStart) {
        if (value.isEmpty()) Text(hint, color = cs.onSurfaceVariant, fontSize = 16.sp)
        androidx.compose.foundation.text.BasicTextField(value, onValue, singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(color = cs.onSurface, fontSize = 16.sp),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(cs.primary),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint })
    }
}
