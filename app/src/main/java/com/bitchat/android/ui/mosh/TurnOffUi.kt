package com.bitchat.android.ui.mosh

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.MoshRuntime
import com.bitchat.android.mosh.TurnOff
import kotlinx.coroutines.launch

/**
 * "Turn off MoshGrid?" (You page, the notification's Turn off). With my Help on it asks
 * to end Help first, so turning off never silently stops a Help that friends are counting on.
 */
@Composable
fun TurnOffDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val helpOn = remember { runCatching { MoshRuntime.help.activeAlertId != null }.getOrDefault(false) }
    var going by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { if (!going) onDismiss() },
        icon = { Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null) },
        title = { Text(if (helpOn) "Help is on" else "Turn off MoshGrid?") },
        text = {
            Text(if (helpOn) "Turning off MoshGrid ends your call for help. Friends are told it ended, not that you're OK."
                else "Friends can't find you, and you won't get their messages or calls for help until you turn it on again.")
        },
        confirmButton = {
            TextButton(enabled = !going, onClick = {
                going = true
                scope.launch {
                    if (helpOn) {
                        runCatching { MoshRuntime.help.endWithoutOk("MoshGrid was turned off. Not marked OK.") }
                        // Same wait as Erase everything: the last "it's off" leaves before the radios stop.
                        kotlinx.coroutines.delay(2_000)
                    }
                    TurnOff.turnOff(context)
                }
            }) { Text(if (helpOn) "End Help and turn off" else "Turn off") }
        },
        dismissButton = { TextButton(enabled = !going, onClick = onDismiss) { Text(if (helpOn) "Keep on" else "Cancel") } })
}

/** Opened while turned off: nothing has started, and nothing does until "Turn on". */
@Composable
fun TurnedOffScreen(turningOff: Boolean, onTurnOn: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var tapped by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(56.dp))
        Text("MoshGrid is off", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.semantics { heading() })
        Text("Friends can't find you. You won't get messages or calls for help. Your chats and friends are kept.",
            fontSize = 16.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
        if (turningOff) {
            Text("Turning off…", fontSize = 16.sp, color = cs.onSurfaceVariant)
        } else {
            Button(onClick = { tapped = true; onTurnOn() }, enabled = !tapped,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text("Turn on", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
