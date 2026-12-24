package com.bitchat.android.ui.mosh

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.MetPerson
import com.bitchat.android.mosh.MoshInvites
import com.bitchat.android.mosh.MoshSocials
import com.bitchat.android.mosh.SocialsCard
import com.bitchat.android.mosh.SocialsCode
import com.bitchat.android.services.VerificationService
import com.bitchat.android.ui.ChatViewModel
import com.bitchat.android.ui.ScannerView
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * The Socials side of the code page (board SwapSocials): my socials code (any phone camera opens it), what it holds,
 * My links, and Scan their code. Made for strangers: only the links I leave on, never where I am or a way to message me.
 * See docs/MOSH_SOCIALS.md.
 */
@Composable
internal fun SocialsTab(name: String, onMyLinks: () -> Unit, onScan: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val book = remember { MoshSocials.of(context) }
    val links by book.links.collectAsState()
    val hidden by book.hidden.collectAsState()
    val shared = links.filter { it !in hidden }
    val code = remember(name, shared) { if (shared.isEmpty()) null else SocialsCode.encode(name, shared) }
    if (links.isNotEmpty()) FullBrightness()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (links.isEmpty()) {
            Text("Give people you meet your links", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 28.sp)
            Text("Paste links to your Instagram, Spotify or anything else. People you meet scan your code with any phone camera. " +
                "They don't need MoshGrid.", fontSize = 16.sp, color = cs.onSurfaceVariant)
            BigButton("Add my links", Icons.Filled.Add, primary = true, onClick = onMyLinks)
        } else {
            CodeCard(code, name, shared, codeSize = 196.dp)
            Text("Only your links. Never where you are.", fontSize = 15.sp, color = cs.onSurfaceVariant)
            Column(Modifier.fillMaxWidth().clip(MoshShapes.Tile).background(cs.surface).padding(horizontal = 16.dp, vertical = 4.dp)) {
                MoshActionRow("My links", shared.map(SocialsCode::label).distinct().joinToString(", ").ifEmpty { "All switched off" }, null, onMyLinks)
            }
        }
        PillButton(if (links.isEmpty()) "Scan someone's code" else "Scan their code", primary = links.isNotEmpty(),
            icon = Icons.Outlined.QrCodeScanner, onClick = onScan)
        Spacer(Modifier.height(8.dp))
    }
}

/** The white card with the code, my name and what it holds. Also shown over the lock screen. */
@Composable
fun CodeCard(code: String?, name: String, shared: List<String>, codeSize: androidx.compose.ui.unit.Dp = 240.dp,
             what: String = "Your socials code", badge: String? = null) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color.White).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val bitmap = remember(code) { code?.let(::qrBitmap) }
        if (bitmap != null) {
            Image(bitmap.asImageBitmap(), contentDescription = what, filterQuality = FilterQuality.None,
                modifier = Modifier.size(codeSize))
        } else {
            Box(Modifier.size(codeSize), contentAlignment = Alignment.Center) {
                Text("Tick at least one link below to make your code.", color = Color(0xFF3A3A3A), fontSize = 16.sp,
                    textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
            }
        }
        Text(name.ifBlank { "Your socials" }, color = Color.Black, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        if (badge != null) Text(badge, color = Color(0xFF2C3A0E), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFFE6FFB0)).padding(horizontal = 12.dp, vertical = 4.dp))
        if (shared.isNotEmpty()) Text(shared.map(SocialsCode::label).distinct().joinToString(", "), color = Color(0xFF3A3A3A), fontSize = 15.sp,
            textAlign = TextAlign.Center)
    }
}

/** One module per pixel; drawn scaled up without smoothing so the code stays sharp. */
internal fun qrBitmap(text: String): Bitmap? = runCatching {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0,
        mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
    val px = IntArray(m.width * m.height) { if (m[it % m.width, it / m.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
    Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.ARGB_8888)
}.getOrNull()

/** Screen at full brightness and kept on while the code is showing, so it scans in a dark venue. */
@Composable
fun FullBrightness() {
    val activity = LocalContext.current.findActivity() ?: return
    DisposableEffect(activity) {
        val w = activity.window
        val before = w.attributes.screenBrightness
        w.attributes = w.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            w.attributes = w.attributes.apply { screenBrightness = before }
            w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private sealed interface Scan {
    data class Socials(val card: SocialsCard) : Scan
    data class Friend(val qr: VerificationService.VerificationQR) : Scan
    data class Problem(val title: String, val line: String) : Scan
}

/** Scanner for socials codes; also takes friend codes and invite links, so one scanner does everything. */
@OptIn(ExperimentalPermissionsApi::class)
/** One scanner for every MoshGrid code: friend codes, socials codes and invite links (board 4). */
@Composable
internal fun ScanAnyCode(chatViewModel: ChatViewModel, onShowMine: () -> Unit, footer: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    val cs = MaterialTheme.colorScheme
    val camera = rememberPermissionState(android.Manifest.permission.CAMERA)
    var result by remember { mutableStateOf<Scan?>(null) }
    var round by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val myNoiseKey = remember {
        VerificationService.VerificationQR.fromUrlString(
            chatViewModel.buildMyQRString(chatViewModel.nickname.value, chatViewModel.getCurrentNpub()))?.noiseKeyHex
    }
    val onScan: (String) -> Unit = { text ->
        if (result == null) result = (when {
            SocialsCode.decode(text) != null -> Scan.Socials(SocialsCode.decode(text)!!)
            text.trim().startsWith(SocialsCode.PREFIX) -> Scan.Problem("This socials code is broken",
                "Part of it is missing or it holds something that isn't a web link. Ask them to show it again.")
            VerificationService.verifyScannedQR(text) != null -> {
                val qr = VerificationService.verifyScannedQR(text)!!
                if (myNoiseKey != null && qr.noiseKeyHex.equals(myNoiseKey, ignoreCase = true))
                    Scan.Problem("That's your own friend code", "Scan someone else's code.")
                else Scan.Friend(qr)
            }
            MoshInvites.open(context, text) -> { scanHaptic(view); null } // The invite dialog takes it from here.
            // A real friend code, but refused: too old (a screenshot), or one phone's clock is wrong.
            VerificationService.VerificationQR.fromUrlString(text) != null -> Scan.Problem("This friend code is too old",
                "Ask them to open Add a friend and show the code live, not a screenshot. If it still fails, check the time on both phones.")
            else -> Scan.Problem("That isn't a MoshGrid code", "Point at a friend code, a socials code or an invite link from MoshGrid.")
        }).also { if (it is Scan.Friend || it is Scan.Socials) scanHaptic(view) }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (camera.status.isGranted) {
            Box(Modifier.widthIn(max = 340.dp).fillMaxWidth().aspectRatio(1f).clip(MoshShapes.Tile).background(Color.Black),
                contentAlignment = Alignment.Center) {
                key(round) { ScannerView(onScan = onScan) }
                Box(Modifier.fillMaxSize(0.68f).border(3.dp, cs.primary, RoundedCornerShape(18.dp)))
            }
            // Board Scan.
            Text("Any MoshGrid code", fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
        } else {
            Spacer(Modifier.height(16.dp))
            // Board ScanOff.
            Text("MoshGrid can't use the camera", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
            Text("Allow it, or let them scan your code.", fontSize = 16.sp,
                color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
            BigButton("Allow camera", null, primary = true) { camera.launchPermissionRequest() }
            TextButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("Open phone settings", fontWeight = FontWeight.Bold) }
        }
        footer()
        PillButton("Show my code", primary = false, onClick = onShowMine)
    }
    val done: () -> Unit = { result = null; round += 1 }
    when (val r = result) {
        is Scan.Socials -> SocialsCardSheet(r.card, savedAt = null, onDismiss = done)
        is Scan.Friend -> AddScannedFriend(chatViewModel, r.qr, done)
        is Scan.Problem -> AlertDialog(onDismissRequest = done, title = { Text(r.title) }, text = { Text(r.line) },
            confirmButton = { TextButton(onClick = done) { Text("Scan again") } })
        null -> Unit
    }
}

/** Asks before adding the person in [qr], then adds them and says how it went. */
@Composable
internal fun AddScannedFriend(chatViewModel: ChatViewModel, qr: VerificationService.VerificationQR, done: () -> Unit) {
    val context = LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    ScannedFriendSheet(qr, onAdd = {
        val ok = chatViewModel.addFriendFromQr(qr)
        if (ok) { friendAddedHaptic(view); com.bitchat.android.mosh.JustAdded.mark(qr.noiseKeyHex, qr.nickname) }
        Toast.makeText(context, if (ok) "Added ${qr.nickname}. They'll see a request to add you back." else
            "Couldn't reach ${qr.nickname}. Turn on Bluetooth or Internet and scan again.", Toast.LENGTH_LONG).show()
        done()
    }, onCancel = done)
}

/** Board ScannedFriend: who, what adding them means, Add. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ScannedFriendSheet(qr: VerificationService.VerificationQR, onAdd: () -> Unit, onCancel: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val who = qr.nickname.ifBlank { "them" }
    com.bitchat.android.core.ui.component.sheet.BitchatBottomSheet(onDismissRequest = onCancel) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp).navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Add $who?", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, contentDescription = "Close") }
            }
            MoshAvatar(who, qr.noiseKeyHex, 84.dp)
            Text("You'll see each other on Find and can call each other for help.", fontSize = 16.sp, color = cs.onSurfaceVariant,
                textAlign = TextAlign.Center)
            PillButton("Add $who", primary = true, icon = Icons.Outlined.PersonAdd, onClick = onAdd)
            Spacer(Modifier.height(4.dp))
        }
    }
}

/**
 * Someone's socials: full addresses, nothing opens until tapped. [savedAt] is set when it comes from
 * People I met, which adds Forget.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SocialsCardSheet(card: SocialsCard, savedAt: MetPerson?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val book = remember { MoshSocials.of(context) }
    val met by book.met.collectAsState()
    val saved = met.any { it.card == card }
    val who = card.name.ifBlank { "Someone" }
    com.bitchat.android.core.ui.component.sheet.BitchatBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp)
            .navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                MoshAvatar(who, card.name + card.links.firstOrNull().orEmpty(), 60.dp)
                Column(Modifier.weight(1f)) {
                    Text("$who's links", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                    Text((if (savedAt != null) "Saved ${com.bitchat.android.mosh.DayLabels.label(savedAt.atMs)}. " else "") +
                        "Not a friend. $who can't see where you are.", fontSize = 14.sp, color = cs.onSurfaceVariant)
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Close") }
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cs.surface).padding(horizontal = 16.dp, vertical = 4.dp)) {
                card.links.forEach { link ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(SocialsCode.label(link), fontSize = 13.sp, color = cs.onSurfaceVariant)
                            Text(SocialsCode.shown(link), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                        Box(Modifier.heightIn(min = 48.dp).clip(MoshShapes.Pill).background(cs.surfaceVariant)
                            .clickable(role = Role.Button) { openLink(context, link) }
                            .semantics { contentDescription = "Open ${SocialsCode.shown(link)}" }.padding(horizontal = 18.dp),
                            contentAlignment = Alignment.Center) { Text("Open", fontWeight = FontWeight.Bold) }
                    }
                }
            }
            Text("Check the address before you open one.", fontSize = 13.sp, color = cs.onSurfaceVariant)
            if (savedAt != null) {
                BigButton("Forget $who", null, primary = false) { book.forget(savedAt); onDismiss() }
            } else {
                BigButton(if (saved) "Saved to People I met" else "Save to People I met", if (saved) Icons.Filled.Check else null,
                    primary = !saved) { if (!saved) book.remember(card, System.currentTimeMillis()) }
            }
        }
    }
}

private fun openLink(context: Context, link: String) {
    // Checked again here: only a link that passes the code rules is ever handed to the browser.
    val ok = SocialsCode.cleanLink(link) ?: return
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ok)).addCategory(Intent.CATEGORY_BROWSABLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { com.bitchat.android.mosh.MoshMonitor.failed("open_link_failed", it); Toast.makeText(context, "No browser found to open this link.", Toast.LENGTH_SHORT).show() }
}

/**
 * My links (board MyLinks): one switch per link to leave it out of my code tonight, and a box to paste a new one.
 * Saved at once; the name of each comes from its site.
 */
@Composable
fun EditLinksPage() {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val book = remember { MoshSocials.of(context) }
    val links by book.links.collectAsState()
    val hidden by book.hidden.collectAsState()
    var draft by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Switch off what you don't want to share tonight.", fontSize = 16.sp, color = cs.onSurfaceVariant)
        if (links.isNotEmpty()) Column(Modifier.fillMaxWidth().clip(MoshShapes.Tile).background(cs.surface).padding(horizontal = 16.dp, vertical = 4.dp)) {
            val labels = links.map(SocialsCode::label)
            links.forEachIndexed { i, link ->
                val on = link !in hidden
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(labels[i], fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text(SocialsCode.shown(link), fontSize = 14.sp, color = cs.onSurfaceVariant, maxLines = 1)
                    }
                    androidx.compose.material3.Switch(checked = on, onCheckedChange = { book.setShown(link, it) },
                        modifier = Modifier.semantics { contentDescription = "Share ${labels[i]}" })
                    IconButton(onClick = { book.setLinks(links - link) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Remove ${labels[i]}", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        if (links.size < SocialsCode.MAX_LINKS) {
            val clean = SocialsCode.cleanLink(draft)
            val problem = when {
                draft.isBlank() -> null
                clean != null && clean in links -> "Already in your links"
                clean != null -> null
                "://" in draft && !draft.trim().startsWith("https://") -> "Needs to start with https://"
                else -> "That isn't a link MoshGrid can use"
            }
            Column(Modifier.fillMaxWidth().clip(MoshShapes.Tile).background(cs.surface).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BasicTextField(value = draft, onValueChange = { draft = it.replace("\n", "") }, singleLine = true,
                    textStyle = TextStyle(color = cs.onSurface, fontSize = 16.sp), cursorBrush = SolidColor(cs.primary),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = "Paste a link" },
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (draft.isEmpty()) Text("Paste a link", color = cs.onSurfaceVariant, fontSize = 16.sp)
                            inner()
                        }
                    })
                if (problem != null) Text(problem, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = cs.error)
                if (clean != null && problem == null) PillButton("Add ${SocialsCode.label(clean)}", primary = true, icon = Icons.Filled.Add) {
                    book.setLinks(links + clean); draft = ""
                }
            }
        }
        LockNote("Only https web links, up to ${SocialsCode.MAX_LINKS}. They stay on this phone until you show your code, and panic wipe clears them.")
    }
}

/** People I met: everyone whose code I saved, newest first, grouped by day. Only on this phone. */
@Composable
fun PeopleMetPage() {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val book = remember { MoshSocials.of(context) }
    val met by book.met.collectAsState()
    var open by remember { mutableStateOf<MetPerson?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (met.isEmpty()) {
            Spacer(Modifier.height(24.dp))
            Text("Nobody saved yet", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Text("Scan someone's socials code, then tap Save to People I met. Their links wait here for when you have signal.",
                fontSize = 16.sp, color = cs.onSurfaceVariant)
        }
        met.groupBy { com.bitchat.android.mosh.DayLabels.label(it.atMs) }.forEach { (day, people) ->
            Text(day, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            Column(Modifier.fillMaxWidth().clip(MoshShapes.Tile).background(cs.surface).padding(horizontal = 16.dp, vertical = 4.dp)) {
                people.forEach { p ->
                    val who = p.card.name.ifBlank { "Someone" }
                    Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).clickable(role = Role.Button) { open = p },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        MoshAvatar(who, p.card.name + p.card.links.firstOrNull().orEmpty(), 44.dp)
                        Column(Modifier.weight(1f)) {
                            Text(who, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text(p.card.links.map(SocialsCode::label).distinct().joinToString(", "), fontSize = 14.sp, color = cs.onSurfaceVariant)
                        }
                        Icon(Icons.Outlined.ChevronRight, null, tint = cs.onSurfaceVariant)
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text("Saved only on this phone.", fontSize = 14.sp, color = cs.onSurfaceVariant)
    }
    open?.let { p -> SocialsCardSheet(p.card, savedAt = p) { open = null } }
}

@Composable
private fun BigButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, primary: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(56.dp).clip(MoshShapes.Pill)
        .background(if (primary) cs.primary else Color.Transparent)
        .then(if (primary) Modifier else Modifier.border(1.5.dp, cs.outline, MoshShapes.Pill))
        .clickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = if (primary) cs.onPrimary else cs.onSurface); Spacer(Modifier.size(8.dp)) }
        Text(label, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = if (primary) cs.onPrimary else cs.onSurface)
    }
}

@Composable
private fun ColumnScope.LockNote(text: String) {
    val cs = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Outlined.Lock, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp).padding(top = 1.dp))
        Text(text, fontSize = 13.sp, color = cs.onSurfaceVariant, lineHeight = 18.sp)
    }
}
