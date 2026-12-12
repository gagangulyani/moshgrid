package com.bitchat.android.ui.mosh

import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

    @Composable
    private fun RingScreen() {
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1_000); now = System.currentTimeMillis() } }
        val inc = remember(now) { MoshRings.incoming() }
        val ends = remember(now) { MoshRings.ringEndsAt() }
        if (inc == null || (ends != null && now > ends)) { LaunchedEffect(Unit) { finish() }; return }
        Screen(
            tone = MoshColors.Amber, kicker = "Ringing", title = inc.title,
            line = inc.groupName?.let { inc.line },
        ) {
            BigButton("I'm OK", MoshColors.Acid) { MoshRings.answer(this@AlertScreenActivity, Ring.REPLY_OK); finish() }
            BigButton("On my way", MoshColors.Acid) { MoshRings.answer(this@AlertScreenActivity, Ring.REPLY_ON_MY_WAY); finish() }
            BigButton(if (inc.groupName != null) "Open group" else "Open chat", Color.White) {
                MoshRings.openIntent(this@AlertScreenActivity)?.let { openApp(it) } ?: finish()
            }
            QuietButton(if (inc.names.size == 1) "Silence ${inc.names[0]} 1 h" else "Silence 1 h") {
                MoshRings.silenceForAnHour(this@AlertScreenActivity); finish()
            }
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
        Screen(tone = MoshColors.Acid, kicker = "Looking for you", title = "$name is nearby",
            line = "Light up your screen and hold it up high so $name can spot you.") {
            BigButton("Light up my screen", MoshColors.Acid) {
                com.bitchat.android.mosh.MoshFlash.accept(this@AlertScreenActivity, peer, ask)
                openApp(Intent(this@AlertScreenActivity, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
            QuietButton("Not now") { com.bitchat.android.mosh.MoshFlash.decline(this@AlertScreenActivity, peer); finish() }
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
        Screen(tone = MoshColors.Acid, kicker = "Looking for you", title = "$name is coming to find you",
            line = "Stay where you are? $name gets your location every few seconds until they find you.") {
            BigButton("Stay here", MoshColors.Acid) {
                com.bitchat.android.mosh.MoshFindSession.accept(this@AlertScreenActivity, peer)
                openApp(Intent(this@AlertScreenActivity, MainActivity::class.java)
                    .putExtra(com.bitchat.android.mosh.HelpNotifier.EXTRA_OPEN_FIND, peer)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
            QuietButton("Not now") { com.bitchat.android.mosh.MoshFindSession.decline(this@AlertScreenActivity, peer); finish() }
        }
    }

    @Composable
    private fun HelpScreen(peer: String) {
        val active by MoshRuntime.store.activeHelp.collectAsState()
        val alert = active[peer]
        if (alert == null) { LaunchedEffect(Unit) { finish() }; return }
        val name = MoshRuntime.friends.displayName(peer) ?: "A friend"
        val locked by lockedState
        // Locked: who, not the note or where (same as the lock-screen notification).
        val line = when {
            locked -> "Unlock to see where they are."
            HelpRepeater.isLocationUnknown(alert) -> listOfNotNull(alert.note.takeIf { it.isNotBlank() }?.let { "Look for: $it" }, "Location unknown.").joinToString("\n")
            else -> alert.note.takeIf { it.isNotBlank() }?.let { "Look for: $it" }
        }
        Screen(tone = MoshColors.Red, kicker = "Alert", title = "$name needs help", line = line) {
            BigButton("See where", Color.White) {
                HelpNotifier.quiet(this@AlertScreenActivity, peer)
                openApp(Intent(this@AlertScreenActivity, MainActivity::class.java).putExtra(HelpNotifier.EXTRA_OPEN_FIND, peer)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
            QuietButton("Silence") { HelpNotifier.quiet(this@AlertScreenActivity, peer); finish() }
        }
    }

    @Composable
    private fun Screen(tone: Color, kicker: String, title: String, line: String?, buttons: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize().background(Color(0xFF0E0E10)).safeDrawingPadding().padding(24.dp)) {
            Column(Modifier.align(Alignment.Center).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(kicker.uppercase(), color = tone, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp)
                Spacer(Modifier.height(12.dp))
                Text(title, color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, lineHeight = 38.sp)
                if (line != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(line, color = Color.White.copy(alpha = 0.8f), fontSize = 18.sp, textAlign = TextAlign.Center)
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) { buttons() }
        }
    }

    @Composable
    private fun BigButton(label: String, bg: Color, onClick: () -> Unit) {
        Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(28.dp)).background(bg)
            .clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
            Text(label, color = Color(0xFF0E0E10), fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }

    @Composable
    private fun QuietButton(label: String, onClick: () -> Unit) {
        Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(26.dp))
            .clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
            Text(label, color = Color.White.copy(alpha = 0.85f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
