package com.bitchat.android.ui.mosh

import kotlinx.coroutines.launch
import android.content.Context
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Sos
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.BatteryGuide
import androidx.compose.runtime.collectAsState
import com.bitchat.android.mosh.Allowed
import com.bitchat.android.mosh.MoshPrefs

private const val STEPS = 4

/**
 * First-run setup (1.8.2, four steps): name, what Android must allow, keeping MoshGrid on, first friends. Permissions can
 * be refused; keeping MoshGrid on can't be skipped (owner, 2026-12-23), only passed row by row where the phone lacks the
 * switch. Everything else has a sensible default and its own page under You.
 */
@Composable
fun MoshOnboarding(prefs: MoshPrefs, currentName: String = "", onName: (String) -> Unit = {}, onDone: () -> Unit) {
    val context = LocalContext.current
    // 0 is the welcome screen, 1..STEPS the steps.
    var step by rememberSaveable { mutableIntStateOf(0) }
    // Friends see this name (it travels in the QR code). Upstream's random "anon1234" helps nobody.
    var name by rememberSaveable { mutableStateOf(currentName.takeUnless { it.isBlank() || it.startsWith("anon") }.orEmpty()) }

    BackHandler(enabled = step > 0) { step-- }
    val (keepOn, confirmKeepOn) = rememberKeepOn()
    val keepOnLeft = com.bitchat.android.mosh.KeepOn.left(keepOn)
    val finish: () -> Unit = {
        onName(name.trim())
        prefs.onboardingDone = true
        // They just went through the keep-running step: no second ask after set-up.
        prefs.keepOnAsked = true
        // The service may already run from a set-up step, before set-up counted as done: arm the 15-minute check now.
        com.bitchat.android.mosh.Watchdog.arm(context.applicationContext)
        // Someone who just set up has nothing "new" to see: only people coming from an older version get What's new.
        context.getSharedPreferences("moshgrid_whats_new", Context.MODE_PRIVATE).edit()
            .putString("seen", com.bitchat.android.mosh.Changes.plain(com.bitchat.android.BuildConfig.VERSION_NAME)).apply()
        // Battery has its own question after the first friend; the older full screen never shows.
        com.bitchat.android.onboarding.BatteryOptimizationPreferenceManager.setSkipped(context, true)
        com.bitchat.android.mosh.MoshNetworkGate.apply(context, prefs)
        com.bitchat.android.mosh.monitor.Monitoring.init(context.applicationContext as android.app.Application, prefs)
        // From now on it runs, whatever was allowed: Alerts also travel over the internet.
        com.bitchat.android.service.MeshForegroundService.start(context.applicationContext)
        onDone()
    }
    val next: () -> Unit = {
        if ((step != 1 || name.isNotBlank()) && (step != 3 || keepOnLeft == 0)) {
            // Saved now: an invite sent from the last step carries it.
            if (step == 1) onName(name.trim())
            step++
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        if (step == 0) {
            Welcome(onStart = { step = 1 })
            return@Column
        }
        StepHeader(step, onBack = { step-- })
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val forward = targetState > initialState
                (slideInHorizontally { if (forward) it / 3 else -it / 3 } + fadeIn()) togetherWith
                    (slideOutHorizontally { if (forward) -it / 3 else it / 3 } + fadeOut())
            },
            modifier = Modifier.weight(1f),
            label = "onboarding step",
        ) { s ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(if (s == 2) 12.dp else 20.dp),
            ) {
                when (s) {
                    1 -> NameStep(name, onName = { name = it.take(24) }, onDone = next)
                    2 -> AllowStep()
                    3 -> KeepOnStep(keepOn, confirmKeepOn)
                    // The one Add a friend page, on its Scan tab (no separate scan screen).
                    else -> CrewStep(onScan = { PeopleRequests.openAddFriend(scan = true); finish() })
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 20.dp, top = 8.dp)) {
            if (step < STEPS) Button(
                enabled = (step != 1 || name.isNotBlank()) && (step != 3 || keepOnLeft == 0), onClick = next,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) { Text(if (step == 1) "Next" else "Continue", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp) }
            else OutlinedButton(onClick = finish, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text("Start MoshGrid", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            }
            if (step == 3 && keepOnLeft > 0) Text(com.bitchat.android.mosh.KeepOn.leftLine(keepOnLeft), fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
        }
    }
}

@Composable
private fun Welcome(onStart: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val invite by com.bitchat.android.mosh.MoshInvites.opened.collectAsState()
    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterVertically),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                invite?.let { Text("${it.name} invited you", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = cs.primary) }
                Text("Find your friends in the crowd.", fontSize = 36.sp, lineHeight = 40.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.semantics { heading() })
                Text("Even when the network dies.", fontSize = 18.sp, color = cs.onSurfaceVariant)
            }
            Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Feature(Icons.Outlined.LocationOn, cs.secondary, "See where your friends are")
                Feature(Icons.Outlined.Bluetooth, cs.primary, "Works over Bluetooth, no signal needed")
                Feature(Icons.Outlined.Sos, cs.error, "Call your friends when you need them")
            }
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Help goes to your friends, not the police. In danger, call 112.", fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Button(onClick = onStart, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text("Set it up", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            }
            Text("By starting you agree to the terms. The privacy policy says what MoshGrid collects.", fontSize = 14.sp,
                color = cs.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for ((label, url) in listOf("Terms" to TERMS_URL, "Privacy policy" to PRIVACY_URL))
                    TextButton(onClick = { openWeb(context, url) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(label, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun Feature(icon: ImageVector, tint: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        IconBubble(icon, tint)
        Text(text, fontSize = 17.sp)
    }
}

@Composable
internal fun IconBubble(icon: ImageVector, tint: Color) {
    Box(Modifier.size(44.dp).clip(CircleShape).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun StepHeader(step: Int, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 20.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        Row(
            Modifier.weight(1f).padding(horizontal = 8.dp).clearAndSetSemantics { contentDescription = "Step $step of $STEPS" },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            repeat(STEPS) { i ->
                Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(
                    if (i < step) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surfaceVariant))
            }
        }
        Text("$step of $STEPS", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.clearAndSetSemantics { })
    }
}

@Composable
private fun StepTitle(title: String, lead: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.semantics { heading() })
        Text(lead, fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun NameStep(name: String, onName: (String) -> Unit, onDone: () -> Unit) {
    val focus = LocalFocusManager.current
    StepTitle("What do friends call you?", "Friends you add see this name.")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        MyPhotoAvatar(name, 72.dp)
        Column {
            Text("Add a photo", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text("Optional. Only friends you add see it.", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    OutlinedTextField(
        value = name, onValueChange = onName, singleLine = true,
        label = { Text("Your name") }, placeholder = { Text("e.g. Priya") }, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { focus.clearFocus(); onDone() }),
    )
}

/** Everything Android has to be asked for, each with its reason. Continue works whatever was answered. */
@Composable
private fun AllowStep() {
    val context = LocalContext.current
    var answers by remember { mutableIntStateOf(0) }
    val returns = rememberReturns()
    val allow = rememberAllow { answers++ }
    val bluetooth = remember(returns, answers) { Allowed.bluetooth(context) }
    val location = remember(returns, answers) { Allowed.location(context) }
    val rough = remember(returns, answers) { Allowed.roughLocation(context) }
    val notifications = remember(returns, answers) { Allowed.notifications(context) }
    // Wi-Fi to phones nearby is in Android's same "Nearby devices" question, so it is asked along with Bluetooth.
    val nearby = remember { Allowed.BLUETOOTH + com.bitchat.android.onboarding.PermissionManager(context).nearbyWifi() }
    Text("Let friends reach you", fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.semantics { heading() })
    AllowCard(Icons.Outlined.Bluetooth, "Bluetooth", if (bluetooth && !location) "Reaches friends nearby without signal, once Location is allowed too." else "Reaches friends nearby without signal.", bluetooth) { allow(nearby) }
    AllowCard(Icons.Outlined.LocationOn, "Location",
        if (rough) "You allowed an approximate place. Bluetooth and finding each other need the precise one."
        else "Friends you add see where you are, even when MoshGrid is closed. Calling for help shares it even if sharing is off.", location) { allow(Allowed.LOCATION) }
    AllowCard(Icons.Outlined.NotificationsActive, "Notifications", "Messages, rings and calls for help from friends.", notifications) { allow(Allowed.NOTIFICATIONS) }
    Text("You can say no and change it later. MoshGrid still opens.", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Keeping MoshGrid on in a pocket: without it friends can't find you, so set-up waits for it. */
@Composable
private fun KeepOnStep(facts: com.bitchat.android.mosh.KeepOn.Facts, onConfirm: (com.bitchat.android.mosh.KeepOn.Row) -> Unit) {
    StepTitle("Keep MoshGrid on in your pocket",
        "Phones stop apps to save battery. If yours stops MoshGrid, friends can't find you and your calls for help don't go out.")
    KeepOnRows(facts, onConfirm)
}

/** The phone maker's own battery switches, as steps: Android gives apps no way to ask for those. */
@Composable
internal fun KeepRunningSteps() {
    val maker = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
    val steps = BatteryGuide.stepsFor(Build.MANUFACTURER)
    Why(if (steps.size > 2) "Extra steps for $maker phones" else "More battery tips", steps)
}

/** A card the whole of which toggles a switch; screen readers read the title with the state. */
@Composable
internal fun SwitchCard(icon: ImageVector?, title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    MoshCard {
        Row(
            Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (icon != null) IconBubble(icon, MaterialTheme.colorScheme.secondary)
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                if (subtitle != null) Text(subtitle, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = null)
        }
    }
}

/** A setting the user changes in a system screen: a button until it is done, then a tick. */
@Composable
internal fun ActionCard(icon: ImageVector, title: String, subtitle: String, done: Boolean, action: String, onAction: () -> Unit) {
    MoshCard {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (done) IconBubble(Icons.Filled.Check, MaterialTheme.colorScheme.primary) else IconBubble(icon, MaterialTheme.colorScheme.secondary)
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(if (done) "Done" else subtitle, fontSize = 14.sp,
                    color = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!done) OutlinedButton(onClick = onAction) { Text(action, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
internal fun MoshCard(content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(18.dp)),
    ) { content() }
}

/** "Why?" row: closed by default, opens to a few short points. */
@Composable
internal fun Why(question: String, points: List<String>) {
    var open by rememberSaveable(question) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (open) MaterialTheme.colorScheme.secondary.copy(alpha = 0.08f) else Color.Transparent),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClickLabel = if (open) "Hide" else "Show") { open = !open }
                .semantics { stateDescription = if (open) "Expanded" else "Collapsed" }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val tint = if (open) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
            Icon(Icons.Outlined.Info, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            Text(question, fontSize = 16.sp, color = tint, fontWeight = if (open) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier.weight(1f))
            Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = tint)
        }
        AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.padding(start = 42.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                points.forEach { Text("• $it", fontSize = 15.sp) }
            }
        }
    }
}

@Composable
internal fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    // The whole row toggles, and screen readers read the label with the box.
    Row(Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(label, fontSize = 15.sp)
    }
}

/** Last step: Find and Alerts only work with friends, so add them now, while there's signal. */
@Composable
private fun CrewStep(onScan: () -> Unit) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val invite by com.bitchat.android.mosh.MoshInvites.opened.collectAsState()
    var sentTo by rememberSaveable { mutableStateOf<String?>(null) }
    val from = invite
    StepTitle("Add your friends", when {
        from != null -> "${from.name} invited you. Send a request, and you're connected when ${from.name} accepts."
        sentTo != null -> "Request sent. $sentTo shows as waiting until they accept."
        else -> "Finding and Help only work with friends. Add them now, while you have signal."
    })
    if (from != null) {
        PillButton("Send ${from.name} a request", primary = true, icon = Icons.Filled.Check) {
            scope.launch { if (sendOpenedInvite(context, from) == com.bitchat.android.mosh.MoshInvites.SendResult.Sent) sentTo = from.name }
        }
        Text("Or", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    PillButton("Scan a friend's code", primary = from == null, icon = Icons.Outlined.QrCodeScanner, onClick = onScan)
    PillButton("Share an invite link", primary = false, icon = Icons.Outlined.Share) { scope.launch { shareMyInvite(context) } }
    PillButton("Paste an invite", primary = false, icon = Icons.Outlined.ContentPaste) { pasteInvite(context) }
}
