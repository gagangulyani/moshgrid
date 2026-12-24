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
        // They asked for help: a lit, ringing phone could give them away.
        if (MoshRuntime.store.activeHelp.value.containsKey(peerID)) return false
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
        // Lighting up for a friend who also asked me to stay put answers that too (1.7.7): one search, one ring.
        if (MoshFindSession.pendingAsk(from) != null) runCatching { MoshFindSession.accept(context, from) }
        _active.value = Active(from, nameOf(from), ask.flashId, ask.color)
        MoshRuntime.sender.send(FindFlash(ask.flashId, FindFlash.FLASHING, ask.color, System.currentTimeMillis()), from)
        return true
    }

    /** The id of [from]'s ask still waiting for an answer, or null (answered, stopped or expired). */
    @Synchronized fun pendingAsk(from: String): String? = book.pending(from)?.flashId

    /** "Not now" on the notification. */
    @Synchronized
    fun decline(context: Context, from: String, savedId: String? = null) {
        NotificationManagerCompat.from(context).cancel(notificationId(from))
        val id = book.decline(from)?.flashId ?: savedId ?: return
        MoshRuntime.sender.send(FindFlash(id, FindFlash.NOT_NOW, 0, System.currentTimeMillis()), from)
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
        if (flashId == null || accept(context, from, flashId)) return
        // Ended, or the app restarted since: without the ask on record the light doesn't start (another app could
        // have made this up). Say so instead of doing nothing (1.8.1).
        NotificationManagerCompat.from(context).cancel(notificationId(from))
        val replayed = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0  // reopened from Recents: not a tap on it
        if (!replayed && _active.value?.flashId != flashId)
            android.widget.Toast.makeText(context, "That request has ended. They can ask again.", android.widget.Toast.LENGTH_LONG).show()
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

    /**
     * 1.7.5: rings like a call (user: "the other person will not get it"). Full screen over the lock screen,
     * ringtone until answered or 2 minutes, Light up my screen / Not now. Same rules as Ring: rings off in
     * Settings, or this friend silenced for the hour, gives a normal notification instead.
     */
    private fun notifyAsk(context: Context, from: String, f: FindFlash) {
        val copy = NoteCopy.flash(nameOf(from))
        val myAlertOn = MoshRuntime.help.activeAlertId != null
        val loud = !myAlertOn && MoshRuntime.prefs.letFriendsRing && !MoshRings.isSilenced(from)
        val channel = if (loud) ensureCallChannel(context) else ensureQuietChannel(context)
        val id = notificationId(from)
        // Straight to the activity (no trampoline, Android 12+): opening it is the one-tap "yes".
        val flash = PendingIntent.getActivity(context, id,
            Intent(context, MainActivity::class.java).putExtra(EXTRA_FLASH_FROM, from).putExtra(EXTRA_FLASH_ID, f.flashId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notNow = PendingIntent.getBroadcast(context, id,
            Intent(context, FlashActionReceiver::class.java).putExtra(EXTRA_FLASH_FROM, from).putExtra(EXTRA_FLASH_ID, f.flashId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(copy.title)
            .setContentText(copy.text)
            .setColor(0xFF000000.toInt() or f.color)
            .setPriority(if (loud) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
            .setCategory(if (loud) NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_MESSAGE)
            .setGroup(TakeOver.GROUP_FLASH + from)
            .setContentIntent(flash)
            .setAutoCancel(true)
            .setTimeoutAfter(RingBook.FRESH_MS)
            .setSilent(myAlertOn)
            .addAction(NotificationCompat.Action(0, "Light up my screen", flash))
            .addAction(NotificationCompat.Action(0, "Not now", notNow))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(copy.publicTitle).build())
            // The prompt screen asks first: a full-screen intent must never light the phone up by itself.
            .apply { if (loud) setFullScreenIntent(TakeOver.pending(context, TakeOver.KIND_FLASH, from, id), true) }
            .build()
        if (loud) n.flags = n.flags or android.app.Notification.FLAG_INSISTENT
        try { NotificationManagerCompat.from(context).notify(id, n) } catch (_: SecurityException) { MoshMonitor.event(context, "flash_notify_blocked"); return }
        if (loud) TakeOver.maybeOpen(context, TakeOver.KIND_FLASH, from)
    }

    private fun ensureQuietChannel(context: Context): String {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return CHANNEL_ID
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Friends finding you", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "A friend nearby asks to light up your screen so they can spot you"
            })
        }
        return CHANNEL_ID
    }

    /** Ringtone channel, like Ring's; bypasses Do Not Disturb only when MoshGrid was given that access. */
    private fun ensureCallChannel(context: Context): String {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return CALL_CHANNEL_ID
        if (nm.getNotificationChannel(CALL_CHANNEL_ID) == null) {
            nm.createNotificationChannel(NotificationChannel(CALL_CHANNEL_ID, "Friends looking for you nearby", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Rings like a call when a friend nearby asks you to light up your screen"
                setBypassDnd(true)
                enableVibration(true)
                setSound(android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE),
                    android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build())
            })
        }
        return CALL_CHANNEL_ID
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
    const val CALL_CHANNEL_ID = "mosh_find_flash_call"
    const val EXTRA_FLASH_FROM = "moshgrid_flash_from"
    const val EXTRA_FLASH_ID = "moshgrid_flash_id"
    private const val NOTIFICATION_BASE = 0x464C0000
}

/** "Not now" on the flash request notification. */
class FlashActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (TurnOff.isOff(context)) return  // turned off: nothing goes out
        val from = intent.getStringExtra(MoshFlash.EXTRA_FLASH_FROM) ?: return
        MoshFlash.decline(context, from, intent.getStringExtra(MoshFlash.EXTRA_FLASH_ID))
    }
}
