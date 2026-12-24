package com.bitchat.android.mosh

import android.content.Context
import com.bitchat.android.identity.SecureIdentityStateManager
import com.bitchat.android.nostr.NostrTransport
import com.bitchat.android.service.MeshServiceHolder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** App-wide MoshGrid wiring: friends, state, sending and receiving. Initialised once from the Application. */
object MoshRuntime {
    @Volatile private var appContext: Context? = null
    fun appContextOrNull(): Context? = appContext

    lateinit var friends: FriendRegistry
        private set
    /** Heals one-way friendships from proof (see FriendHeal). */
    @Volatile var friendHeal: FriendHeal? = null
    lateinit var prefs: MoshPrefs
    /** One-time numbers my friend QR codes showed (1.6: adding by QR over the internet). */
    lateinit var qrNonces: QrNonceBook
        private set
    lateinit var sender: MoshSender
        private set
    /** My sent broadcasts (text and message IDs): encrypted at rest with Help. */
    lateinit var broadcasts: BroadcastBook
        private set
    val store: FriendStateStore get() = FriendStateStore.shared

    private val _myLocation = MutableStateFlow<LocationUpdate?>(null)
    /** This phone's latest fix, for the Find screen and Help. Never stored or logged. */
    val myLocation: StateFlow<LocationUpdate?> = _myLocation.asStateFlow()

    /** Listeners for incoming payloads (Help notifications). */
    @Volatile var onReceived: ((Context, String, MoshPayload) -> Unit)? = null

    val isInitialised: Boolean get() = appContext != null

    @Synchronized
    fun init(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        prefs = MoshPrefs.of(app)
        val nonceStore = app.getSharedPreferences("moshgrid_qr_nonces", Context.MODE_PRIVATE)
        qrNonces = QrNonceBook(System::currentTimeMillis,
            HashMap(nonceStore.all.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }.toMap())) { m ->
            nonceStore.edit().clear().apply { m.forEach { (k, v) -> putLong(k, v) } }.apply()
        }
        com.bitchat.android.services.VerificationService.onQrNonceIssued = { qrNonces.remember(it) }
        // Help and friends' last locations are sensitive: encrypted at rest. Falls back to private
        // plain storage only if the Android Keystore is broken on this phone (Help must still work).
        val helpPrefs = secureHelpPrefs(app)
        FriendStateStore.sharedPersistence = PrefsReceivedHelp(helpPrefs)
        FriendStateStore.sharedSnapshot = PrefsFriendSnapshot(helpPrefs)
        helpOutbox = PrefsHelpOutbox(helpPrefs)
        broadcasts = BroadcastBook(helpPrefs, System::currentTimeMillis)
        // Opened on first use and never fatal: if the phone's key store fails, friends read as unverified
        // for now instead of start-up stopping here with everything below unset (1.7.11).
        // Only a success is kept: after a failure the next read tries again.
        var opened: SecureIdentityStateManager? = null
        fun identity() = opened ?: runCatching { SecureIdentityStateManager(app) }.onFailure { MoshMonitor.failed("identity_open_failed", it) }.getOrNull()?.also { opened = it }
        friends = DefaultFriendRegistry.fromApp { runCatching { identity()?.getVerifiedFingerprints() }.getOrNull() ?: emptySet() }
        sender = MoshSender(
            clock = System::currentTimeMillis,
            sendMesh = { p, to -> prefs.bluetooth && MeshServiceHolder.getUnifiedOrCreate(app).sendMoshPayload(p, to) },
            sendNostr = { p, to ->
                val key = friends.friends().firstOrNull { it.peerID == to }?.noiseKeyHex ?: to
                NostrTransport.getInstance(app).sendMoshPayload(p, key)
            },
            internetAllowed = { nostrAllowed(prefs) },
            lastMeshSeenMs = { to ->
                MeshServiceHolder.getUnifiedOrCreate(app).getPeerInfo(to)?.takeIf { it.isConnected }?.lastSeen
            },
            internetOnline = { com.bitchat.android.nostr.NostrRelayManager.getInstance(app).isConnected.value },
        )
        // From here every step stands alone (1.7.11): one that fails is noted for the crash screen and the rest
        // still run. Before, the first failure skipped everything after it, and screens then read what was never set.
        step(app, "network") { MoshNetworkGate.apply(app, prefs) }
        MoshInbox.friends = friends
        MoshInbox.blocked = { peer -> MoshGroups.memberByPeer(peer)?.let { com.bitchat.android.services.BlockList.isBlocked(app, it.noiseKeyHex) } == true }
        step(app, "groups") { MoshGroups.init(app, helpPrefs) }
        step(app, "alerts") { AlertProof.init(helpPrefs) }
        step(app, "photos") { ProfilePhotos.init(helpPrefs) }
        step(app, "invites") { MoshInvites.init(helpPrefs); MoshInvites.watchPending(app, helpPrefs) }
        val heal = FriendHeal(object : FriendHeal.Store {
            override fun removedAt(key: String): Long? = helpPrefs.getLong("mosh_removed_me_$key", -1L).takeIf { it >= 0 }
            override fun setRemovedAt(key: String, atMs: Long) { helpPrefs.edit().putLong("mosh_removed_me_$key", atMs).apply() }
            override fun clear() {
                val e = helpPrefs.edit()
                helpPrefs.all.keys.filter { it.startsWith("mosh_removed_me_") }.forEach { e.remove(it) }
                e.apply()
            }
        }, System::currentTimeMillis)
        friendHeal = heal
        MoshInbox.fromWaiting = { from, type, madeAt ->
            val f = friends.friends().firstOrNull { it.peerID == from }
            if (f != null && heal.shouldHeal(f.noiseKeyHex, f.status, proven = true, type = type, madeAtMs = madeAt)) {
                val key = com.bitchat.android.services.ContactIdentityResolver.bytesFromHex(f.noiseKeyHex)
                if (key != null) {
                    com.bitchat.android.favorites.FavoritesPersistenceService.shared.updatePeerFavoritedUs(key, true)
                    MoshInvites.notify(app, NoteCopy.accepted(f.displayName), newFriendNoiseKeyHex = f.noiseKeyHex)
                    MoshMonitor.event(app, "friend_healed")
                }
            }
        }
        MoshGroups.transport = { p, peer, member, allowNet ->
            val encoded = MoshCodec.encode(p)
            val mesh = prefs.bluetooth && MeshServiceHolder.getUnifiedOrCreate(app).sendMoshPayload(encoded, peer)
            // Messages and rosters also go over the internet (a Bluetooth send has no delivery proof);
            // receipts only when Bluetooth could not take them, to keep relay traffic down.
            val wantNet = allowNet && nostrAllowed(prefs) && (p !is GroupReceipt || !mesh)
            val net = wantNet && NostrTransport.getInstance(app).sendMoshPayload(encoded, member.noiseKeyHex, member.nostrPubHex.ifEmpty { null })
            mesh to net
        }
        MoshInbox.sink = { from, p ->
            if (p is GroupRoster || p is GroupMessage || p is GroupReceipt) MoshGroups.onReceived(app, from, p)
            else if (p is ProfilePhoto) ProfilePhotos.onReceived(from, p)
            else if (p is Ring) { if (!AlertProof.onReceived(app, from, p)) MoshRings.onReceived(app, from, p) }
            else if (p is FindFlash) MoshFlash.onReceived(app, from, p)
            else if (p is FindSession) MoshFindSession.onReceived(app, from, p)
            else {
                // The notifier acts on what the store decided: a replayed, late or cancelled alert never rings.
                if (p is HelpAlert) MoshRings.onHelpFrom(app, from)
                val metBefore = store.latestMeeting
                val change = store.apply(from, p)
                if (p is MeetingPoint) store.latestMeeting?.takeIf { it != metBefore }?.let { MeetingNotifier.onChange(app, from, it) }
                // A friend's Help or meet-up near me turns At a gig on at once, not at the next minute.
                if (p is MeetingPoint || p is HelpAlert || p is HelpCancel) AutoGigRunner.poke()
                HelpNotifier.onChange(app, from, change, store.activeHelp.value[from])
                if (p is HelpAlert && (change == HelpChange.NEW || change == HelpChange.UPDATED)) AlertProof.confirm(app, from, p)
                onReceived?.invoke(app, from, p)
            }
        }
    }

    /** One part of start-up: a failure is recorded (for the crash screen and, after a yes, a report) and start-up goes on. */
    private inline fun step(app: Context, name: String, block: () -> Unit) {
        try { block() } catch (e: Exception) {
            com.bitchat.android.mosh.monitor.CrashCatcher.noteStartup(app, com.bitchat.android.BuildConfig.VERSION_NAME, e)
            MoshMonitor.failed("init_${name}_failed", e)
        }
    }

    @Volatile private var helpOutbox: HelpOutboxPersistence? = null

    fun updateMyLocation(l: LocationUpdate) { _myLocation.value = l }

    /**
     * Friend's name for a mesh peer ID or a contact conversation ID ("contact_" + fingerprint).
     * MoshGrid announces no names in clear, so screens and notifications use this. Null if unknown.
     */
    fun friendNameFor(id: String): String? = friendFor(id)?.displayName?.takeIf { it.isNotBlank() }

    /** The friend behind a chat id: their peer id, or a contact conversation id carrying their fingerprint. */
    fun friendFor(id: String): Friend? {
        if (!isInitialised) return null
        val resolver = com.bitchat.android.services.ContactIdentityResolver
        val fingerprint = resolver.fingerprintFromContactConversationId(id)
        return friends.friends().firstOrNull { f ->
            f.peerID == id || (fingerprint != null &&
                resolver.bytesFromHex(f.noiseKeyHex)?.let { resolver.fingerprintHex(it) } == fingerprint)
        }
    }

    /** Help to friends. Position comes from the latest fix. */
    val help: HelpRepeater by lazy {
        HelpRepeater(
            clock = System::currentTimeMillis,
            position = { myLocation.value },
            send = { p -> sendToFriends(p) },
            persistence = helpOutbox,
            lateResend = quietResend,
        )
    }

    private val _lastStop = MutableStateFlow<com.bitchat.android.mosh.monitor.StopLog.Stop?>(null)
    /** The last time MoshGrid was stopped or frozen (kept on disk): drives "MoshGrid was off" in the bell. */
    val lastStop: StateFlow<com.bitchat.android.mosh.monitor.StopLog.Stop?> = _lastStop.asStateFlow()
    fun reportStop(n: com.bitchat.android.mosh.monitor.StopLog.Stop?) { _lastStop.value = n }
    /** The person saw "MoshGrid was off": it doesn't come back for this stop. */
    fun stopSeen() { _lastStop.value?.let { prefs.stopSeen = it.lastBeatMs }; _lastStop.value = null }

    /** Send to every friend; location skips friends the user paused. */
    /**
     * Friends who scanned us back. Someone we added who has not (or who removed us) gets nothing:
     * they would drop it anyway, and our location should not go to them.
     */
    fun mutualFriends(): List<Friend> =
        if (!isInitialised) emptyList() else friends.friends().filter { it.status == FriendStatus.FRIEND }

    fun sendToFriends(p: MoshPayload): Map<String, MoshRoute> {
        if (!isInitialised) return emptyMap()
        // A meeting point is usually where I am: friends I stopped sharing with don't get it either, and one set from a
        // group goes to that group only (R5), its End too.
        if (p is MeetingPoint) return MeetAudience.recipients(prefs.meetAudience, mutualFriends().map { it.peerID }, prefs.pausedFriends)
            .associateWith { sender.send(p, it) }
        val paused = if (p is LocationUpdate) prefs.pausedFriends else emptySet()
        return mutualFriends().filter { it.peerID !in paused }.associate { it.peerID to sender.send(p, it.peerID) }
    }

    private val _wipes = MutableStateFlow(0)
    /** Bumped by [wipe]; the UI restarts MoshGrid's first-run setup when it changes. */
    val wipes: StateFlow<Int> = _wipes.asStateFlow()

    /**
     * Panic wipe of everything MoshGrid keeps: own Help (after one last cancel), friends' Help and
     * locations, the meeting point, settings, socials links and people met, and diagnostics. Run before the identity is wiped.
     */
    fun wipe(context: Context) {
        val app = context.applicationContext
        if (isInitialised) {
            help.wipe()
            AlertProof.wipe()
            MoshGroups.wipe()
            MoshNearby.wipe()
            broadcasts.wipe()
            ProfilePhotos.wipe()
            MoshInvites.wipe()
            friendHeal?.wipe()
            MoshFlash.wipe()
            MoshFindSession.wipe()
            OfflineMaps.wipe(app)
            HelpNotifier.cancel(app, store.activeHelp.value.keys)
            // Every MoshGrid notification goes too ("is OK now", "is your friend now", requests): they show names.
            runCatching { androidx.core.app.NotificationManagerCompat.from(app).cancelAll() }
            store.wipe()
            // At a gig ends before the clear: a minute tick in between would write its day and budget back.
            runCatching { com.bitchat.android.mesh.PowerManager.endAtAGig(app, count = false) }
            prefs.clear()
            // After the clear: emptying what was heard wakes Looking for, which must not load the old key back.
            MoshLooking.wipe(prefs)
            MoshNetworkGate.apply(app, prefs)
        }
        _myLocation.value = null
        _lastStop.value = null
        MoshMonitor.wipe(app)
        MoshSocials.wipe(app)
        TurnOff.clear(app)
        runCatching { com.bitchat.android.mesh.PowerManager.endAtAGig(app, count = false) }
        _wipes.value += 1
    }

    /**
     * Remove a friend: they stop getting our location, Help and meeting points, and what we hold
     * about them is forgotten. Adding them again needs a new QR scan or invite link.
     */
    fun removeFriend(context: Context, friend: Friend) {
        if (!isInitialised) return
        // Removed or blocked: no Looking for them, no ring or "Jo is back" still to come.
        MoshLooking.stop(context.applicationContext, friend.peerID)
        val key = com.bitchat.android.services.ContactIdentityResolver.bytesFromHex(friend.noiseKeyHex) ?: return
        com.bitchat.android.favorites.FavoritesPersistenceService.initialize(context.applicationContext)
        com.bitchat.android.favorites.FavoritesPersistenceService.shared.updateFavoriteStatus(key, friend.displayName, false)
        // Also forget the in-person verification: adding them again needs a new QR scan.
        runCatching {
            val identity = SecureIdentityStateManager(context.applicationContext)
            identity.setVerifiedFingerprint(identity.generateFingerprint(key), false)
        }.onFailure { MoshMonitor.failed("unfriend_failed", it) }
        // Tell them (Bluetooth if connected, else internet), so their list stops showing us as a friend.
        runCatching { com.bitchat.android.services.MessageRouter.tryGetInstance()?.sendFavoriteNotification(friend.peerID, false) }
            .onFailure { MoshMonitor.failed("unfriend_failed", it) }
        prefs.setPaused(friend.peerID, false)
        HelpNotifier.cancel(context.applicationContext, listOf(friend.peerID))
        MoshFindSession.forget(context.applicationContext, friend.peerID)
        store.forget(friend.peerID)
        MoshInvites.onRemoved(friend.noiseKeyHex)
        ProfilePhotos.forget(friend.noiseKeyHex)
        MoshNearby.forget(context.applicationContext, friend)
    }

    /** Re-sends the latest meeting point over Bluetooth so friends who were away still get it. */
    val meeting: MeetingResender by lazy {
        MeetingResender(clock = System::currentTimeMillis, latest = { store.ownLatestMeeting }, resend = quietResend)
    }

    private val quietResend: QuietResend by lazy {
        QuietResend(
            friendIds = { mutualFriends().map { it.peerID } },
            send = { p, to, meshOnly ->
                if (p is MeetingPoint && (to in prefs.pausedFriends || !MeetAudience.allows(prefs.meetAudience, to))) MoshRoute.NONE
                else sender.send(p, to, meshOnly)
            },
        )
    }

    /** Our own meeting point: apply locally, then tell friends. */
    fun setMeetingPoint(p: MeetingPoint) {
        // Our change must win even if the current point's time came from a phone whose clock runs ahead.
        val after = store.latestMeeting?.setAtMs?.plus(1) ?: Long.MIN_VALUE
        val stamped = if (p.setAtMs < after) p.copy(setAtMs = after) else p
        store.setMeetingRecord(stamped, own = true)
        sendToFriends(stamped)
        AutoGigRunner.poke()
    }

    private fun secureHelpPrefs(app: Context): android.content.SharedPreferences = try {
        val key = androidx.security.crypto.MasterKey.Builder(app, androidx.security.crypto.MasterKey.DEFAULT_MASTER_KEY_ALIAS)
            .setKeyScheme(androidx.security.crypto.MasterKey.KeyScheme.AES256_GCM).build()
        androidx.security.crypto.EncryptedSharedPreferences.create(
            app, "moshgrid_secure", key,
            androidx.security.crypto.EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            androidx.security.crypto.EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        ).also {
            // Earlier test builds kept this in plain storage: remove it.
            app.getSharedPreferences("moshgrid_help", Context.MODE_PRIVATE).edit().clear().commit()
        }
    } catch (e: Exception) {
        MoshMonitor.event(app, "secure_prefs_failed")
        app.getSharedPreferences("moshgrid_help", Context.MODE_PRIVATE)
    }
}
