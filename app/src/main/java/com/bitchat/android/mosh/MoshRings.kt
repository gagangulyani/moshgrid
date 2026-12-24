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

    /** Someone ringing me right now; [groupId] and [reason] for a group ring. */
    private data class Ringer(val ringId: String, val atMs: Long, val groupId: String = "", val reason: Int = Ring.REASON_NONE)
    /** Everyone ringing me right now, by peerID. One alarm for all of them. */
    private val ringers = LinkedHashMap<String, Ringer>()

    /** A group ring I started (1.6): who it went out to. Each member's state is in [outgoing] under their peerID. */
    data class GroupRing(val ringId: String, val startedMs: Long, val reason: Int, val members: List<String>)
    private val _groupRings = MutableStateFlow<Map<String, GroupRing>>(emptyMap())
    val groupRings: StateFlow<Map<String, GroupRing>> = _groupRings.asStateFlow()
    private val seen = LinkedHashSet<String>()
    /** Friends whose phone has confirmed a ring (1.6 or newer): silence from them after 20 s means "not reached". */
    private val confirmers = HashSet<String>()

    @Synchronized fun confirms(peerID: String): Boolean = peerID in confirmers

    sealed interface RingResult { data object Sent : RingResult; data class TooSoon(val atMs: Long) : RingResult; data object HelpOn : RingResult; data object NotReachable : RingResult; data object TheirAlert : RingResult }

    /** Ring a friend. Off the main thread is fine; the send itself is queued. */
    @Synchronized
    fun ring(context: Context, peerID: String): RingResult {
        if (!MoshRuntime.isInitialised) return RingResult.NotReachable
        if (MoshRuntime.help.activeAlertId != null) return RingResult.HelpOn
        if (MoshRuntime.friends.status(peerID) != FriendStatus.FRIEND) return RingResult.NotReachable
        // They asked for help: their phone must not make a sound because of us. They may be hiding.
        if (MoshRuntime.store.activeHelp.value.containsKey(peerID)) return RingResult.TheirAlert
        book.nextAllowedAt(peerID)?.let { return RingResult.TooSoon(it) }
        val now = System.currentTimeMillis()
        val r = Ring(UUID.randomUUID().toString(), Ring.RING, RingBook.ONE_TO_ONE_REASON, Ring.REPLY_NONE, "", now)
        val route = MoshRuntime.sender.send(r, peerID)
        if (route == MoshRoute.NONE || route == MoshRoute.RATE_LIMITED) return RingResult.NotReachable
        book.noteSent(peerID)
        _outgoing.value = _outgoing.value + (peerID to Outgoing(r.ringId, now))
        MoshMonitor.event(context, "ring_sent")
        return RingResult.Sent
    }

    /**
     * Ring everyone in [groupId] who allows rings (1.6), for [reason] (one of [RingBook.GROUP_CHOICES]). One ring id for
     * all of them. 1.9.0 (R7): what goes on the wire is [RingBook.groupSend], never 4 or 5; their words go as a chat line.
     */
    @Synchronized
    fun ringGroup(context: Context, groupId: String, reason: Int): RingResult {
        if (!MoshRuntime.isInitialised) return RingResult.NotReachable
        if (MoshRuntime.help.activeAlertId != null) return RingResult.HelpOn
        val key = "g:$groupId"
        book.nextAllowedAt(key)?.let { return RingResult.TooSoon(it) }
        val now = System.currentTimeMillis()
        val send = RingBook.groupSend(reason)
        val r = Ring(UUID.randomUUID().toString(), Ring.RING, send.reason, Ring.REPLY_NONE, groupId, now)
        val reached = MoshGroups.sendToMembers(groupId, r)
        if (reached.isEmpty()) return RingResult.NotReachable
        send.chatLine?.let { MoshGroups.sendText(groupId, it) }
        book.noteSent(key)
        _outgoing.value = _outgoing.value + reached.associateWith { Outgoing(r.ringId, now) }
        _groupRings.value = _groupRings.value + (groupId to GroupRing(r.ringId, now, reason, reached))
        MoshMonitor.event(context, "group_ring_sent")
        return RingResult.Sent
    }

    @Synchronized
    fun stopGroup(groupId: String) {
        val g = _groupRings.value[groupId] ?: return
        val stop = Ring(g.ringId, Ring.STOP, RingBook.groupSend(g.reason).reason, Ring.REPLY_NONE, groupId, System.currentTimeMillis())
        MoshGroups.sendToMembers(groupId, stop)
        _outgoing.value = _outgoing.value + g.members.mapNotNull { p -> _outgoing.value[p]?.takeIf { it.ringId == g.ringId }?.let { p to it.copy(stopped = true) } }
    }

    /** A reply to whoever rang: friends through the usual sender, fellow group members through the group. */
    private fun reply(peer: String, r: Ring) {
        if (r.groupId.isNotEmpty() && MoshRuntime.friends.status(peer) != FriendStatus.FRIEND) MoshGroups.sendToPeer(peer, r)
        else MoshRuntime.sender.send(r, peer)
    }

    @Synchronized
    fun stop(context: Context, peerID: String) {
        val o = _outgoing.value[peerID] ?: return
        MoshRuntime.sender.send(Ring(o.ringId, Ring.STOP, Ring.REASON_NONE, Ring.REPLY_NONE, "", System.currentTimeMillis()), peerID)
        _outgoing.value = _outgoing.value + (peerID to o.copy(stopped = true))
    }

    /** I answered (tapped the notification, or a reply button): tell every friend ringing me, stop the alarm. */
    @Synchronized
    fun answer(context: Context, reply: Int, saved: Intent? = null) {
        dropOld()
        restoreRingers(saved)
        val now = System.currentTimeMillis()
        // The reply ("I'm OK" / "On my way") travels in the answer and shows in the ringer's chat.
        ringers.forEach { (peer, ring) -> reply(peer, Ring(ring.ringId, Ring.ANSWERED, Ring.REASON_NONE, reply, ring.groupId, now)) }
        silence(context)
    }

    /** A friend I silenced for the hour (1.7.5: their light-up asks arrive quietly too). */
    @Synchronized fun isSilenced(peer: String): Boolean = book.isSilenced(peer)

    /** "Silence 1 h" on the alert: rings from everyone ringing me now arrive quietly for an hour. */
    @Synchronized
    fun silenceForAnHour(context: Context, saved: Intent? = null) {
        restoreRingers(saved)
        ringers.keys.forEach { book.silence(it) }
        silence(context)
    }

    /** 1.8.1: the app restarted since the ring, so who rang is only in the notification's button. The reply still goes. */
    private fun restoreRingers(saved: Intent?) {
        if (ringers.isNotEmpty()) return
        val peers = saved?.getStringArrayExtra(EXTRA_PEERS) ?: return
        val ids = saved.getStringArrayExtra(EXTRA_RING_IDS) ?: return
        val groups = saved.getStringArrayExtra(EXTRA_GROUPS) ?: return
        if (ids.size != peers.size || groups.size != peers.size) return
        // Not one this run already knows (answered), and a late copy of it must not ring again.
        peers.forEachIndexed { i, p ->
            if (seen.add(p + ":" + ids[i] + ":" + Ring.RING)) ringers[p] = Ringer(ids[i], System.currentTimeMillis(), groups[i])
        }
    }

    private fun Intent.putRingers() = putExtra(EXTRA_PEERS, ringers.keys.toTypedArray())
        .putExtra(EXTRA_RING_IDS, ringers.values.map { it.ringId }.toTypedArray())
        .putExtra(EXTRA_GROUPS, ringers.values.map { it.groupId }.toTypedArray())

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
        // The same ring over Bluetooth and the internet. Per sender: everyone in a group answers with the same ring id.
        if (!seen.add(from + ":" + r.ringId + ":" + r.kind)) return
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
            Ring.STOP -> if (ringers[from]?.ringId == r.ringId) {
                ringers.remove(from)
                if (ringers.isEmpty()) NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) else show(context, ring = false)
            }
            Ring.RING -> {
                val now = System.currentTimeMillis()
                if (!RingBook.isFresh(r.atMs, now)) return
                val friend = MoshRuntime.friends.status(from) == FriendStatus.FRIEND
                if (!RingBook.accepts(friend, r.groupId, MoshGroups.isMember(r.groupId, from))) return
                if (MoshRuntime.store.activeHelp.value.containsKey(from)) return   // their Help is already ringing
                // Rings switched off, or this friend silenced for the hour: a normal notification, no alarm.
                // While my own Alert is on nothing rings out loud: a sound could give me away.
                val loud = MoshRuntime.help.activeAlertId == null && MoshRuntime.prefs.letFriendsRing && !book.isSilenced(from)
                ringers[from] = Ringer(r.ringId, now, r.groupId, r.reason)
                show(context, ring = loud)
                // Tell the ringer it reached this phone (and whether it is ringing out loud).
                reply(from, Ring(r.ringId, Ring.RECEIVED, Ring.REASON_NONE,
                    if (loud) Ring.RECEIVED_LOUD else Ring.RECEIVED_QUIET, r.groupId, now))
            }
        }
    }

    /**
     * Who is ringing me now: title, line and names; null when nobody is. [why]: the group and the reason (board InRing),
     * null for a plain one-to-one ring. [peer]: the newest ringer; [onlyOne]: nobody else rings at the same time.
     */
    data class Incoming(val title: String, val line: String, val names: List<String>, val groupName: String?, val peer: String,
                        val why: String? = null, val onlyOne: Boolean = true)

    @Synchronized fun incoming(): Incoming? {
        dropOld()
        if (ringers.isEmpty()) return null
        val names = ringers.keys.map { MoshRuntime.friends.displayName(it) ?: MoshGroups.memberByPeer(it)?.name ?: "A friend" }
        val title = RingBook.ringTitle(names)
        val newest = ringers.entries.maxBy { it.value.atMs }
        // A group ring says which group and why ("Camp crew · “Come to me”") and opens the group. From 1.9.0 a one-to-one
        // ring may carry a reason too (decoded only; 1.9.1 sends it).
        val groupName = newest.value.groupId.takeIf { it.isNotEmpty() }?.let { id -> MoshGroups.store.groups.value.firstOrNull { it.id == id }?.roster?.name }
        val why = RingBook.ringLine(groupName, newest.value.reason)
        return Incoming(title, why ?: "Tap to open the chat.", names, groupName, newest.key, why, ringers.size == 1)
    }

    /** A ring nobody answered is over when its sound stops (with a few seconds for a late tap). */
    private fun dropOld() { val now = System.currentTimeMillis(); ringers.values.removeAll { RingBook.isOver(it.atMs, now) } }

    /** When the current ring stops sounding (the notification times out then); null when nobody rings. */
    @Synchronized fun ringEndsAt(): Long? =
        if (ringers.isEmpty()) null else RingBook.ringUntil(ringers.values.map { it.atMs }, System.currentTimeMillis())

    /** Opens the chat (or group) of whoever is ringing, and counts as picking up. */
    @Synchronized fun openIntent(context: Context): Intent? {
        if (ringers.isEmpty()) return null
        val newest = ringers.values.maxBy { it.atMs }
        val target = Intent(context, MainActivity::class.java).putExtra(EXTRA_RING_ANSWER, true).putRingers()
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (newest.groupId.isNotEmpty()) target.putExtra(GroupNotifier.EXTRA_OPEN_GROUP, newest.groupId)
        else target.putExtra(com.bitchat.android.ui.NotificationManager.EXTRA_OPEN_PRIVATE_CHAT, true)
            .putExtra(com.bitchat.android.ui.NotificationManager.EXTRA_PEER_ID, ringers.keys.first())
        return target
    }

    /** One notification for everyone ringing me. A new ring restarts the 30 s; a silenced friend rings quietly. */
    private fun show(context: Context, ring: Boolean) {
        val inc = incoming() ?: return
        val names = inc.names
        val copy = NoteCopy.ring(names, inc.why)  // group and reason, or a one-to-one reason (Lane C); NoteCopy for the words
        val now = System.currentTimeMillis()
        val channel = ensureChannel(context)
        val target = openIntent(context) ?: return
        val open = PendingIntent.getActivity(context, NOTIFICATION_ID, target,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun action(reply: Int, label: String) = NotificationCompat.Action(0, label, PendingIntent.getBroadcast(context, reply,
            Intent(context, RingActionReceiver::class.java).putExtra(EXTRA_REPLY, reply).putRingers(), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(copy.title)
            .setContentText(copy.text)
            .setColor(0xFFFFC266.toInt())
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setGroup(TakeOver.GROUP_RING)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(!ring)
            .setSilent(MoshRuntime.help.activeAlertId != null)
            .setTimeoutAfter(RingBook.ringUntil(ringers.values.map { it.atMs }, now) - now)
            .addAction(action(Ring.REPLY_OK, "I'm OK"))
            .addAction(action(Ring.REPLY_ON_MY_WAY, "On my way"))
            .addAction(action(REPLY_SILENCE, if (names.size == 1) "Silence ${NoteCopy.name(names[0], 12)} 1 h" else "Silence 1 h"))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(copy.publicTitle).setCategory(NotificationCompat.CATEGORY_CALL).build())
            // Rings out loud: takes over the screen like a call (lock screen too); quiet rings stay a notification.
            .apply { if (ring) setFullScreenIntent(TakeOver.pending(context, TakeOver.KIND_RING, null, NOTIFICATION_ID), true) }
            .build()
        // Keeps sounding (up to the timeout) instead of one beep: the point is that they hear it.
        if (ring) n.flags = n.flags or android.app.Notification.FLAG_INSISTENT
        try { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, n) } catch (_: SecurityException) { MoshMonitor.event(context, "ring_notify_blocked"); return }
        if (ring) TakeOver.maybeOpen(context, TakeOver.KIND_RING, null)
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

    /** 1.9 (8.4): the found ring of Looking for rings on this same channel, also on silent when allowed. */
    internal fun ringChannel(context: Context): String = ensureChannel(context)

    /** Opened from the ring notification: that counts as picking up. */
    fun onOpenedFromNotification(context: Context, intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_RING_ANSWER, false) == true) answer(context, Ring.REPLY_NONE, intent)
    }

    /** Debug/test only: clears limits and state. */
    @Synchronized internal fun resetForTest() { ringers.clear(); seen.clear(); confirmers.clear(); _outgoing.value = emptyMap(); _groupRings.value = emptyMap() }

    const val CHANNEL_ID = "mosh_ring"
    const val CHANNEL_ID_DND = "mosh_ring_dnd"
    const val NOTIFICATION_ID = 0x52494E47
    const val EXTRA_RING_ANSWER = "moshgrid_ring_answer"
    const val EXTRA_REPLY = "moshgrid_ring_reply"
    const val REPLY_SILENCE = -1
    private const val EXTRA_PEERS = "moshgrid_ring_peers"
    private const val EXTRA_RING_IDS = "moshgrid_ring_ids"
    private const val EXTRA_GROUPS = "moshgrid_ring_groups"
}

/** The ring notification's buttons: I'm OK, On my way, Silence. */
class RingActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        NotificationManagerCompat.from(context).cancel(MoshRings.NOTIFICATION_ID)
        if (TurnOff.isOff(context)) return  // turned off: nothing goes out
        val reply = intent.getIntExtra(MoshRings.EXTRA_REPLY, MoshRings.REPLY_SILENCE)
        if (reply == MoshRings.REPLY_SILENCE) MoshRings.silenceForAnHour(context, intent) else MoshRings.answer(context, reply, intent)
    }
}
