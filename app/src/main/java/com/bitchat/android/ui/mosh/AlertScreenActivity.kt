package com.bitchat.android.ui.mosh

import androidx.compose.ui.graphics.Color
import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.bitchat.android.MainActivity
import com.bitchat.android.mosh.HelpNotifier
import com.bitchat.android.mosh.HelpRepeater
import com.bitchat.android.mosh.MoshRings
import com.bitchat.android.mosh.MoshRuntime
import com.bitchat.android.mosh.Ring
import com.bitchat.android.mosh.TakeOver
import com.bitchat.android.ui.theme.BitchatTheme

/**
 * A friend's ring or Alert on the whole screen, like an incoming call, also over the lock screen.
 * Over the lock screen it shows who and what only: no note, no place, no chat. Anything that opens
 * the app asks to unlock first. It closes itself when the ring or Alert ends.
 */
class AlertScreenActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        // Screen stays on for the first minute only (while it rings), so the phone still locks and sleeps after.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.postDelayed({ window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }, HelpNotifier.INSISTENT_MS)
        MoshRuntime.init(this)
        // The note may show only while unlocked: follow the lock as it changes (power button, unlock).
        registerReceiver(lockWatch, android.content.IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_SCREEN_ON)
        })
        render(intent)
    }

    private val lockedState = androidx.compose.runtime.mutableStateOf(true)
    private val lockWatch = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: Intent) {
            lockedState.value = i.action == Intent.ACTION_SCREEN_OFF || isLockedNow()
        }
    }

    override fun onResume() { super.onResume(); lockedState.value = isLockedNow() }

    override fun onDestroy() { runCatching { unregisterReceiver(lockWatch) }; super.onDestroy() }

    private var showing: String? = null

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // An Alert on screen stays until it's handled; a ring never covers it.
        if (!TakeOver.replaces(showing, intent.getStringExtra(TakeOver.EXTRA_KIND) ?: return)) return
        setIntent(intent)
        render(intent)
    }

    private fun render(i: Intent) {
        val kind = i.getStringExtra(TakeOver.EXTRA_KIND)
        showing = kind
        lockedState.value = isLockedNow()
        val peer = i.getStringExtra(TakeOver.EXTRA_PEER)
        val ask = i.getStringExtra(TakeOver.EXTRA_ASK)
        if (kind == TakeOver.KIND_SEEK && peer != null && ask != null && MoshRuntime.isInitialised)
            com.bitchat.android.mosh.MoshFindSession.restoreAsk(peer, ask)
        setContent {
            BitchatTheme(darkTheme = true) {
                when (kind) {
                    TakeOver.KIND_RING -> RingScreen()
                    TakeOver.KIND_HELP -> if (peer != null) HelpScreen(peer) else finish()
                    TakeOver.KIND_FLASH -> if (peer != null) FlashScreen(peer) else finish()
                    TakeOver.KIND_SEEK -> if (peer != null) SeekScreen(peer) else finish()
                    TakeOver.KIND_FOUND -> if (peer != null) FoundScreen(peer) else finish()
                    else -> finish()
                }
            }
        }
    }

    private fun isLockedNow() = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    /** Unlock if needed, then open the app with [target]. */
    private fun openApp(target: Intent) {
        val km = getSystemService(KeyguardManager::class.java)
        if (km != null && km.isKeyguardLocked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() { startActivity(target); finish() }
            })
        } else {
            startActivity(target); finish()
        }
    }

    /** Unlock, then [go]; nothing happens if the unlock is cancelled (R8). */
    private fun afterUnlock(go: () -> Unit) {
        val km = getSystemService(KeyguardManager::class.java)
        val locked = km != null && km.isKeyguardLocked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
        com.bitchat.android.mosh.RingAnswer.whenUnlocked(locked, unlock = { done ->
            km?.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() { done(true) }
                override fun onDismissCancelled() { done(false) }
                override fun onDismissError() { done(false) }
            })
        }, go = go)
    }

    /** Board InRing: who rings and why, then the answers. "Send where I am" only for a mutual friend I haven't paused (R8). */
    @Composable
    private fun RingScreen() {
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1_000); now = System.currentTimeMillis() } }
        val inc = remember(now) { MoshRings.incoming() }
        val ends = remember(now) { MoshRings.ringEndsAt() }
        if (inc == null || (ends != null && now > ends)) { LaunchedEffect(Unit) { finish() }; return }
        val locked by lockedState
        val copy = com.bitchat.android.mosh.CallCopy.inRing(inc.title, inc.why, locked)
        val ringer = inc.peer
        val mutual = MoshRuntime.mutualFriends().any { it.peerID == ringer }
        val place = inc.onlyOne && com.bitchat.android.mosh.RingAnswer.placeButton(mutual, ringer in MoshRuntime.prefs.pausedFriends)
        AskPage(copy.title, copy.sub, note = copy.note, picture = { RingPicture(inc.names[0], inc.peer, it) }) {
            if (place) AskButton("Send where I am", Icons.Outlined.LocationOn) {
                afterUnlock {
                    MoshRings.answer(this@AlertScreenActivity, Ring.REPLY_OK)
                    // Checked again now: they may have been removed or paused while it rang.
                    com.bitchat.android.mosh.RingAnswer.sendWhereIAm(ringer, MoshRuntime.mutualFriends().map { it.peerID }.toSet(),
                        MoshRuntime.prefs.pausedFriends, MoshRuntime.myLocation.value) { p, to -> MoshRuntime.sender.send(p, to) }
                    finish()
                }
            }
            if (place) AskTile2("On my way", Icons.AutoMirrored.Filled.DirectionsWalk, "I'm OK", Icons.Outlined.Check)
            else {
                AskButton("On my way", Icons.AutoMirrored.Filled.DirectionsWalk) { MoshRings.answer(this@AlertScreenActivity, Ring.REPLY_ON_MY_WAY); finish() }
                AskNo("I'm OK") { MoshRings.answer(this@AlertScreenActivity, Ring.REPLY_OK); finish() }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AskTile("Not now", Icons.Outlined.Close) { MoshRings.silence(this@AlertScreenActivity); finish() }
                AskTile("Silence for 1 h", Icons.Outlined.NotificationsOff) { MoshRings.silenceForAnHour(this@AlertScreenActivity); finish() }
            }
        }
    }

    /** On my way and I'm OK side by side, under "Send where I am". */
    @Composable
    private fun AskTile2(a: String, aIcon: androidx.compose.ui.graphics.vector.ImageVector, b: String, bIcon: androidx.compose.ui.graphics.vector.ImageVector) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AskTile(a, aIcon) { MoshRings.answer(this@AlertScreenActivity, Ring.REPLY_ON_MY_WAY); finish() }
            AskTile(b, bIcon) { MoshRings.answer(this@AlertScreenActivity, Ring.REPLY_OK); finish() }
        }
    }

    /** A friend nearby asks me to light up (1.7.5). Nothing lights until I say yes here. */
    @Composable
    private fun FlashScreen(peer: String) {
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1_000); now = System.currentTimeMillis() } }
        val ask = remember(now) { com.bitchat.android.mosh.MoshFlash.pendingAsk(peer) }
        if (ask == null) { LaunchedEffect(Unit) { finish() }; return }
        val name = MoshRuntime.friends.displayName(peer) ?: "A friend"
        AskPage("$name can't spot you", "Light up your screen and hold it high?", picture = { LightPicture(avatarColor(peer), it) }) {
            AskButton("Light up", Icons.Filled.FlashlightOn) {
                com.bitchat.android.mosh.MoshFlash.accept(this@AlertScreenActivity, peer, ask)
                openApp(Intent(this@AlertScreenActivity, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
            AskNo("Not now") { com.bitchat.android.mosh.MoshFlash.decline(this@AlertScreenActivity, peer); finish() }
        }
    }

    /**
     * A friend opened Find on me (1.7.7): rings like a call. Stay here sends my location every few seconds and
     * opens MoshGrid on them, screen kept on, so I can see them coming.
     */
    @Composable
    private fun SeekScreen(peer: String) {
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1_000); now = System.currentTimeMillis() } }
        val ask = remember(now) { com.bitchat.android.mosh.MoshFindSession.pendingAsk(peer) }
        if (ask == null) { LaunchedEffect(Unit) { finish() }; return }
        val name = MoshRuntime.friends.displayName(peer) ?: "A friend"
        val locked by lockedState
        val me by MoshRuntime.myLocation.collectAsState()
        val places by MoshRuntime.store.locations.collectAsState()
        val heading = rememberHeadingState()
        // An old place would point the wrong way: they are walking.
        val them = places[peer]?.takeIf { now - it.takenAtMs < com.bitchat.android.mosh.STALE_LOCATION_MS }
        val copy = com.bitchat.android.mosh.CallCopy.inComing(name, locked)
        AskPage(copy.title, copy.sub, note = copy.note,
            picture = { ComingPicture(name, peer, me, them, locked, heading, it) }) {
            AskButton("OK, I'll wait", Icons.Outlined.LocationOn) {
                com.bitchat.android.mosh.MoshFindSession.accept(this@AlertScreenActivity, peer)
                openApp(Intent(this@AlertScreenActivity, MainActivity::class.java)
                    .putExtra(com.bitchat.android.mosh.HelpNotifier.EXTRA_OPEN_FIND, peer)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
            AskNo("Not now") { com.bitchat.android.mosh.MoshFindSession.decline(this@AlertScreenActivity, peer); finish() }
        }
    }

    @Composable
    private fun HelpScreen(peer: String) {
        val active by MoshRuntime.store.activeHelp.collectAsState()
        val alert = active[peer]
        if (alert == null) { LaunchedEffect(Unit) { finish() }; return }
        val name = MoshRuntime.friends.displayName(peer) ?: "A friend"
        val locked by lockedState
        val me by MoshRuntime.myLocation.collectAsState()
        val heading = rememberHeadingState()
        val here = me
        val unknown = HelpRepeater.isLocationUnknown(alert)
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(10_000); now = System.currentTimeMillis() } }
        val mins = (now - alert.raisedAtMs).coerceAtLeast(0) / 60_000
        // Locked: who, not the note or where (same as the lock-screen notification).
        val place = if (unknown) null else com.bitchat.android.mosh.LocationUpdate(alert.lat, alert.lon, alert.accuracyM, alert.raisedAtMs, 0)
        val from = heading.value.headingDeg?.let { h -> if (here != null && place != null)
            com.bitchat.android.mosh.directionWords(com.bitchat.android.mosh.bearingDeg(here.lat, here.lon, place.lat, place.lon) - h) else null }
        val same = here != null && place != null &&
            com.bitchat.android.mosh.distanceM(here.lat, here.lon, place.lat, place.lon) <= com.bitchat.android.mosh.SAME_PLACE_M
        val copy = com.bitchat.android.mosh.HelpCopy.inHelp(name, locked, helpAway(here, alert), unknown, mins, alert.note, from, sameSpot = same)
        AskPage(copy.title, copy.sub, note = copy.note,
            picture = { if (!locked && here != null && place != null) ComingPicture(name, peer, here, place, false, heading, it, wedge = Color(0xFF5A0D12)) else AlertPicture(name, peer, it) }) {
            val seeWhere = {
                HelpNotifier.quiet(this@AlertScreenActivity, peer)
                openApp(Intent(this@AlertScreenActivity, MainActivity::class.java).putExtra(HelpNotifier.EXTRA_OPEN_FIND, peer)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
            // Their phone says so, then Find shows the way.
            AskButton(com.bitchat.android.mosh.HelpCopy.COMING, Icons.AutoMirrored.Filled.DirectionsWalk) {
                com.bitchat.android.mosh.AlertProof.sayComing(this@AlertScreenActivity, peer); seeWhere()
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AskTile("See where", Icons.Outlined.LocationOn, seeWhere)
                AskTile("Silence", Icons.Outlined.NotificationsOff) { HelpNotifier.quiet(this@AlertScreenActivity, peer); finish() }
            }
        }
    }

    /**
     * 1.9 (board FoundRing): a friend I was looking for is found. Rings like a call for 30 s. Locked: only the name
     * (lock screen rule); Show me the way unlocks first, then opens Find on them.
     */
    @Composable
    private fun FoundScreen(peer: String) {
        val ringing by com.bitchat.android.mosh.MoshLooking.ringing.collectAsState()
        val found = ringing[peer]
        if (found == null) { LaunchedEffect(Unit) { finish() }; return }
        val name = MoshRuntime.friends.displayName(peer) ?: "A friend"
        val locked by lockedState
        val copy = com.bitchat.android.mosh.FoundCopy.page(name, found.route, found.away, locked)
        AskPage(copy.title, copy.sub, picture = { RingPicture(name, peer, it) }) {
            AskButton("Show me the way", Icons.AutoMirrored.Filled.DirectionsWalk) {
                com.bitchat.android.mosh.MoshLooking.answer(this@AlertScreenActivity, peer)
                openApp(Intent(this@AlertScreenActivity, MainActivity::class.java).putExtra(HelpNotifier.EXTRA_OPEN_FIND, peer)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
            AskNo("Stop ringing") { com.bitchat.android.mosh.MoshLooking.stopRinging(this@AlertScreenActivity, peer); finish() }
        }
    }
}
