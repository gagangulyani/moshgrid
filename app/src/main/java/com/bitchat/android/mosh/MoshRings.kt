package com.bitchat.android.mosh

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.bitchat.android.MainActivity
import com.bitchat.android.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * Ring: make a friend's phone ring loudly so they pick it up (Slack's "notify anyway").
 * Message (quiet) < Ring (amber bell, 30 s, ring again once it ends; the receiver can silence a friend for an hour or switch rings off) < Help
 * (red, repeats, never limited). Help always wins: no Ring while my Help is on, and a friend's
 * Help silences their ring. See docs/MOSH_RING.md.
 */
object MoshRings {
    /** What I see after ringing someone: ringing, picked up (with their reply), or no answer. */
    data class Outgoing(val ringId: String, val startedMs: Long, val answeredReply: Int? = null, val stopped: Boolean = false,
                        val receivedMs: Long? = null, val quiet: Boolean = false)

    private val book = RingBook(System::currentTimeMillis)
    private val _outgoing = MutableStateFlow<Map<String, Outgoing>>(emptyMap())
    val outgoing: StateFlow<Map<String, Outgoing>> = _outgoing.asStateFlow()

    /** Friends ringing me right now: peerID to (ringId, ring time). One alarm for all of them. */
    private val ringers = LinkedHashMap<String, Pair<String, Long>>()
    private val seen = LinkedHashSet<String>()
    /** Friends whose phone has confirmed a ring (1.6 or newer): silence from them after 20 s means "not reached". */
    private val confirmers = HashSet<String>()

    @Synchronized fun confirms(peerID: String): Boolean = peerID in confirmers

    sealed interface RingResult { data object Sent : RingResult; data class TooSoon(val atMs: Long) : RingResult; data object HelpOn : RingResult; data object NotReachable : RingResult }

    /** Ring a friend. Off the main thread is fine; the send itself is queued. */
    @Synchronized
    fun ring(context: Context, peerID: String): RingResult {
        if (!MoshRuntime.isInitialised) return RingResult.NotReachable
        if (MoshRuntime.help.activeAlertId != null) return RingResult.HelpOn
        if (MoshRuntime.friends.status(peerID) != FriendStatus.FRIEND) return RingResult.NotReachable
        book.nextAllowedAt(peerID)?.let { return RingResult.TooSoon(it) }
        val now = System.currentTimeMillis()
        val r = Ring(UUID.randomUUID().toString(), Ring.RING, Ring.REASON_NONE, Ring.REPLY_NONE, "", now)
        val route = MoshRuntime.sender.send(r, peerID)
        if (route == MoshRoute.NONE || route == MoshRoute.RATE_LIMITED) return RingResult.NotReachable
        book.noteSent(peerID)
        _outgoing.value = _outgoing.value + (peerID to Outgoing(r.ringId, now))
        MoshMonitor.event(context, "ring_sent")
        return RingResult.Sent
    }

    @Synchronized
    fun stop(context: Context, peerID: String) {
        val o = _outgoing.value[peerID] ?: return
        MoshRuntime.sender.send(Ring(o.ringId, Ring.STOP, Ring.REASON_NONE, Ring.REPLY_NONE, "", System.currentTimeMillis()), peerID)
        _outgoing.value = _outgoing.value + (peerID to o.copy(stopped = true))
    }

    /** I answered (tapped the notification, or a reply button): tell every friend ringing me, stop the alarm. */
    @Synchronized
    fun answer(context: Context, reply: Int) {
        val now = System.currentTimeMillis()
        // The reply ("I'm OK" / "On my way") travels in the answer and shows in the ringer's chat.
        ringers.forEach { (peer, ring) -> MoshRuntime.sender.send(Ring(ring.first, Ring.ANSWERED, Ring.REASON_NONE, reply, "", now), peer) }
        silence(context)
    }

    /** "Silence 1 h" on the alert: rings from everyone ringing me now arrive quietly for an hour. */
    @Synchronized
    fun silenceForAnHour(context: Context) {
        ringers.keys.forEach { book.silence(it) }
        silence(context)
    }

    /** Their Help arrived: Help rings instead, so their ring goes quiet. */
    @Synchronized
    fun onHelpFrom(context: Context, from: String) {
        if (ringers.remove(from) == null) return
        if (ringers.isEmpty()) NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) else show(context, ring = false)
    }

    @Synchronized
    fun silence(context: Context) {
        ringers.clear()
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    @Synchronized
    fun onReceived(context: Context, from: String, r: Ring) {
        if (!seen.add(r.ringId + ":" + r.kind)) return     // the same ring over Bluetooth and the internet
        if (seen.size > 500) seen.remove(seen.first())
        when (r.kind) {
            Ring.ANSWERED -> _outgoing.value[from]?.takeIf { it.ringId == r.ringId }?.let {
                _outgoing.value = _outgoing.value + (from to it.copy(answeredReply = r.reply))
            }
            Ring.RECEIVED -> {
                confirmers += from
                _outgoing.value[from]?.takeIf { it.ringId == r.ringId && it.receivedMs == null }?.let {
                    _outgoing.value = _outgoing.value + (from to it.copy(receivedMs = System.currentTimeMillis(), quiet = r.reply == Ring.RECEIVED_QUIET))
                }
            }
            Ring.STOP -> if (ringers[from]?.first == r.ringId) {
                ringers.remove(from)
                if (ringers.isEmpty()) NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) else show(context, ring = false)
            }
            Ring.RING -> {
                val now = System.currentTimeMillis()
                if (!RingBook.isFresh(r.atMs, now)) return
                if (MoshRuntime.friends.status(from) != FriendStatus.FRIEND) return
                if (MoshRuntime.store.activeHelp.value.containsKey(from)) return   // their Help is already ringing
                // Rings switched off, or this friend silenced for the hour: a normal notification, no alarm.
                val loud = MoshRuntime.prefs.letFriendsRing && !book.isSilenced(from)
                ringers[from] = r.ringId to now
                show(context, ring = loud)
                // Tell the ringer it reached this phone (and whether it is ringing out loud).
                MoshRuntime.sender.send(Ring(r.ringId, Ring.RECEIVED, Ring.REASON_NONE,
                    if (loud) Ring.RECEIVED_LOUD else Ring.RECEIVED_QUIET, r.groupId, now), from)
            }
        }
    }

    /** One notification for everyone ringing me. A new ring restarts the 30 s; a silenced friend rings quietly. */
    private fun show(context: Context, ring: Boolean) {
        if (ringers.isEmpty()) return
        val names = ringers.keys.map { MoshRuntime.friends.displayName(it) ?: "A friend" }
        val title = when (names.size) { 1 -> "${names[0]} is ringing you"; 2 -> "${names[0]} and ${names[1]} are ringing you"; else -> "${names[0]} and ${names.size - 1} others are ringing you" }
        val first = ringers.keys.first()
        val now = System.currentTimeMillis()
        val channel = ensureChannel(context)
        val open = PendingIntent.getActivity(context, NOTIFICATION_ID,
            Intent(context, MainActivity::class.java)
                .putExtra(com.bitchat.android.ui.NotificationManager.EXTRA_OPEN_PRIVATE_CHAT, true)
                .putExtra(com.bitchat.android.ui.NotificationManager.EXTRA_PEER_ID, first)
                .putExtra(EXTRA_RING_ANSWER, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun action(reply: Int, label: String) = NotificationCompat.Action(0, label, PendingIntent.getBroadcast(context, reply,
            Intent(context, RingActionReceiver::class.java).putExtra(EXTRA_REPLY, reply), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText("Tap to open the chat.")
            .setColor(0xFFFFC266.toInt())
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(!ring)
            .setTimeoutAfter(RingBook.ringUntil(ringers.values.map { it.second }, now) - now)
            .addAction(action(Ring.REPLY_OK, "I'm OK"))
            .addAction(action(Ring.REPLY_ON_MY_WAY, "On my way"))
            .addAction(action(REPLY_SILENCE, if (names.size == 1) "Silence ${names[0]} 1 h" else "Silence 1 h"))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        // Keeps sounding (up to the timeout) instead of one beep: the point is that they hear it.
        if (ring) n.flags = n.flags or android.app.Notification.FLAG_INSISTENT
        try { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, n) } catch (_: SecurityException) { MoshMonitor.event(context, "ring_notify_blocked") }
    }

    /** Same alarm channel shape as Help ([HelpNotifier.ensureChannel]), its own channel and name. */
    private fun ensureChannel(context: Context): String {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return CHANNEL_ID
        val id = if (nm.isNotificationPolicyAccessGranted) CHANNEL_ID_DND else CHANNEL_ID
        if (nm.getNotificationChannel(id) != null) return id
        nm.createNotificationChannel(NotificationChannel(id, "Rings from friends", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "A friend rang your phone"
            setBypassDnd(true)
            enableVibration(true)
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build())
        })
        if (id == CHANNEL_ID_DND) runCatching { nm.deleteNotificationChannel(CHANNEL_ID) }
        return id
    }

    /** Opened from the ring notification: that counts as picking up. */
    fun onOpenedFromNotification(context: Context, intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_RING_ANSWER, false) == true) answer(context, Ring.REPLY_NONE)
    }

    /** Debug/test only: clears limits and state. */
    @Synchronized internal fun resetForTest() { ringers.clear(); seen.clear(); confirmers.clear(); _outgoing.value = emptyMap() }

    const val CHANNEL_ID = "mosh_ring"
    const val CHANNEL_ID_DND = "mosh_ring_dnd"
    const val NOTIFICATION_ID = 0x52494E47
    const val EXTRA_RING_ANSWER = "moshgrid_ring_answer"
    const val EXTRA_REPLY = "moshgrid_ring_reply"
    const val REPLY_SILENCE = -1
}

/** The ring notification's buttons: I'm OK, On my way, Silence. */
class RingActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reply = intent.getIntExtra(MoshRings.EXTRA_REPLY, MoshRings.REPLY_SILENCE)
        if (reply == MoshRings.REPLY_SILENCE) MoshRings.silenceForAnHour(context) else MoshRings.answer(context, reply)
    }
}
