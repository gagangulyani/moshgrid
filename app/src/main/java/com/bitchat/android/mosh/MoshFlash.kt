package com.bitchat.android.mosh

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.bitchat.android.MainActivity
import com.bitchat.android.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * "Light up their phone" (close-range Find): I ask a friend nearby to light up their screen in a colour so I
 * can spot them in a crowd. Their phone asks first ("Jo is looking for you nearby"); one tap flashes.
 * Either side can stop; a flash ends by itself after 10 minutes. See docs/MOSH_FIND_CLOSE.md.
 */
object MoshFlash {
    enum class OutState { ASKING, FLASHING, NOT_NOW, STOPPED }
    data class Outgoing(val flashId: String, val color: Int, val startedMs: Long, val state: OutState)
    data class Active(val from: String, val name: String, val flashId: String, val color: Int)

    private val book = FlashBook(System::currentTimeMillis)
    private val seen = LinkedHashSet<String>()

    private val _outgoing = MutableStateFlow<Map<String, Outgoing>>(emptyMap())
    /** Flashes I asked for, by friend. */
    val outgoing: StateFlow<Map<String, Outgoing>> = _outgoing.asStateFlow()

    private val _active = MutableStateFlow<Active?>(null)
    /** The flash on this phone right now; the app shows the flash page while this is set. */
    val active: StateFlow<Active?> = _active.asStateFlow()

    /** Ask [peerID] to flash in [color]. False if they aren't a friend or can't be reached. */
    @Synchronized
    fun ask(context: Context, peerID: String, color: Int): Boolean {
        if (!MoshRuntime.isInitialised || color !in FindFlash.PALETTE) return false
        if (MoshRuntime.friends.status(peerID) != FriendStatus.FRIEND) return false
        val now = System.currentTimeMillis()
        val f = FindFlash(UUID.randomUUID().toString(), FindFlash.ASK, color, now)
        val route = MoshRuntime.sender.send(f, peerID)
        if (route == MoshRoute.NONE || route == MoshRoute.RATE_LIMITED) return false
        _outgoing.value = _outgoing.value + (peerID to Outgoing(f.flashId, color, now, OutState.ASKING))
        MoshMonitor.event(context, "flash_ask_sent")
        return true
    }

    /** I found them, or left Find: tell their phone to stop. */
    @Synchronized
    fun stopAsking(peerID: String) {
        val o = _outgoing.value[peerID] ?: return
        if (o.state == OutState.ASKING || o.state == OutState.FLASHING) {
            MoshRuntime.sender.send(FindFlash(o.flashId, FindFlash.STOP, 0, System.currentTimeMillis()), peerID)
        }
        _outgoing.value = _outgoing.value - peerID
    }

    @Synchronized
    fun onReceived(context: Context, from: String, f: FindFlash) {
        if (!remember("$from/${f.flashId}/${f.kind}")) return   // the same message over Bluetooth and the internet
        when (f.kind) {
            FindFlash.ASK -> if (book.onAsk(from, f)) notifyAsk(context, from, f)
            FindFlash.STOP -> {
                // Only this ask's prompt goes: a late stop for an older ask must not hide a newer one.
                if (book.stopClearsPrompt(from, f.flashId)) NotificationManagerCompat.from(context).cancel(notificationId(from))
                val ended = book.onStop(from, f.flashId)
                if (ended && _active.value?.flashId == f.flashId) _active.value = null
                updateOut(from, f.flashId, OutState.STOPPED)
            }
            FindFlash.FLASHING -> updateOut(from, f.flashId, OutState.FLASHING)
            FindFlash.NOT_NOW -> updateOut(from, f.flashId, OutState.NOT_NOW)
        }
    }

    /**
     * "Light up my screen": start the light and tell the seeker. [flashId] must match the waiting ask, so
     * another app opening MoshGrid with a made-up extra can't start it. Null only from the debug hook.
     */
    @Synchronized
    fun accept(context: Context, from: String, flashId: String?): Boolean {
        val id = flashId ?: book.pending(from)?.flashId ?: return false
        val (ask, replaced) = book.acceptReplacing(from, id) ?: return false
        // Flashing for someone else until now: tell them it stopped.
        replaced?.takeIf { it.first != from || it.second.flashId != ask.flashId }?.let { (peer, f) ->
            MoshRuntime.sender.send(FindFlash(f.flashId, FindFlash.STOP, 0, System.currentTimeMillis()), peer)
        }
        NotificationManagerCompat.from(context).cancel(notificationId(from))
        _active.value = Active(from, nameOf(from), ask.flashId, ask.color)
        MoshRuntime.sender.send(FindFlash(ask.flashId, FindFlash.FLASHING, ask.color, System.currentTimeMillis()), from)
        return true
    }

    /** "Not now" on the notification. */
    @Synchronized
    fun decline(context: Context, from: String) {
        val ask = book.decline(from) ?: return
        NotificationManagerCompat.from(context).cancel(notificationId(from))
        MoshRuntime.sender.send(FindFlash(ask.flashId, FindFlash.NOT_NOW, 0, System.currentTimeMillis()), from)
    }

    /** Stop on the flash page, or the 10 minutes ran out: end it and tell the seeker. */
    @Synchronized
    fun endMine() {
        val (from, f) = book.end() ?: run { _active.value = null; return }
        _active.value = null
        MoshRuntime.sender.send(FindFlash(f.flashId, FindFlash.STOP, 0, System.currentTimeMillis()), from)
    }

    /** Called about once a second by the flash page: the flash ends by itself after 10 minutes. */
    @Synchronized
    fun checkExpiry() {
        if (_active.value != null && book.expired()) endMine()
    }

    /** The notification (or its "Light up my screen" button) opened the app. */
    fun onOpenedFromNotification(context: Context, intent: Intent?) {
        val from = intent?.getStringExtra(EXTRA_FLASH_FROM) ?: return
        val flashId = intent.getStringExtra(EXTRA_FLASH_ID)
        intent.removeExtra(EXTRA_FLASH_FROM); intent.removeExtra(EXTRA_FLASH_ID)
        if (flashId != null) accept(context, from, flashId)
    }

    private fun updateOut(peer: String, flashId: String, state: OutState) {
        val o = _outgoing.value[peer]?.takeIf { it.flashId == flashId } ?: return
        _outgoing.value = _outgoing.value + (peer to o.copy(state = state))
    }

    private fun remember(key: String): Boolean {
        val added = seen.add(key)
        if (seen.size > 500) seen.remove(seen.first())
        return added
    }

    private fun nameOf(peer: String) = runCatching { MoshRuntime.friends.displayName(peer) }.getOrNull() ?: "A friend"

    private fun notificationId(peer: String) = NOTIFICATION_BASE + (peer.hashCode() and 0xFFF)

    private fun notifyAsk(context: Context, from: String, f: FindFlash) {
        val name = nameOf(from)
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Friends finding you", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "A friend nearby asks to light up your screen so they can spot you"
            })
        }
        val id = notificationId(from)
        // Straight to the activity (no trampoline, Android 12+): opening it is the one-tap "yes".
        val flash = PendingIntent.getActivity(context, id,
            Intent(context, MainActivity::class.java).putExtra(EXTRA_FLASH_FROM, from).putExtra(EXTRA_FLASH_ID, f.flashId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notNow = PendingIntent.getBroadcast(context, id,
            Intent(context, FlashActionReceiver::class.java).putExtra(EXTRA_FLASH_FROM, from),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("$name is looking for you nearby")
            .setContentText("Tap to light up your screen so $name can spot you.")
            .setColor(0xFF000000.toInt() or f.color)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setContentIntent(flash)
            .setAutoCancel(true)
            .setTimeoutAfter(RingBook.FRESH_MS)
            .addAction(NotificationCompat.Action(0, "Light up my screen", flash))
            .addAction(NotificationCompat.Action(0, "Not now", notNow))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        try { NotificationManagerCompat.from(context).notify(id, n) } catch (_: SecurityException) { MoshMonitor.event(context, "flash_notify_blocked") }
    }

    /** Debug only (screenshots): show the flash page for a made-up friend without a real ask. */
    internal fun showForDemo(active: Active?) { _active.value = active }

    /** Debug only (screenshots): pretend I asked [peerID] and their phone is in [state]; null clears. */
    internal fun outgoingForDemo(peerID: String, state: OutState?) {
        _outgoing.value = if (state == null) _outgoing.value - peerID
            else _outgoing.value + (peerID to Outgoing("demo", FindFlash.PINK, System.currentTimeMillis(), state))
    }

    /** Erase everything (and tests): no asks, no flash, nothing remembered. */
    @Synchronized fun wipe() { seen.clear(); _outgoing.value = emptyMap(); _active.value = null; book.end() }

    const val CHANNEL_ID = "mosh_find_flash"
    const val EXTRA_FLASH_FROM = "moshgrid_flash_from"
    const val EXTRA_FLASH_ID = "moshgrid_flash_id"
    private const val NOTIFICATION_BASE = 0x464C0000
}

/** "Not now" on the flash request notification. */
class FlashActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val from = intent.getStringExtra(MoshFlash.EXTRA_FLASH_FROM) ?: return
        MoshFlash.decline(context, from)
    }
}
