package com.bitchat.android.ui.mosh

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.MuteCopy

/** Board MuteFor: "Mute Jo", what still comes, and the two lengths. One-to-one chats and groups. [onPick]: end time, null = until turned back on. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun MuteForSheet(name: String, onDismiss: () -> Unit, onPick: (Long?) -> Unit) {
    val cs = MaterialTheme.colorScheme
    com.bitchat.android.core.ui.component.sheet.BitchatBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 22.dp, end = 16.dp, top = 18.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f).padding(top = 6.dp)) {
                    Text(MuteCopy.title(name), fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                    Text(MuteCopy.NOTE, fontSize = 16.sp, color = cs.onSurfaceVariant)
                }
                Box(Modifier.size(48.dp).clip(CircleShape).background(cs.surfaceVariant)
                    .clickable(role = Role.Button, onClick = onDismiss)
                    .semantics { contentDescription = "Close" }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(22.dp))
                }
            }
            MuteCopy.CHOICES.forEach { (label, length) ->
                Text(label, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = cs.onSurface,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(MoshShapes.Card)
                        .clickable(role = Role.Button) { onDismiss(); onPick(length?.let { System.currentTimeMillis() + it }) }
                        .padding(vertical = 16.dp))
            }
        }
    }
}
