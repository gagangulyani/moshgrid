package com.bitchat.android.ui.mosh

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.MoshRuntime
import com.bitchat.android.mosh.SafetyWords
import com.bitchat.android.services.ContactIdentityResolver
import com.bitchat.android.services.VerificationService

/**
 * Safety code, explained (1.6): what it is in one line, 6 words both phones show, and what to do if they
 * differ. The long fingerprints are behind "Show technical details".
 */
@Composable
fun SafetyCodePage(peerID: String, onRemove: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = androidx.compose.ui.platform.LocalContext.current
    val f = remember(peerID) { MoshRuntime.friendFor(peerID) }
    val me = remember { VerificationService.myNoiseKeyHex() }
    var answer by remember { mutableStateOf<Boolean?>(null) }
    var details by remember { mutableStateOf(false) }
    val name = f?.displayName ?: "your friend"
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Proves this really is $name's phone, so nobody can pretend to be them.", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        if (f == null || me == null) {
            Text("Not available yet. Try again in a moment.", color = cs.onSurfaceVariant)
            return@Column
        }
        val keys by androidx.compose.runtime.produceState<Pair<String, String>?>(null, f.noiseKeyHex) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.bitchat.android.mosh.MoshInvites.internetKeys(context, f.noiseKeyHex) }
        }
        val (mine, theirs) = keys ?: run {
            Text("Not available yet. Try again in a moment.", color = cs.onSurfaceVariant)
            return@Column
        }
        val words = remember(me, f.noiseKeyHex, mine, theirs) { SafetyWords.of(me, mine, f.noiseKeyHex, theirs) }
        Column(Modifier.fillMaxWidth().clip(MoshShapes.Card).background(cs.surface).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Compare these 6 words", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
            Text("Open $name's profile on their phone, tap Safety code, and read the words out, together or on a call. Both phones need MoshGrid 1.8.1 or newer.",
                fontSize = 14.sp, color = cs.onSurfaceVariant)
            words.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { w ->
                        Text(w, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = cs.primary,
                            modifier = Modifier.weight(1f).clip(MoshShapes.Pill).background(cs.surfaceVariant).padding(vertical = 10.dp, horizontal = 8.dp))
                    }
                }
            }
        }
        when (answer) {
            null -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("They match", primary = true, modifier = Modifier.weight(1f)) { answer = true }
                PillButton("They don't", primary = false, modifier = Modifier.weight(1f)) { answer = false }
            }
            true -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Filled.Check, null, tint = cs.primary)
                Text("Good. It's really $name. Messages and Help between you can't be read or faked by anyone else.", fontSize = 15.sp)
            }
            false -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.WarningAmber, null, tint = MoshColors.Amber)
                    Text("Someone may be pretending to be $name. Remove them, then add each other again by scanning codes in person.",
                        fontSize = 15.sp)
                }
                PillButton("Remove $name", primary = false, onClick = onRemove)
            }
        }
        Text(if (details) "Hide technical details" else "Show technical details", color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.Bold,
            fontSize = 15.sp, modifier = Modifier.clickable(role = Role.Button) { details = !details }.heightIn(min = 44.dp).padding(vertical = 12.dp))
        if (details) {
            listOf("Yours" to me, name to f.noiseKeyHex).forEach { (who, key) ->
                val fp = ContactIdentityResolver.bytesFromHex(key)?.let { ContactIdentityResolver.fingerprintHex(it) } ?: key
                Text("$who: " + fp.chunked(4).joinToString(" "), fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = cs.onSurfaceVariant)
            }
        }
    }
}
