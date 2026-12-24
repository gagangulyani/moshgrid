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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Searches at runtime (1.7.5, [FindSession], rules in [FindSessionBook]). "Tell Jo I'm coming" asks them to stay
 * put (1.8.1: looking at the compass alone tells nobody); if they say yes, their phone sends me its location every few seconds for at most 15
 * minutes, and stops at Found, Stop, or 15 minutes. Friends only (mutual).
 * 1.8: the search no longer ends when I leave the Finding page; an ongoing "Finding Jo" notification has Stop.
 * The ask goes again with a fresh time until their phone says it got it ([FindSession.RECEIVED]) or answers.
 */
object MoshFindSession {
    private val book = FindSessionBook(System::currentTimeMillis)
    private val _mine = MutableStateFlow<Map<String, FindSessionBook.Mine>>(emptyMap())
    /** My asks per friend and their answers, for the Finding page. */
    val mine: StateFlow<Map<String, FindSessionBook.Mine>> = _mine.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    /** Debug/test only: drop this many start copies without sending them (E2E: the first one is lost). */
    @Volatile internal var dropStartsForTest = 0

    // As the seeker.

    /** "Tell Jo I'm coming" on the Finding page: ask them to stay put (once per search) and speed up my own fixes. */
    @Synchronized fun startSeeking(peer: String) {
        if (!MoshRuntime.isInitialised || MoshRuntime.friends.status(peer) != FriendStatus.FRIEND) return
        // They asked for help: "See where" must not make their phone ring. They may be hiding, or too hurt to answer.
        if (MoshRuntime.store.activeHelp.value.containsKey(peer)) { publish(); return }
        // They're finding me and I'm staying put: opening Find on them (from "Staying put") mustn't ask them back.
        if (book.isFindingMe(peer)) { publish(); return }
        val running = book.mine(peer)?.takeIf { it.state != FindSessionBook.Mine.NOT_NOW } != null
        book.startMine(peer)
        if (!running) MoshRuntime.appContextOrNull()?.let { notifySeeking(it, peer) }
        publish(); pace()
        sendDue()
        ensureLoop()
    }

    /** "Ring again" on the Finding page: a new search, so their phone alerts again. False when not offered yet. */
    @Synchronized fun ringAgain(peer: String): Boolean {
        if (!MoshRuntime.isInitialised || MoshRuntime.friends.status(peer) != FriendStatus.FRIEND) return false
        if (MoshRuntime.store.activeHelp.value.containsKey(peer)) return false
        book.ringAgain(peer) ?: return false
        com.bitchat.android.mosh.monitor.Counters.shared.inc("find_ring_again")
        // After "not now" the "Finding Jo" notification was gone: it is a running search again.
        MoshRuntime.appContextOrNull()?.let { notifySeeking(it, peer) }
        publish(); pace()
        sendDue()
        ensureLoop()
        return true
    }

    /** Found (I tapped "Found Jo"), Stop on "Finding Jo", or the search ran out. Tells them they can move again. */
    @Synchronized fun endSeeking(peer: String, found: Boolean, savedId: String? = null) {
        MoshRuntime.appContextOrNull()?.let { NotificationManagerCompat.from(it).cancel(seekId(peer)) }
        val id = book.endMine(peer)?.sessionId ?: savedId ?: return
        MoshRuntime.sender.send(FindSession(id, if (found) FindSession.FOUND else FindSession.STOP, System.currentTimeMillis()), peer)
        publish()
        pace()
    }

    /** Every second while I'm finding someone: resend the ask when due, end searches that ran out. Called under the lock. */
    private fun ensureLoop() {
        if (loop != null) return
        loop = scope.launch {
            while (isActive) {
                delay(1_000)
                // The check and the clearing happen under the same lock as ensureLoop, so a new search can't be missed.
                val more = synchronized(this@MoshFindSession) {
                    runCatching { step() }.onFailure { MoshMonitor.failed("session_resend_failed", it) }
                    book.finding().isNotEmpty().also { if (!it) loop = null }
                }
                if (!more) break
            }
        }
    }

    private fun step() {
        book.expired().forEach { (peer, m) ->
            MoshRuntime.appContextOrNull()?.let { NotificationManagerCompat.from(it).cancel(seekId(peer)) }
            if (m.state != FindSessionBook.Mine.NOT_NOW) MoshRuntime.sender.send(FindSession(m.sessionId, FindSession.STOP, System.currentTimeMillis()), peer)
            publish(); pace()
        }
        sendDue()
    }

    private fun sendDue() {
        for (d in book.due()) {
            // Not friends any more (removed, or they removed me): end it quietly.
            if (MoshRuntime.friends.status(d.peer) != FriendStatus.FRIEND) {
                book.endMine(d.peer); MoshRuntime.appContextOrNull()?.let { NotificationManagerCompat.from(it).cancel(seekId(d.peer)) }
                publish(); continue
            }
            if (dropStartsForTest > 0) { dropStartsForTest--; continue }
            MoshRuntime.sender.send(d.session, d.peer, meshOnly = !d.withInternet)
        }
    }

    // As the friend being found.

    @Synchronized
    fun onReceived(context: Context, from: String, s: FindSession) {
        if (MoshRuntime.friends.status(from) != FriendStatus.FRIEND) return
        when (s.kind) {
            FindSession.START -> when (book.onAsk(from, s)) {
                // One alert per search; every copy (also a repeat) says "got it", so their phone stops resending.
                FindSessionBook.Ask.ALERT -> { notifyAsk(context, from); received(from, s); calmLater(context, from, s.sessionId) }
                FindSessionBook.Ask.REPEAT -> received(from, s)
                FindSessionBook.Ask.IGNORE -> {}
            }
            FindSession.ACCEPTED, FindSession.NOT_NOW, FindSession.RECEIVED -> { book.onAnswer(from, s); afterAnswer(context, from) }
            FindSession.FOUND, FindSession.STOP -> {
                // A stop from the friend I'm finding (they stopped staying put).
                book.onAnswer(from, s); afterAnswer(context, from)
                // A stop only hides the ask of its own search (a late stop for an older one must not hide a newer one).
                // None on record: the app restarted since, and what is showing can only be this one or an ended one.
                if (book.isAsk(from, s.sessionId) || book.pendingAsk(from) == null) NotificationManagerCompat.from(context).cancel(askId(from))
                if (book.onEnd(from, s.sessionId)) { NotificationManagerCompat.from(context).cancel(stayId(from)); pace() }
            }
        }
    }

    private fun received(from: String, s: FindSession) =
        MoshRuntime.sender.send(FindSession(s.sessionId, FindSession.RECEIVED, System.currentTimeMillis()), from)

    /** Their answer is shown on the Finding page; "not now" ends my search for them (no more "Finding Jo"). */
    private fun afterAnswer(context: Context, from: String) {
        if (book.mine(from)?.state == FindSessionBook.Mine.NOT_NOW) { NotificationManagerCompat.from(context).cancel(seekId(from)); pace() }
        publish()
    }

    /** "Stay here": my location goes to them every few seconds until found, stop, or 15 minutes. */
    @Synchronized
    fun accept(context: Context, from: String, sessionId: String? = null): Boolean {
        NotificationManagerCompat.from(context).cancel(askId(from))
        // Removed or blocked since they asked: my location goes nowhere.
        if (MoshRuntime.friends.status(from) != FriendStatus.FRIEND) { book.forget(from); return false }
        sessionId?.let { book.restoreAsk(from, it) }
        val s = book.accept(from) ?: return book.isFindingMe(from)
        MoshRuntime.sender.send(FindSession(s.sessionId, FindSession.ACCEPTED, System.currentTimeMillis()), from)
        MoshRuntime.myLocation.value?.let { MoshRuntime.sender.send(it, from, search = true) }
        notifyStaying(context, from)
        pace()
        return true
    }

    /** The ringing screen opened from its notification after a restart: know the ask again ([FindSessionBook.restoreAsk]). */
    fun restoreAsk(from: String, sessionId: String) { if (MoshRuntime.friends.status(from) == FriendStatus.FRIEND) book.restoreAsk(from, sessionId) }

    /** [peer] was removed or blocked: both searches end and their notifications go. */
    @Synchronized
    fun forget(context: Context, peer: String) {
        stopStaying(context, peer); endSeeking(peer, found = false)
        NotificationManagerCompat.from(context).cancel(askId(peer))
        book.forget(peer); publish(); pace()
    }

    @Synchronized
    fun decline(context: Context, from: String, sessionId: String? = null) {
        NotificationManagerCompat.from(context).cancel(askId(from))
        sessionId?.let { book.restoreAsk(from, it) }
        val id = book.decline(from)?.sessionId ?: return
        MoshRuntime.sender.send(FindSession(id, FindSession.NOT_NOW, System.currentTimeMillis()), from)
    }

    /** "Stop" on "Staying put for Jo". */
    @Synchronized
    fun stopStaying(context: Context, from: String, sessionId: String? = null) {
        NotificationManagerCompat.from(context).cancel(stayId(from))
        val id = book.stopStaying(from)?.sessionId ?: sessionId ?: return
        MoshRuntime.sender.send(FindSession(id, FindSession.STOP, System.currentTimeMillis()), from)
        pace()
    }

    /** [from]'s ask still waiting for my answer, for the ringing screen. */
    fun pendingAsk(from: String): String? = book.pendingAsk(from)

    /** Whether "Tell Jo I'm coming" makes sense: not while they need help, nor while they are coming to me. */
    fun canTell(peer: String): Boolean = MoshRuntime.isInitialised && MoshRuntime.friends.status(peer) == FriendStatus.FRIEND &&
        !MoshRuntime.store.activeHelp.value.containsKey(peer) && !book.isFindingMe(peer)

    /** I'm staying put for [from] right now. */
    fun isFindingMe(from: String): Boolean = book.isFindingMe(from)

    /** Friends I'm finding right now (1.7.7: my fixes go to them too, for their lit-up screen). */
    fun finding(): List<String> = book.finding()

    /** Friends finding me right now (each fix goes to them straight away). */
    fun seekers(): List<String> = book.seekers().filter { MoshRuntime.friends.status(it) == FriendStatus.FRIEND }

    /** Every minute: a search that ran out clears its notification and slows location down again. */
    @Synchronized
    fun tick(context: Context) {
        if (book.beingFoundUntil() == 0L) NotificationManagerCompat.from(context).cancelStaying()
        pace()
    }

    private fun NotificationManagerCompat.cancelStaying() = activeNotifications.filter { it.id and 0xFFFFF000.toInt() == STAY_BASE }.forEach { cancel(it.id) }

    // Fast fixes only while I stay put for someone. As the seeker, Find on screen already asks for them
    // (LocationSharer.findOpen); a search running with Find closed uses the normal rate (1.8, battery).
    private fun pace() = LocationSharer.beFoundUntil(book.beingFoundUntil())

    private fun publish() { _mine.value = MoshRuntime.friends.friends().mapNotNull { f -> book.mine(f.peerID)?.let { f.peerID to it } }.toMap() }

    private fun ensureChannel(context: Context): String {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return CHANNEL_ID
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Friends coming to find you", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "A friend opened Find on you and asks you to stay where you are"
            })
        }
        return CHANNEL_ID
    }

    /** [sessionId] travels in the button, so the answer still goes out if the app restarted in between (1.8.1). */
    private fun action(context: Context, from: String, what: String, code: Int, sessionId: String? = null) = PendingIntent.getBroadcast(context, code,
        Intent(context, FindSessionReceiver::class.java).setAction(what).putExtra(EXTRA_FROM, from).putExtra(EXTRA_SESSION, sessionId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun openFind(context: Context, from: String, code: Int) = PendingIntent.getActivity(context, code,
        Intent(context, MainActivity::class.java).putExtra(HelpNotifier.EXTRA_OPEN_FIND, from)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /**
     * 1.7.7: rings like a call (user: "give them a ringing that a friend is looking for you"), full screen with
     * Stay here / Not now. Same rules as a light-up ask: rings off, or this friend silenced, gives a quiet one.
     */
    /**
     * 1.8: the ask stays until their stop, 15 minutes, or my answer/swipe. A loud one rings for 2 minutes
     * ([RingBook.FRESH_MS], as before), then stays as a quiet notification.
     */
    private fun calmLater(context: Context, from: String, sessionId: String) {
        scope.launch {
            delay(RingBook.FRESH_MS)
            synchronized(this@MoshFindSession) {
                val showing = runCatching { NotificationManagerCompat.from(context).activeNotifications.any { it.id == askId(from) } }.getOrDefault(false)
                if (showing && book.pendingAsk(from) == sessionId) notifyAsk(context, from, calm = true)
            }
        }
    }

    private fun notifyAsk(context: Context, from: String, calm: Boolean = false) {
        val copy = NoteCopy.coming(nameOf(from))
        val id = askId(from)
        // My own Alert is on (a friend's older MoshGrid still asks): show it, don't ring.
        val loud = !calm && MoshRuntime.help.activeAlertId == null && !book.askQuietly(from) && MoshRuntime.prefs.letFriendsRing && !MoshRings.isSilenced(from)
        val n = NotificationCompat.Builder(context, if (loud) ensureCallChannel(context) else ensureChannel(context))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(copy.title)
            .setContentText(copy.text)
            .setPriority(if (loud) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
            .setCategory(if (loud) NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_MESSAGE)
            .setContentIntent(if (loud) TakeOver.pending(context, TakeOver.KIND_SEEK, from, id, book.pendingAsk(from)) else openFind(context, from, id))
            .setAutoCancel(true)
            .setOnlyAlertOnce(calm)
            .setSilent(MoshRuntime.help.activeAlertId != null)
            .setTimeoutAfter((book.askUntil(from) - System.currentTimeMillis()).coerceAtLeast(1L))
            // Board Shade: one "Answer", which opens the ask's page (InComing) with Stay here / Not now on it.
            .addAction(NotificationCompat.Action(0, "Answer", TakeOver.pending(context, TakeOver.KIND_SEEK, from, id, book.pendingAsk(from))))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(NotificationCompat.Builder(context, if (loud) CALL_CHANNEL_ID else CHANNEL_ID).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(copy.publicTitle).build())
            // Its own group per friend: Android 15+ bundles ungrouped ones and then doesn't take the screen (TakeOver).
            .setGroup(TakeOver.GROUP_SEEK + from)
            .apply { if (loud) setFullScreenIntent(TakeOver.pending(context, TakeOver.KIND_SEEK, from, id, book.pendingAsk(from)), true) }
            .build()
        if (loud) n.flags = n.flags or android.app.Notification.FLAG_INSISTENT
        try { NotificationManagerCompat.from(context).notify(id, n) } catch (_: SecurityException) { MoshMonitor.event(context, "session_notify_blocked"); return }
        if (loud) TakeOver.maybeOpen(context, TakeOver.KIND_SEEK, from)
    }

    /** 1.8: "Finding Jo" while my search runs, also with the Finding page closed. Stop ends it; tapping opens Find on Jo. */
    private fun notifySeeking(context: Context, peer: String) {
        val copy = NoteCopy.finding(nameOf(peer))
        val id = seekId(peer)
        val n = NotificationCompat.Builder(context, ensureFindingChannel(context))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(copy.title)
            .setContentText(copy.text)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openFind(context, peer, id))
            .setTimeoutAfter(FindSessionBook.MAX_MS)
            .addAction(NotificationCompat.Action(0, "Stop", action(context, peer, ACTION_STOP_SEEKING, id + 1, book.mine(peer)?.sessionId)))
            .setGroup(GROUP_FINDING)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(NotificationCompat.Builder(context, FINDING_CHANNEL_ID).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(copy.publicTitle).build())
            .build()
        try { NotificationManagerCompat.from(context).notify(id, n) } catch (_: SecurityException) { MoshMonitor.event(context, "session_notify_blocked") }
    }

    /** Stop on "Finding Jo". Clears the notification even when the search is already gone (app restarted). */
    fun stopSeeking(context: Context, peer: String, sessionId: String? = null) {
        NotificationManagerCompat.from(context).cancel(seekId(peer))
        endSeeking(peer, found = false, savedId = sessionId)
    }

    private fun ensureFindingChannel(context: Context): String {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return FINDING_CHANNEL_ID
        if (nm.getNotificationChannel(FINDING_CHANNEL_ID) == null) {
            nm.createNotificationChannel(NotificationChannel(FINDING_CHANNEL_ID, "Your searches", NotificationManager.IMPORTANCE_LOW).apply {
                description = "While you're finding a friend, with Stop"
            })
        }
        return FINDING_CHANNEL_ID
    }

    /** Ringtone channel, like Ring's and the light-up ask's; bypasses Do Not Disturb only with that access. */
    private fun ensureCallChannel(context: Context): String {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return CALL_CHANNEL_ID
        if (nm.getNotificationChannel(CALL_CHANNEL_ID) == null) {
            nm.createNotificationChannel(NotificationChannel(CALL_CHANNEL_ID, "Friends coming to find you (rings)", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Rings like a call when a friend opens Find on you and asks you to stay where you are"
                setBypassDnd(true)
                enableVibration(true)
                setSound(android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE),
                    android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build())
            })
        }
        return CALL_CHANNEL_ID
    }

    private fun notifyStaying(context: Context, from: String) {
        val copy = NoteCopy.staying(nameOf(from))
        val id = stayId(from)
        val n = NotificationCompat.Builder(context, ensureChannel(context))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(copy.title)
            .setContentText(copy.text)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openFind(context, from, id))
            .setTimeoutAfter(FindSessionBook.MAX_MS)
            .addAction(NotificationCompat.Action(0, "Stop", action(context, from, ACTION_STOP, id + 1, book.staying(from))))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(NotificationCompat.Builder(context, CHANNEL_ID).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(copy.publicTitle).build())
            .build()
        try { NotificationManagerCompat.from(context).notify(id, n) } catch (_: SecurityException) { MoshMonitor.event(context, "session_notify_blocked") }
    }

    private fun nameOf(peer: String) = runCatching { MoshRuntime.friends.displayName(peer) }.getOrNull() ?: "A friend"
    private fun askId(peer: String) = ASK_BASE + (peer.hashCode() and 0xFFE)
    private fun stayId(peer: String) = STAY_BASE + (peer.hashCode() and 0xFFE)
    private fun seekId(peer: String) = SEEK_BASE + (peer.hashCode() and 0xFFE)

    /** Panic wipe: forget every search without telling anyone (MoshRuntime.wipe cancels the notifications). */
    @Synchronized fun wipe() {
        loop?.cancel(); loop = null
        book.clear()
        publish(); pace()
    }

    /** Debug/test only. */
    @Synchronized internal fun answerForTest(context: Context, from: String, stay: Boolean) { if (stay) accept(context, from) else decline(context, from) }
    internal fun beingFoundUntilForTest(): Long = book.beingFoundUntil()

    const val EXTRA_FROM = "moshgrid_session_from"
    const val EXTRA_SESSION = "moshgrid_session_id"
    const val ACTION_STAY = "com.moshgrid.session.STAY"
    const val ACTION_NOT_NOW = "com.moshgrid.session.NOT_NOW"
    const val ACTION_STOP = "com.moshgrid.session.STOP"
    const val ACTION_STOP_SEEKING = "com.moshgrid.session.STOP_SEEKING"
    private const val FINDING_CHANNEL_ID = "mosh_finding"
    private const val GROUP_FINDING = "moshgrid.finding"
    private const val CHANNEL_ID = "mosh_find_session"
    private const val CALL_CHANNEL_ID = "mosh_find_session_call"
    private const val ASK_BASE = 0x5E5000
    private const val STAY_BASE = 0x5E6000
    private const val SEEK_BASE = 0x5E7000
}

/** The buttons on the search notifications. Not exported: only MoshGrid's own notifications can call it. */
class FindSessionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val from = intent.getStringExtra(MoshFindSession.EXTRA_FROM) ?: return
        if (TurnOff.isOff(context)) return  // turned off: no Find answers go out (Turn off cleared these)
        val session = intent.getStringExtra(MoshFindSession.EXTRA_SESSION)
        when (intent.action) {
            MoshFindSession.ACTION_STAY -> if (!MoshFindSession.accept(context, from, session))
                android.widget.Toast.makeText(context, "That search has ended.", android.widget.Toast.LENGTH_LONG).show()
            MoshFindSession.ACTION_NOT_NOW -> MoshFindSession.decline(context, from, session)
            MoshFindSession.ACTION_STOP -> MoshFindSession.stopStaying(context, from, session)
            MoshFindSession.ACTION_STOP_SEEKING -> MoshFindSession.stopSeeking(context, from, session)
        }
    }
}
