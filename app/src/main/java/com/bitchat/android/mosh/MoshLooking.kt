package com.bitchat.android.mosh

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 1.9 Phase 8: Looking for a friend, on the phone. The rule is [LookingFor]; this keeps its state in [MoshPrefs.lookingFor]
 * (so it outlives closing the app, a service restart and a reboot) and runs it from the foreground service: on every
 * change of what friends sent ([FriendStateStore.lastHeardMs]), of the phones connected over Bluetooth, and every minute.
 * It adds no scanning of its own and doesn't turn on At a gig: it only watches what the mesh already hears.
 * A find rings like a call (8.4); a ring nobody answered leaves "Jo is back" in the shade (8.5).
 */
object MoshLooking {
    /** Debug-only hook `quiet_ms` shortens the quiet rule for the E2E run. */
    @Volatile internal var quietMs: Long = LookingFor.QUIET_MS

    /** Keyed by noise key. */
    private val _entries = MutableStateFlow<Map<String, LookingFor.Entry>>(emptyMap())
    val entries: StateFlow<Map<String, LookingFor.Entry>> = _entries.asStateFlow()
    @Volatile private var loaded = false

    /** A find that is ringing now: by peer ID. */
    data class Found(val peerID: String, val route: LookingFor.Route, val away: String?, val atMs: Long)
    private val _ringing = MutableStateFlow<Map<String, Found>>(emptyMap())
    val ringing: StateFlow<Map<String, Found>> = _ringing.asStateFlow()

    /** Phones connected over Bluetooth now, and when each connected (a connection is a find only if it came after the start). */
    private var connected: Set<String> = emptySet()
    private val connectedAt = HashMap<String, Long>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Synchronized private fun load() {
        if (loaded || !MoshRuntime.isInitialised) return
        _entries.value = LookingFor.decode(MoshRuntime.prefs.lookingFor)
        loaded = true
    }

    @Synchronized private fun save(m: Map<String, LookingFor.Entry>) {
        if (m == _entries.value) return
        _entries.value = m
        if (MoshRuntime.isInitialised) MoshRuntime.prefs.lookingFor = LookingFor.encode(m)
    }

    private fun mutual(): List<Friend> = MoshRuntime.mutualFriends()

    fun isLooking(peerID: String): Boolean {
        load()
        val key = mutual().firstOrNull { it.peerID == peerID }?.noiseKeyHex ?: return false
        return key in _entries.value
    }

    /** Names of the friends looked for, for the service notification ("Looking for Jo"). */
    fun names(): List<String> {
        load()
        val keys = _entries.value.keys
        return mutual().filter { it.noiseKeyHex in keys }.map { it.displayName }
    }

    /** Ring me when Jo is found. False when they aren't a mutual friend. */
    @Synchronized fun start(context: Context, peerID: String): Boolean {
        load()
        val friends = mutual()
        val key = friends.firstOrNull { it.peerID == peerID }?.noiseKeyHex ?: return false
        save(LookingFor.start(_entries.value, key, System.currentTimeMillis(), friends.map { it.noiseKeyHex }.toSet()))
        MoshMonitor.event(context, "looking_started")
        return key in _entries.value
    }

    @Synchronized fun stop(context: Context, peerID: String) {
        load()
        val key = MoshRuntime.friendFor(peerID)?.noiseKeyHex ?: mutual().firstOrNull { it.peerID == peerID }?.noiseKeyHex
        if (key != null) save(LookingFor.stop(_entries.value, key))
        stopRinging(context, peerID)
        NotificationManagerCompat.from(context).cancel(notificationId(peerID))
        NotificationManagerCompat.from(context).cancel(backId(peerID))
    }

    /** Which phones are connected over Bluetooth now ([com.bitchat.android.services.AppStateStore.peers]). */
    @Synchronized fun notePeers(ids: Collection<String>, nowMs: Long = System.currentTimeMillis()) {
        val now = ids.toSet()
        (now - connected).forEach { connectedAt[it] = nowMs }
        connected = now
    }

    /** Runs the rule for everyone looked for; rings for each one found. */
    fun check(context: Context) {
        if (!MoshRuntime.isInitialised) return
        val rings = ArrayList<Pair<Friend, LookingFor.Route>>()
        synchronized(this) {
            load()
            if (_entries.value.isEmpty()) return
            val friends = mutual().associateBy { it.noiseKeyHex }
            val now = System.currentTimeMillis()
            val heard = MoshRuntime.store.lastHeardMs.value
            val next = LookingFor.prune(_entries.value, friends.keys).mapValues { (key, e) ->
                val f = friends.getValue(key)
                val step = LookingFor.step(e, LookingFor.Seen(heard[f.peerID], connectedAt[f.peerID], f.peerID in connected), now, quietMs)
                step.ring?.let { rings += f to it }
                step.entry
            }
            save(next)
        }
        rings.forEach { (f, route) -> ring(context, f, route) }
    }

    /** From the foreground service: watch what comes in and who connects, for as long as the service runs. */
    fun watch(serviceScope: CoroutineScope, context: Context): Job = serviceScope.launch(Dispatchers.Default) {
        val app = context.applicationContext
        launch {
            com.bitchat.android.services.AppStateStore.peers.collect { ids -> notePeers(ids); runCatching { check(app) } }
        }
        launch {
            if (MoshRuntime.isInitialised) MoshRuntime.store.lastHeardMs.collect { runCatching { check(app) } }
        }
    }

    /** How far they are now, from their newest place; null when either place is unknown or old. */
    private fun awayOf(peerID: String): String? {
        val me = MoshRuntime.myLocation.value ?: return null
        val them = MoshRuntime.store.locations.value[peerID]?.takeIf { System.currentTimeMillis() - it.takenAtMs < STALE_LOCATION_MS } ?: return null
        return distanceWords(distanceM(me.lat, me.lon, them.lat, them.lon))
    }

    /** 8.4: rings like a call (the ring channel, full screen, 30 s), also on silent when Ring on silent is allowed. */
    private fun ring(context: Context, f: Friend, route: LookingFor.Route) {
        val app = context.applicationContext
        val found = Found(f.peerID, route, awayOf(f.peerID), System.currentTimeMillis())
        _ringing.value = _ringing.value + (f.peerID to found)
        MoshMonitor.event(app, "looking_found_" + route.name.lowercase())
        // My own Help is on: the notification only, no sound and no full screen (as rings).
        val loud = MoshRuntime.help.activeAlertId == null
        val id = notificationId(f.peerID)
        val copy = FoundCopy.note(f.displayName, route, found.away)
        val page = TakeOver.pending(app, TakeOver.KIND_FOUND, f.peerID, id)
        val n = NotificationCompat.Builder(app, MoshRings.ringChannel(app))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(copy.title)
            .setContentText(copy.text)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setGroup(TakeOver.GROUP_FOUND + f.peerID)
            .setContentIntent(page)
            .setAutoCancel(true)
            .setSilent(!loud)
            .setTimeoutAfter(RingBook.RING_MS)
            .addAction(0, "Show me the way", openFind(app, f.peerID, id))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(NotificationCompat.Builder(app, MoshRings.ringChannel(app)).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(copy.publicTitle).setContentText(copy.publicText).setCategory(NotificationCompat.CATEGORY_CALL).build())
            .apply { if (loud) setFullScreenIntent(page, true) }
            .build()
        if (loud) n.flags = n.flags or android.app.Notification.FLAG_INSISTENT
        val nm = NotificationManagerCompat.from(app)
        nm.cancel(id)
        nm.cancel(backId(f.peerID))
        MoshNearby.cancelNote(app, f.peerID)
        try { nm.notify(id, n) } catch (_: SecurityException) { MoshMonitor.event(app, "looking_notify_blocked"); return }
        if (loud) TakeOver.maybeOpen(app, TakeOver.KIND_FOUND, f.peerID)
        // 8.5: a ring nobody answered leaves a quiet "Jo is back" in the shade.
        scope.launch {
            delay(RingBook.RING_MS)
            if (_ringing.value[f.peerID]?.atMs == found.atMs) {
                _ringing.value = _ringing.value - f.peerID
                if (answered.remove(found.atMs) == null) back(app, f, found)
            }
        }
    }

    /** Rings answered with Show me the way (by when they rang): the page stays while the phone unlocks, nothing stays in the shade. */
    private val answered = java.util.concurrent.ConcurrentHashMap<Long, Boolean>()

    /** "Show me the way": the sound stops; the page stays until MoshGrid opens on them. */
    fun answer(context: Context, peerID: String) {
        val f = _ringing.value[peerID] ?: return
        answered[f.atMs] = true
        NotificationManagerCompat.from(context).cancel(notificationId(peerID))
    }

    /** "Stop ringing" on the found page: the ring is over, nothing stays in the shade. */
    fun stopRinging(context: Context, peerID: String) {
        val f = _ringing.value[peerID] ?: return
        answered.remove(f.atMs)
        _ringing.value = _ringing.value - peerID
        NotificationManagerCompat.from(context).cancel(notificationId(peerID))
    }

    /** 8.5 (board NearbyShade): "Jo is back · Heard again, 210 m away · Find Jo". Quiet; one per find. */
    private fun back(app: Context, f: Friend, found: Found) {
        runCatching {
            val nm = app.getSystemService(NotificationManager::class.java)
            if (nm?.getNotificationChannel(BACK_CHANNEL_ID) == null) nm?.createNotificationChannel(
                NotificationChannel(BACK_CHANNEL_ID, "Friends found again", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "A friend you were looking for was heard again"; setSound(null, null)
                })
            val copy = NoteCopy.back(f.displayName, found.away)
            val open = openFind(app, f.peerID, backId(f.peerID))
            val n = NotificationCompat.Builder(app, BACK_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(copy.title).setContentText(copy.text)
                .setContentIntent(open).setAutoCancel(true).setSilent(true)
                .addAction(0, NoteCopy.named(f.displayName, 20) { "Find $it" }, open)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(NotificationCompat.Builder(app, BACK_CHANNEL_ID).setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(copy.publicTitle).build())
                .build()
            NotificationManagerCompat.from(app).notify(backId(f.peerID), n)
            // One note per friend: "Jo is back" replaces "Jo is nearby".
            MoshNearby.cancelNote(app, f.peerID)
        }.onFailure { MoshMonitor.failed("notify_failed", it) }
    }

    /** Opened from the found ring's "Show me the way": that answers it. */
    fun onOpenedFromNotification(context: Context, intent: Intent?) {
        intent?.getStringExtra(EXTRA_FOUND)?.let { answer(context, it) }
    }

    private fun openFind(app: Context, peerID: String, id: Int): PendingIntent = PendingIntent.getActivity(app, id,
        Intent(app, MainActivity::class.java).putExtra(HelpNotifier.EXTRA_OPEN_FIND, peerID).putExtra(EXTRA_FOUND, peerID)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    internal fun notificationId(peerID: String) = NOTIFICATION_BASE + (peerID.hashCode() and 0xFFF)
    /** "Jo is back" has its own id: the ring's timeout must not take it away. */
    internal fun backId(peerID: String) = BACK_BASE + (peerID.hashCode() and 0xFFF)

    /** Erase everything and the panic wipe ([MoshRuntime.wipe] clears the saved key and every notification). */
    @Synchronized fun wipe(prefs: MoshPrefs? = null) {
        _entries.value = emptyMap(); _ringing.value = emptyMap(); answered.clear(); loaded = false
        connected = emptySet(); connectedAt.clear(); quietMs = LookingFor.QUIET_MS
        // A check that ran during the wipe may have saved again after prefs.clear(): clear the key once more.
        prefs?.lookingFor = emptySet()
    }

    private const val NOTIFICATION_BASE = 0x4C4F0000
    private const val BACK_BASE = 0x4C420000
    private const val EXTRA_FOUND = "moshgrid_found_answer"
    private const val BACK_CHANNEL_ID = "mosh_found_again"
}
