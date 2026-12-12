package com.bitchat.android.ui.mosh

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.MoshMonitor
import com.bitchat.android.mosh.MoshRuntime
import com.bitchat.android.mosh.monitor.Monitoring
import com.bitchat.android.mosh.monitor.ReportPicture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the privacy policy and terms live (the same site the app updates from). */
internal const val PRIVACY_URL = "https://moshgrid.vercel.app/privacy"
internal const val TERMS_URL = "https://moshgrid.vercel.app/terms"

internal fun openWeb(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure {
        MoshMonitor.failed("open_link_failed", it)
        android.widget.Toast.makeText(context, "No browser found. The page is at $url", android.widget.Toast.LENGTH_LONG).show()
    }
}

/**
 * "Report a problem": the person writes what went wrong and sends it, with the names and counts of
 * recent app events. It goes to MoshGrid's own server only on this tap, even if crash reports are off.
 */
@Composable
fun ReportPage() {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var note by rememberSaveable { mutableStateOf("") }
    var result by rememberSaveable { mutableStateOf<String?>(null) }
    // The addresses survive a turned screen; the small copies are made again from them.
    var chosen by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val pictures = remember { mutableStateMapOf<String, ByteArray>() }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(ReportPicture.MAX)) { uris ->
        if (uris.isNotEmpty()) { chosen = ArrayList((chosen + uris.map { it.toString() }).distinct().take(ReportPicture.MAX)); result = null }
    }
    LaunchedEffect(chosen) {
        chosen.filter { it !in pictures }.forEach { uri ->
            val small = withContext(Dispatchers.IO) { ReportPicture.read(context, Uri.parse(uri)) }
            if (small != null) pictures[uri] = small
            else { chosen = ArrayList(chosen - uri); result = "Couldn't read one of the pictures. Try another." }
        }
    }
    val ready = chosen.all { it in pictures }
    var sending by remember { mutableStateOf(false) }
    val internet = MoshRuntime.prefs.internet
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Tell us what didn't work: what you tapped, what you expected, and what happened instead.",
            fontSize = 16.sp, color = cs.onSurfaceVariant)
        OutlinedTextField(value = note, onValueChange = { note = it.take(1000); result = null },
            label = { Text("What went wrong") },
            placeholder = { Text("e.g. I tapped Send in the group and nothing happened") },
            supportingText = { Text("${note.length} / 1000") },
            minLines = 4, shape = MoshShapes.Card, modifier = Modifier.fillMaxWidth())
        ReportPictures(chosen.map { it to pictures[it] },
            onAdd = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onRemove = { uri -> chosen = ArrayList(chosen - uri); pictures.remove(uri) })
        Why("What gets sent?", listOf(
            "Your note, exactly as you wrote it. Leave out names, numbers and places.",
            "The screenshots you add, made smaller, and nothing else from your photos. They are deleted after 30 days.",
            "Which app events happened in the last day, as names and counts (like map_failed 2).",
            "Your phone model, Android version and MoshGrid version.",
            "Never your location, messages or friends, unless you write them or they show in a screenshot you add.",
        ))
        Button(onClick = {
            sending = true
            val text = note.trim().ifEmpty { "(no note, only screenshots)" }
            val shots = chosen.mapNotNull { pictures[it] }
            scope.launch {
                val sent = withContext(Dispatchers.IO) { Monitoring.userReport(text, MoshMonitor.recent(context), shots) }
                result = if (!sent) "Couldn't send it. Try again in a moment."
                else { note = ""; chosen = arrayListOf(); pictures.clear(); "Sent. Thank you. If there's no signal right now, it goes when there is." }
                MoshMonitor.event(context, if (sent) "report_sent" else "report_not_sent")
                sending = false
            }
        }, enabled = (note.isNotBlank() || chosen.isNotEmpty()) && ready && !sending && internet, shape = MoshShapes.Pill,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text("Send report", fontWeight = FontWeight.Bold)
        }
        if (!internet) Text("Internet is off for MoshGrid, so reports can't be sent. Turn it on in Network.",
            fontSize = 14.sp, color = cs.onSurfaceVariant)
        result?.let { Text(it, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        MoshActionRow("Privacy policy", "What MoshGrid collects and why", null) { openWeb(context, PRIVACY_URL) }
    }
}

/** Screenshots for the report: each one shown as it will be sent, with a cross to take it out again. */
@Composable
internal fun ReportPictures(pictures: List<Pair<String, ByteArray?>>, onAdd: () -> Unit, onRemove: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    if (pictures.isNotEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            pictures.forEachIndexed { i, (id, bytes) ->
                Box(Modifier.size(width = 96.dp, height = 150.dp).clip(MoshShapes.Tile).background(cs.surfaceVariant), contentAlignment = Alignment.Center) {
                    val image = remember(bytes) { bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
                    if (image != null) Image(image, contentDescription = "Screenshot ${i + 1}", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    else CircularProgressIndicator(Modifier.size(24.dp))
                    Box(Modifier.align(Alignment.TopEnd).size(48.dp).clickable(role = Role.Button) { onRemove(id) }
                        .semantics { contentDescription = "Remove screenshot ${i + 1}" }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Close, null, tint = Color.White,
                            modifier = Modifier.size(28.dp).background(Color.Black.copy(alpha = 0.7f), CircleShape).padding(5.dp))
                    }
                }
            }
        }
        Text("Check them first. Names, messages and places in a screenshot are sent too.", fontSize = 14.sp, color = cs.onSurfaceVariant)
    }
    if (pictures.size < ReportPicture.MAX) PillButton(if (pictures.isEmpty()) "Add screenshots" else "Add another", primary = false,
        icon = Icons.Outlined.AddPhotoAlternate, onClick = onAdd)
}
