package com.bitchat.android.services

import android.content.Context
import android.util.Log
import com.bitchat.android.favorites.FavoriteControlMessage
import com.bitchat.android.mesh.MeshService
import com.bitchat.android.model.DeliveryStatus
import com.bitchat.android.model.ReadReceipt
import com.bitchat.android.mosh.MessageStatusTimes
import com.bitchat.android.nostr.NostrTransport
import com.bitchat.android.util.AppConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.bitchat.android.identity.SecureIdentityStateManager
import java.util.concurrent.ConcurrentHashMap

/**
 * Routes messages between local mesh transports and Nostr, matching iOS behavior.
 */
class MessageRouter private constructor(
    private val context: Context,
    private var mesh: MeshService,
    private val nostr: NostrTransport
) {
    enum class RouteResult {
        MESH,
        NOSTR,
        QUEUED,
        DROPPED
    }

    private data class ConversationRetry(
        val handshakeAttempts: Int,
        val nextHandshakeAttemptAtMs: Long
    )

    companion object {
        private const val TAG = "MessageRouter"
        private const val OUTBOX_TICK_MS = AppConstants.Router.OUTBOX_TICK_MS
        private const val ORPHAN_SCAN_GAP_MS = 60_000L
        private val HANDSHAKE_RETRY_BACKOFF_MS = AppConstants.Router.HANDSHAKE_RETRY_BACKOFF_MS

        @Volatile private var INSTANCE: MessageRouter? = null
        internal var disableSchedulerForTesting = false
        /** Where the outbox is saved; tests swap in their own before [getInstance]. */
        internal var storeFactory: (Context) -> OutboxStore = { ctx -> SecureOutboxStore { SecureIdentityStateManager(ctx) } }
        fun tryGetInstance(): MessageRouter? = INSTANCE
        fun getInstance(context: Context, mesh: MeshService): MessageRouter {
            val instance = INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val nostr = NostrTransport.getInstance(context)
                    MessageRouter(context.applicationContext, mesh, nostr).also { instance ->
                        MessageStatusTimes.onConfirmed = { id -> instance.onConfirmed(id) }
                        // Register for favorites changes to flush outbox
                        try {
                            com.bitchat.android.favorites.FavoritesPersistenceService.shared.addListener(instance.favoriteListener)
                        } catch (_: Exception) {}
                        INSTANCE = instance
                    }
                }
            }
            // Always update mesh reference and sync peer ID, and make sure the retry
            // scheduler is running (it is stopped together with MeshForegroundService).
            instance.mesh = mesh
            instance.nostr.senderPeerID = mesh.myPeerID
            instance.startOutboxScheduler()
            return instance
        }

        /**
         * "Turn on" after "Turn off MoshGrid": time spent off does not count against saved messages' 24 h.
         * Works before any router exists in this process (the usual case: app start skipped it while off).
         */
        fun extendSavedDeadlines(context: Context, offMs: Long) {
            if (offMs <= 0) return
            INSTANCE?.let { it.extendDeadlines(offMs); return }
            val store = storeFactory(context)
            val saved = store.load()
            // Nothing (or nothing readable) saved: don't overwrite the file with an empty list.
            if (saved.isEmpty()) return
            store.save(saved.map { r -> r.copy(expiresAt = r.expiresAt?.plus(offMs)) })
        }

        internal fun resetForTesting() {
            INSTANCE?.schedulerScope?.cancel()
            INSTANCE = null
            MessageStatusTimes.onConfirmed = null
        }
    }

    // Per-conversation handshake retry state for messages in the outbox
    private val retryState = ConcurrentHashMap<String, ConversationRetry>()

    private val schedulerScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var schedulerJob: kotlinx.coroutines.Job? = null

    // Injectable clock for tests. Wall time: the outbox is saved across restarts.
    internal var clock: () -> Long = { System.currentTimeMillis() }

    // My 1:1 text messages not yet confirmed by the friend's phone (one outbox, see Outbox)
    internal val outbox = Outbox { clock() }
    private val store: OutboxStore = storeFactory(context)

    // Internet signals that a path may have opened; injectable for tests
    internal var internetHealthy: () -> Boolean = InternetHealth::healthy
    internal var networkChanges: () -> Int = InternetHealth::networkChanges
    private var lastInternetHealthy = false
    private var lastNetworkChanges = 0

    // Mesh peers in the last peer list, so only a friend newly heard pulls retries forward
    private var knownPeers: Set<String> = emptySet()

    // Stored status of one of my messages (null when not in memory); injectable for tests
    internal var storedStatus: (String) -> DeliveryStatus? = { id -> AppStateStore.privateMessageStatuses(setOf(id))[id] }

    // Links to one friend: (mesh peer ID or null, Nostr target) -> snapshot
    internal var linkSnapshot: (String?, String) -> LinkSnapshot = { meshPeerID, nostrTarget ->
        LinkQuality.snapshot(mesh, meshPeerID, nostrTarget, ::canSendViaNostr)
    }

    // (content, Nostr target, nickname, messageID)
    internal var nostrSend: (String, String, String, String) -> Unit = nostr::sendPrivateMessage

    // Called with the messageID of queued messages that expired or were evicted
    var onMessageExpired: ((String) -> Unit)? = null

    // One "delete for everyone" request: (payload, mesh peer ID or null, Nostr target) -> left the phone on some path
    internal var deleteSend: (com.bitchat.android.model.NoisePayload, String?, String) -> Boolean = { payload, meshTarget, nostrTarget ->
        val viaMesh = meshTarget != null && isReady(mesh, meshTarget) && mesh.sendMoshPayload(payload, meshTarget)
        val viaNet = canSendViaNostr(nostrTarget) && nostr.sendMoshPayload(payload, nostrTarget)
        viaMesh || viaNet
    }

    init {
        runCatching { outbox.restore(store.load()) }.onFailure { Log.w(TAG, "Outbox could not be loaded: ${it.message}") }
        MessageDeletes.init(context)
        startOutboxScheduler()
    }

    /** Panic wipe: forget every unconfirmed message, in memory and on disk. */
    fun clearAll(): Boolean {
        outbox.clear()
        retryState.clear()
        Log.d(TAG, "Cleared all MessageRouter outbox messages and retry state")
        return store.clear()
    }

    private fun persist() {
        try { store.save(outbox.records()) } catch (e: Exception) { Log.w(TAG, "Outbox could not be saved: ${e.message}") }
    }

    /** The friend's phone has [messageID] (first Delivered or Read): stop retrying it. */
    internal fun onConfirmed(messageID: String) {
        // A delete for everyone is acked like a message, under its own id.
        MessageDeletes.confirmed(messageID)
        val before = outbox.size
        val ms = outbox.confirmed(messageID)
        ms?.let { com.bitchat.android.mosh.monitor.Counters.shared.inc(Outbox.bucket(it)) }
        if (outbox.size != before) persist()
    }

    /** When the outbox took [messageID] (for the "still trying" line); null when it isn't waiting. */
    fun waitingSince(messageID: String): Long? = outbox.waitingSince(messageID)

    /** Stop retrying these messages (deleted on this phone). */
    fun forget(messageIDs: Set<String>) { outbox.forget(messageIDs); persist() }

    /** Stop retrying everything to this chat (the chat was deleted on this phone). */
    fun forgetConversation(peerID: String) {
        outbox.forgetConversation(ContactDirectory.canonicalConversationId(peerID)); persist()
    }

    /** Hook for "Turn off MoshGrid": time spent off does not count against a message's 24 h. */
    fun extendDeadlines(offMs: Long) { outbox.extendDeadlines(offMs); persist() }

    /**
     * "Delete for everyone" on my 1:1 text message [targetID] (docs/MOSH_DELETE.md): stop sending it if it is
     * still waiting here, then send the delete under its own id (Bluetooth and internet), retried until the
     * friend's phone acks it, capped ([DeleteOutbox]). False when this message already has a delete.
     */
    fun deleteForEveryone(targetID: String, toPeerID: String): Boolean = synchronized(this) {
        val conversationID = ContactDirectory.canonicalConversationId(toPeerID)
        outbox.forget(setOf(targetID))
        persist()
        if (!MessageDeletes.queue(java.util.UUID.randomUUID().toString().uppercase(), targetID, conversationID)) return false
        sendDueDeletes(conversationID)
        true
    }

    /** Sends every due delete of one conversation (or all when null); marks the ones out of tries. */
    @Synchronized
    private fun sendDueDeletes(conversationID: String?) {
        val deletes = MessageDeletes.outbox
        var changed = deletes.takeGivenUp().onEach {
            com.bitchat.android.mosh.monitor.Counters.shared.inc("delete_gave_up")
        }.isNotEmpty()
        deletes.due()
            .filter { conversationID == null || it.conversationId.equals(conversationID, ignoreCase = true) }
            .forEach { due ->
                val resolution = ContactDirectory.resolve(due.conversationId)
                val meshTarget = resolution.meshPeerID ?: due.conversationId.takeIf { ContactIdentityResolver.isMeshPeerId(it) }
                val payload = com.bitchat.android.mosh.MoshCodec.encode(
                    com.bitchat.android.mosh.MessageDelete(due.deleteId, due.targetId, clock()))
                if (runCatching { deleteSend(payload, meshTarget, resolution.noiseKeyHex ?: due.conversationId) }.getOrDefault(false)) {
                    deletes.sent(due.deleteId)
                    com.bitchat.android.mosh.monitor.Counters.shared.inc("delete_sent")
                    changed = true
                }
            }
        if (changed) MessageDeletes.persist()
    }

    // Listener for favorites changes to flush outbox when npub mapping appears/changes
    private val favoriteListener = object: com.bitchat.android.favorites.FavoritesChangeListener {

        override fun onFavoriteChanged(noiseKeyHex: String) {
            flushOutboxFor(noiseKeyHex)
            ContactIdentityResolver.peerIdForNoiseKeyHex(noiseKeyHex)?.let { flushOutboxFor(it) }
        }
        override fun onAllCleared() {
        }
    }

    fun sendPrivate(content: String, toPeerID: String, recipientNickname: String, messageID: String): RouteResult {
        val resolution = ContactDirectory.resolve(toPeerID)
        val conversationID = resolution.conversationID
        val meshTarget = resolution.meshPeerID ?: toPeerID.takeIf { ContactIdentityResolver.isMeshPeerId(it) }
        val nostrTarget = resolution.noiseKeyHex ?: toPeerID

        if (com.bitchat.android.nostr.GeohashAliasRegistry.contains(toPeerID)) {
            Log.d(TAG, "Routing PM via Nostr (geohash) to alias ${toPeerID.take(12)}… id=${messageID.take(8)}…")
            val recipientHex = com.bitchat.android.nostr.GeohashAliasRegistry.get(toPeerID)
            if (recipientHex != null) {
                val sourceGeohash = com.bitchat.android.nostr.GeohashConversationRegistry.get(toPeerID)
                nostr.sendPrivateMessageGeohash(content, recipientHex, messageID, sourceGeohash)
                return RouteResult.NOSTR
            }
            return RouteResult.DROPPED
        }

        return synchronized(this) {
            outbox.add(messageID, conversationID, content, recipientNickname).forEach(::expire)
            persist()
            routeNow(messageID, conversationID, meshTarget, nostrTarget)
        }
    }

    /**
     * "Send again" on one of my messages: the same message, same id, through the outbox (never a new
     * message). Due at once, with a fresh 24 h. A message already confirmed is left alone.
     */
    fun sendAgain(messageID: String, toPeerID: String, content: String, recipientNickname: String): RouteResult {
        val resolution = ContactDirectory.resolve(toPeerID)
        val conversationID = resolution.conversationID
        val meshTarget = resolution.meshPeerID ?: toPeerID.takeIf { ContactIdentityResolver.isMeshPeerId(it) }
        val nostrTarget = resolution.noiseKeyHex ?: toPeerID
        return synchronized(this) {
            if (!outbox.resend(messageID, conversationID, content, recipientNickname)) return RouteResult.DROPPED
            if (storedStatus(messageID) is DeliveryStatus.Failed) {
                AppStateStore.updatePrivateMessageStatus(messageID, DeliveryStatus.Sending)
            }
            persist()
            routeNow(messageID, conversationID, meshTarget, nostrTarget)
        }
    }

    private fun routeNow(messageID: String, conversationID: String, meshTarget: String?, nostrTarget: String): RouteResult =
        when (attempt(messageID, conversationID, meshTarget, nostrTarget)) {
            RoutePath.WIFI_AWARE, RoutePath.BLUETOOTH -> RouteResult.MESH
            RoutePath.INTERNET -> RouteResult.NOSTR
            null -> {
                Log.d(TAG, "Queued PM for ${conversationID.take(16)}… (no path) msg_id=${messageID.take(8)}…")
                if (meshTarget != null && isConnected(mesh, meshTarget)) kickHandshake(conversationID, meshTarget, immediate = true)
                RouteResult.QUEUED
            }
        }

    /**
     * Hands one outbox message to the best path not yet tried in this round ([PathChooser.plan],
     * [Outbox.candidates]), falling through any path whose transport refuses it right now. When the
     * plan says [PathPlan.together] (no direct fresh link), the internet copy goes in the same try.
     * Same message id every time. Returns the first path that took it, or null when none could.
     */
    @Synchronized
    private fun attempt(messageID: String, conversationID: String, meshTarget: String?, nostrTarget: String): RoutePath? {
        val plan = PathChooser.plan(linkSnapshot(meshTarget, nostrTarget))
        val candidates = outbox.candidates(messageID, plan.order)
        if (candidates.isEmpty()) return null
        val status = storedStatus(messageID)
        if (status is DeliveryStatus.Delivered || status is DeliveryStatus.Read || status is DeliveryStatus.PartiallyDelivered) {
            // Confirmed while this phone wasn't listening (e.g. before a restart): nothing to send.
            onConfirmed(messageID)
            return null
        }
        val pending = outbox.due().firstOrNull { it.id == messageID } ?: return null
        fun sendOn(path: RoutePath): Boolean = when (path) {
            RoutePath.INTERNET -> { nostrSend(pending.content, nostrTarget, pending.nickname, messageID); true }
            else -> meshTarget != null && mesh.sendPrivateMessageVia(path, pending.content, meshTarget, pending.nickname, messageID)
        }
        val path = candidates.firstOrNull(::sendOn) ?: return null
        val paths = if (plan.together && path != RoutePath.INTERNET && RoutePath.INTERNET in candidates && sendOn(RoutePath.INTERNET)) {
            listOf(path, RoutePath.INTERNET)
        } else {
            listOf(path)
        }
        outbox.sent(messageID, *paths.toTypedArray())
        if (pending.sends == 0) persist()
        val counters = com.bitchat.android.mosh.monitor.Counters.shared
        paths.forEach { counters.inc("dm_sent_" + it.name.lowercase()) }
        if (paths.size > 1) counters.inc("dm_sent_both")
        // Left the phone on some path: one grey tick. Never downgrades Delivered/Read.
        AppStateStore.updatePrivateMessageStatus(messageID, DeliveryStatus.Sent)
        Log.d(TAG, "Routed PM via ${paths.joinToString("+")} msg_id=${messageID.take(8)}… (try ${pending.sends + 1})")
        return path
    }

    /** Sends every due outbox message of one conversation (or all when null). */
    @Synchronized
    private fun sendDue(conversationID: String?) {
        outbox.due()
            .filter { conversationID == null || it.conversationId.equals(conversationID, ignoreCase = true) }
            .forEach { due ->
                val resolution = ContactDirectory.resolve(due.conversationId)
                val meshTarget = resolution.meshPeerID ?: due.conversationId.takeIf { ContactIdentityResolver.isMeshPeerId(it) }
                attempt(due.id, due.conversationId, meshTarget, resolution.noiseKeyHex ?: due.conversationId)
            }
    }

    fun sendReadReceipt(receipt: ReadReceipt, toPeerID: String) {
        val resolution = ContactDirectory.resolve(toPeerID)
        val meshTarget = resolution.meshPeerID ?: toPeerID.takeIf { ContactIdentityResolver.isMeshPeerId(it) }
        val nostrTarget = resolution.noiseKeyHex ?: toPeerID
        if (meshTarget != null && isReady(mesh, meshTarget)) {
            Log.d(TAG, "Routing READ via mesh to ${meshTarget.take(8)}… id=${receipt.originalMessageID.take(8)}…")
            mesh.sendReadReceipt(receipt.originalMessageID, meshTarget, mesh.getPeerNicknames()[meshTarget] ?: mesh.myPeerID)
        } else {
            Log.d(TAG, "Routing READ via Nostr to ${toPeerID.take(8)}… id=${receipt.originalMessageID.take(8)}…")
            nostr.sendReadReceipt(receipt, nostrTarget)
        }
    }

    fun sendDeliveryAck(messageID: String, toPeerID: String) {
        // Mesh delivery ACKs are sent by the receiver automatically.
        // Only route via Nostr when mesh path isn't available or when this is a geohash alias
        if (com.bitchat.android.nostr.GeohashAliasRegistry.contains(toPeerID)) {
            val recipientHex = com.bitchat.android.nostr.GeohashAliasRegistry.get(toPeerID)
            if (recipientHex != null) {
                nostr.sendDeliveryAckGeohash(messageID, recipientHex, try { com.bitchat.android.nostr.NostrIdentityBridge.getCurrentNostrIdentity(context)!! } catch (_: Exception) { return })
                return
            }
        }
        val resolution = ContactDirectory.resolve(toPeerID)
        val meshTarget = resolution.meshPeerID ?: toPeerID.takeIf { ContactIdentityResolver.isMeshPeerId(it) }
        if (!(meshTarget != null && (mesh.getPeerInfo(meshTarget)?.isConnected == true) && mesh.hasEstablishedSession(meshTarget))) {
            nostr.sendDeliveryAck(messageID, resolution.noiseKeyHex ?: toPeerID)
        }
    }

    fun sendFavoriteNotification(toPeerID: String, isFavorite: Boolean) {
        val resolution = ContactDirectory.resolve(toPeerID)
        val meshTarget = resolution.meshPeerID ?: toPeerID.takeIf { ContactIdentityResolver.isMeshPeerId(it) }
        if (meshTarget != null && mesh.getPeerInfo(meshTarget)?.isConnected == true && mesh.hasEstablishedSession(meshTarget)) {
            val myNpub = try { com.bitchat.android.nostr.NostrIdentityBridge.getCurrentNostrIdentity(context)?.npub } catch (_: Exception) { null }
            val content = FavoriteControlMessage.encode(isFavorite, myNpub)
            val nickname = mesh.getPeerNicknames()[meshTarget] ?: meshTarget
            mesh.sendPrivateMessage(content, meshTarget, nickname, null)
        } else {
            nostr.sendFavoriteNotification(resolution.noiseKeyHex ?: toPeerID, isFavorite)
        }
    }

    /** A path to [peerID] may have opened: retry its waiting messages soon and send what is due now. */
    @Synchronized
    fun flushOutboxFor(peerID: String) {
        val conversationID = ContactDirectory.canonicalConversationId(peerID)
        outbox.trigger(conversationID)
        sendDue(conversationID)
        MessageDeletes.outbox.trigger(conversationID)
        sendDueDeletes(conversationID)
    }

    /** Gave up on [messageID] (24 h passed, or dropped to make room): show it as not sent. */
    private fun expire(messageID: String) {
        Log.w(TAG, "Outbox gave up on msg_id=${messageID.take(8)}…")
        try { AppStateStore.updatePrivateMessageStatus(messageID, DeliveryStatus.Failed("Message expired before delivery")) } catch (_: Exception) { }
        try { onMessageExpired?.invoke(messageID) } catch (_: Exception) { }
    }

    /**
     * Initiate a Noise handshake for a conversation with queued messages, applying
     * exponential backoff between attempts. [immediate] resets the backoff (peer just
     * appeared or a new message was queued). Kicks are suppressed while a previous
     * attempt is still inside its backoff window, so alias duplicates and frequent
     * peer-list updates cannot spam handshakes.
     */
    @Synchronized
    private fun kickHandshake(conversationID: String, meshTarget: String, immediate: Boolean) {
        val now = clock()
        val current = retryState[conversationID]
        if (current != null && now < current.nextHandshakeAttemptAtMs) return
        val attempts = if (immediate) 0 else (current?.handshakeAttempts ?: 0)
        try { mesh.initiateNoiseHandshake(meshTarget) } catch (_: Exception) { }
        val backoff = HANDSHAKE_RETRY_BACKOFF_MS[attempts.coerceAtMost(HANDSHAKE_RETRY_BACKOFF_MS.size - 1)]
        retryState[conversationID] = ConversationRetry(
            handshakeAttempts = attempts + 1,
            nextHandshakeAttemptAtMs = now + backoff
        )
        Log.d(TAG, "Handshake attempt ${attempts + 1} for ${conversationID.take(16)}…, next retry in ${backoff}ms")
    }

    @Synchronized
    private fun startOutboxScheduler() {
        if (disableSchedulerForTesting) return
        if (schedulerJob?.isActive == true) return
        schedulerJob = schedulerScope.launch {
            while (isActive) {
                delay(OUTBOX_TICK_MS)
                try { tickOutbox() } catch (e: Exception) {
                    Log.w(TAG, "Outbox scheduler tick failed: ${e.message}")
                }
            }
        }
    }

    /**
     * Stop retrying while the mesh transports are down. Persistent network work must
     * follow the MeshForegroundService lifecycle; getInstance restarts the scheduler
     * and rebinds the mesh reference when the service comes back.
     */
    fun stopOutboxScheduler() {
        schedulerJob?.cancel()
        schedulerJob = null
    }

    internal val isSchedulerRunning: Boolean get() = schedulerJob?.isActive == true

    /**
     * One scheduler pass over the outbox: give up on messages past 24 h, pull retries forward when
     * the internet came back or the network changed, send what is due (same id, best path now),
     * and re-initiate handshakes (with backoff) for friends in range with no session yet.
     */
    // My messages as stored (for [adoptOrphans]); injectable for tests
    internal var storedChats: () -> Map<String, List<com.bitchat.android.model.BitchatMessage>> = { AppStateStore.privateMessages.value }
    private var lastOrphanScanAt = Long.MIN_VALUE / 2

    /**
     * Upgrade from 1.7.x (no outbox then): my text messages left at Sending / Sent with no outbox entry go
     * back in the outbox under the same id, or show Not sent when older than 24 h ([OrphanSends]).
     * Runs on the first tick, then once a minute (chats load from the database later).
     */
    private fun adoptOrphans() {
        val now = clock()
        if (now - lastOrphanScanAt < ORPHAN_SCAN_GAP_MS) return
        lastOrphanScanAt = now
        // A message with a delete queued is being deleted for everyone (its text may not be gone yet): never resent.
        val pick = OrphanSends.pick(storedChats(), mesh.myPeerID,
            { outbox.waitingSince(it) != null || MessageDeletes.outbox.stateOf(it) != null }, now)
        if (pick.requeue.isEmpty() && pick.fail.isEmpty()) return
        pick.requeue.forEach { o ->
            com.bitchat.android.mosh.monitor.Counters.shared.inc("dm_orphan_requeued")
            outbox.add(o.id, o.conversationId, o.content, o.nickname).forEach(::expire)
        }
        pick.fail.forEach { expire(it) }
        persist()
    }

    @Synchronized
    internal fun tickOutbox() {
        adoptOrphans()
        val expired = outbox.takeExpired()
        if (expired.isNotEmpty()) {
            expired.forEach {
                com.bitchat.android.mosh.monitor.Counters.shared.inc("dm_expired")
                expire(it.id)
            }
            persist()
        }
        val healthy = internetHealthy()
        val changes = networkChanges()
        if ((healthy && !lastInternetHealthy) || changes != lastNetworkChanges) {
            outbox.trigger(null)
            MessageDeletes.outbox.trigger(null)
        }
        lastInternetHealthy = healthy
        lastNetworkChanges = changes

        sendDue(null)
        sendDueDeletes(null)

        val waiting = outbox.conversations()
        retryState.keys.removeAll { key -> waiting.none { it.equals(key, ignoreCase = true) } }
        waiting.forEach { conversationID ->
            val meshTarget = ContactDirectory.resolve(conversationID).meshPeerID ?: return@forEach
            // Friend in range but no session: retry the handshake with backoff.
            if (isConnected(mesh, meshTarget) && !isReady(mesh, meshTarget)) {
                kickHandshake(conversationID, meshTarget, immediate = false)
            }
        }
    }

    private fun canSendViaNostr(peerID: String): Boolean {
        return try {
            val resolution = ContactDirectory.resolve(peerID)
            if (resolution.isMutualFavorite && resolution.nostrPubkey != null) return true
            val target = resolution.noiseKeyHex ?: peerID
            if (ContactIdentityResolver.isNoiseKeyHex(target)) {
                val noiseKey = ContactIdentityResolver.bytesFromHex(target) ?: return false
                val fav = com.bitchat.android.favorites.FavoritesPersistenceService.shared.getFavoriteStatus(noiseKey)
                fav?.isMutual == true && fav.peerNostrPublicKey != null
            } else if (ContactIdentityResolver.isMeshPeerId(target)) {
                val fav = com.bitchat.android.favorites.FavoritesPersistenceService.shared.getFavoriteStatus(target)
                fav?.isMutual == true && fav.peerNostrPublicKey != null
            } else {
                false
            }
        } catch (_: Exception) { false }
    }

    private fun isConnected(service: MeshService, peerID: String): Boolean {
        return try {
            service.getPeerInfo(peerID)?.isConnected == true
        } catch (_: Exception) {
            false
        }
    }

    private fun isReady(service: MeshService, peerID: String): Boolean {
        return try {
            service.getPeerInfo(peerID)?.isConnected == true &&
                service.hasEstablishedSession(peerID)
        } catch (_: Exception) {
            false
        }
    }

    // Called when mesh peer list changes. Messages never sent go now if they can; a friend newly
    // heard also pulls their waiting (sent, unconfirmed) messages forward.
    fun onPeersUpdated(peers: List<String>) {
        val fresh = synchronized(this) { (peers.toSet() - knownPeers).also { knownPeers = peers.toSet() } }
        peers.forEach { pid ->
            val noiseHex = try {
                mesh.getPeerInfo(pid)?.noisePublicKey?.let { ContactIdentityResolver.noiseKeyHex(it) }
            } catch (_: Exception) { null }
            listOfNotNull(pid, noiseHex).forEach { id ->
                kickHandshakeIfPending(id)
                if (pid in fresh) flushOutboxFor(id) else sendDue(ContactDirectory.canonicalConversationId(id))
            }
        }
    }

    // Called when a Noise session becomes established; flush both the mesh peerID and its noiseHex alias
    fun onSessionEstablished(peerID: String) {
        resetRetry(peerID)
        flushOutboxFor(peerID)
        val noiseHex = try {
            mesh.getPeerInfo(peerID)?.noisePublicKey?.let { ContactIdentityResolver.noiseKeyHex(it) }
        } catch (_: Exception) { null }
        noiseHex?.let {
            resetRetry(it)
            flushOutboxFor(it)
        }
    }

    /** Reset handshake backoff for a conversation whose session just came up. */
    private fun resetRetry(peerID: String) {
        retryState.remove(ContactDirectory.canonicalConversationId(peerID))
        retryState.remove(peerID)
    }

    /**
     * A peer (re)appeared: if we still owe them queued messages and there is no working
     * session yet, restart the handshake immediately instead of waiting for the backoff.
     */
    @Synchronized
    private fun kickHandshakeIfPending(peerID: String) {
        val conversationID = ContactDirectory.canonicalConversationId(peerID)
        if (outbox.conversations().none { it.equals(conversationID, ignoreCase = true) }) return
        val resolution = ContactDirectory.resolve(conversationID)
        val meshTarget = resolution.meshPeerID ?: return
        if (isReady(mesh, meshTarget)) return
        if (!isConnected(mesh, meshTarget)) return
        Log.d(TAG, "Peer ${meshTarget.take(8)}… reappeared with unconfirmed PM(s); re-initiating handshake")
        kickHandshake(conversationID, meshTarget, immediate = true)
    }
}
