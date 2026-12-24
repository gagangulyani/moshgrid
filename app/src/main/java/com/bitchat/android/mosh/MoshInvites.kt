package com.bitchat.android.mosh

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.bitchat.android.MainActivity
import com.bitchat.android.R
import com.bitchat.android.favorites.FavoritesPersistenceService
import com.bitchat.android.identity.SecureIdentityStateManager
import com.bitchat.android.nostr.NostrIdentityBridge
import com.bitchat.android.nostr.NostrTransport
import com.bitchat.android.service.MeshServiceHolder
import com.bitchat.android.services.ContactIdentityResolver
import com.bitchat.android.services.VerificationService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Adding friends with invite links, over the internet (Nostr). See docs/MOSH_INVITES.md. */
object MoshInvites {
    const val EXTRA_OPEN_REQUESTS = "mosh_open_invites"
    private const val CHANNEL_ID = "mosh_invites"

    @Volatile private var book: InviteBook? = null
    private val emptyRequests = MutableStateFlow<List<InviteRequest>>(emptyList())
    private val emptySent = MutableStateFlow<List<SentInvite>>(emptyList())
    val requests: StateFlow<List<InviteRequest>> get() = book?.requests ?: emptyRequests
    val sent: StateFlow<List<SentInvite>> get() = book?.sent ?: emptySent

    private val _opened = MutableStateFlow<InviteLink?>(null)
    /** A link the user just tapped, waiting for them to confirm "Send request". */
    val opened: StateFlow<InviteLink?> = _opened.asStateFlow()
    /** The opened invite came from the clipboard (Paste invite), so its dialog says so and shows the key. */
    @Volatile var openedFromClipboard = false
        private set
    @Volatile private var pending: PendingInvite? = null
    private val lookingUp = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * A short invite that couldn't be looked up (no signal, Internet off) is kept and looked up again
     * as soon as MoshGrid's relay connects. Called once from MoshRuntime.
     */
    fun watchPending(app: Context, securePrefs: SharedPreferences) {
        if (pending != null) return
        pending = PendingInvite(object : PendingInvite.Store {
            override fun read(): String? = securePrefs.getString(PENDING_KEY, null)
            override fun write(value: String?) { securePrefs.edit().apply { if (value == null) remove(PENDING_KEY) else putString(PENDING_KEY, value) }.apply() }
        }, System::currentTimeMillis)
        val relay = com.bitchat.android.nostr.NostrRelayManager.getInstance(app)
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main).launch {
            relay.isConnected.collect { up ->
                val code = pending?.peek() ?: return@collect
                if (up && _opened.value == null && nostrAllowed(MoshRuntime.prefs)) resolveShort(app, code, retry = true)
            }
        }
    }

    fun init(securePrefs: SharedPreferences) {
        if (book != null) return
        val rng = java.security.SecureRandom()
        this.securePrefs = securePrefs
        securePrefs.getString(OPENED_KEY, null)?.let { kept -> InviteLink.parse(kept.drop(1))?.let { openedFromClipboard = kept.startsWith("c"); _opened.value = it } }
        names = NameBook(object : NameBook.Store {
            override fun read(key: String): String? = securePrefs.getString("mosh_name_$key", null)
            override fun write(key: String, value: String?) { securePrefs.edit().putString("mosh_name_$key", value).apply() }
            override fun clear() { securePrefs.edit().apply { securePrefs.all.keys.filter { it.startsWith("mosh_name_") }.forEach { remove(it) } }.apply() }
        }, System::currentTimeMillis)
        book = InviteBook(System::currentTimeMillis, { n -> ByteArray(n).also { rng.nextBytes(it) } }, PrefsInvites(securePrefs))
    }

    /**
     * From a tapped link (https://…/add#… or moshgrid://add#…), long or short (1.6). False if it is not an invite.
     * A short link is looked up on MoshGrid's relay first; the dialog opens when it arrives.
     */
    fun open(context: Context, text: String, fromClipboard: Boolean = false): Boolean {
        InviteLink.parse(text.trim())?.let { show(it, fromClipboard); return true }
        val code = ShortLinks.parse(text.trim()) ?: return false
        openedFromClipboard = fromClipboard
        resolveShort(context.applicationContext, code)
        return true
    }

    private fun resolveShort(app: Context, code: String, retry: Boolean = false) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val toast = { msg: String -> main.post { android.widget.Toast.makeText(app, msg, android.widget.Toast.LENGTH_LONG).show() } }
        if (!MoshRuntime.isInitialised || !nostrAllowed(MoshRuntime.prefs)) {
            pending?.keep(code)
            if (!retry) toast("This invite needs the internet. MoshGrid keeps it and opens it once Use internet is on (Phone check).")
            return
        }
        // A second short link while one is being looked up: keep it, so it isn't lost.
        if (!lookingUp.compareAndSet(false, true)) { pending?.keep(code); return }
        val mgr = com.bitchat.android.nostr.NostrRelayManager.getInstance(app)
        val got = java.util.Collections.synchronizedList(mutableListOf<com.bitchat.android.nostr.NostrEvent>())
        val filter = com.bitchat.android.nostr.NostrFilter.Builder().kinds(ShortLinks.KIND).tag("d", ShortLinks.dTag(code)).limit(5).build()
        val sub = mgr.subscribe(filter, handler = { ev -> got += ev },
            targetRelayUrls = listOf(com.bitchat.android.nostr.DefaultNostrRelays.own()),
            // Not "already seen": opening the same link a second time must find it again.
            observeOnly = true)
        // Give the relay a moment to send everything it has for this code, then decide once.
        main.postDelayed({
            mgr.unsubscribe(sub)
            lookingUp.set(false)
            val link = ShortLinks.pick(got.toList(), code, System.currentTimeMillis() / 1000)
            when {
                link != null -> { pending?.done(code); show(link, openedFromClipboard) }
                // Nothing came back: no signal, or the relay isn't connected yet. Keep it and try again when it is.
                got.isEmpty() && mgr.getRelayStatuses().none { it.isConnected && it.url == com.bitchat.android.nostr.DefaultNostrRelays.own() } -> {
                    pending?.keep(code)
                    if (!retry) toast("No signal for this invite right now. MoshGrid keeps it and opens it when signal is back.")
                }
                else -> {
                    pending?.done(code)
                    toast(if (got.isEmpty()) "This invite link doesn't work any more. Ask your friend to update MoshGrid and share their link again."
                        else "This invite link has a problem. Ask your friend to send a new one.")
                }
            }
        }, SHORT_LOOKUP_MS)
    }

    private const val SHORT_LOOKUP_MS = 4_000L
    private const val PENDING_KEY = "mosh_pending_short_invite"
    private const val OPENED_KEY = "mosh_opened_invite"
    @Volatile private var securePrefs: SharedPreferences? = null

    /** An opened invite is kept until it is sent or closed, so it outlives Android ending MoshGrid in the middle of setup. */
    private fun show(link: InviteLink, fromClipboard: Boolean) {
        openedFromClipboard = fromClipboard
        _opened.value = link
        securePrefs?.edit()?.putString(OPENED_KEY, (if (fromClipboard) "c" else "l") + link.url())?.apply()
    }

    private fun closed() {
        _opened.value = null; openedFromClipboard = false
        securePrefs?.edit()?.remove(OPENED_KEY)?.apply()
    }

    @Volatile private var names: NameBook? = null

    /** My name changed: tell friends, once a day for two weeks (see [NameBook]). Only the name; they keep everything else. */
    private fun shareName(context: Context) {
        val n = names ?: return
        val mine = myName(context)
        val friends = MoshRuntime.mutualFriends()
        val due = n.due(mine, friends.map { it.noiseKeyHex }).toSet()
        if (due.isEmpty()) return
        val me = VerificationService.myNoiseKeyHex() ?: return
        val myNostr = NostrIdentityBridge.getCurrentNostrIdentity(context)?.publicKeyHex?.lowercase() ?: return
        val p = FriendInvite(FriendInvite.ADDED, FriendInvite.NO_TOKEN, me, myNostr, mine, System.currentTimeMillis())
        friends.filter { it.noiseKeyHex in due }.forEach { f ->
            if (MoshRuntime.sender.send(p, f.peerID) in setOf(MoshRoute.MESH, MoshRoute.MESH_AND_NOSTR, MoshRoute.NOSTR)) n.told(f.noiseKeyHex, mine)
        }
    }

    /** A friend's new name, from a note proven to be theirs. */
    private fun takeName(context: Context, p: FriendInvite) {
        val name = p.name.trim()
        if (name.isEmpty() || !isFriendKey(p.noiseKeyHex) || names?.isNewer(p.noiseKeyHex, p.madeAtMs()) != true) return
        val key = ContactIdentityResolver.bytesFromHex(p.noiseKeyHex) ?: return
        FavoritesPersistenceService.initialize(context.applicationContext)
        FavoritesPersistenceService.shared.updateFavoriteStatus(key, name.take(32), true)
    }

    fun dismissOpened() = closed()

    /** My link. Needs the Keystore, so call it off the main thread. Null until my keys are ready. */
    fun myLink(context: Context, fresh: Boolean = false): InviteLink? {
        val b = book ?: return null
        val noise = VerificationService.myNoiseKeyHex() ?: return null
        val nostr = NostrIdentityBridge.getCurrentNostrIdentity(context)?.publicKeyHex?.lowercase() ?: return null
        val (token, exp) = if (fresh) b.newToken() else b.currentToken()
        return InviteLink(noise, nostr, token, exp, myName(context))
    }

    sealed interface SendResult { object Sent : SendResult; object Expired : SendResult; object NotReady : SendResult; object AlreadyFriends : SendResult; object Mine : SendResult }

    /** "Send request" on a tapped link. They show as waiting until they accept. Off the main thread. */
    fun sendRequest(context: Context, link: InviteLink): SendResult {
        val b = book ?: return SendResult.NotReady
        val me = VerificationService.myNoiseKeyHex() ?: return SendResult.NotReady
        val myNostr = NostrIdentityBridge.getCurrentNostrIdentity(context)?.publicKeyHex?.lowercase() ?: return SendResult.NotReady
        if (link.noiseKeyHex == me) return SendResult.Mine
        if (MoshRuntime.isInitialised && MoshRuntime.mutualFriends().any { it.noiseKeyHex == link.noiseKeyHex }) return SendResult.AlreadyFriends
        val sent = b.send(link, me) ?: return SendResult.Expired
        val p = FriendInvite(FriendInvite.REQUEST, link.token, me, myNostr, myName(context), sent.sentAtMs)
        befriend(context, link.noiseKeyHex, link.nostrPubHex, link.name, theyAddedUs = false)
        val ok = NostrTransport.getInstance(context).sendMoshPayload(MoshCodec.encode(p), link.noiseKeyHex, link.nostrPubHex)
        closed()
        return if (ok) SendResult.Sent else SendResult.NotReady
    }

    /** A FRIEND_INVITE from Nostr. [senderNostrHex] is the key that signed it. */
    fun onReceived(context: Context, senderNostrHex: String, p: FriendInvite) {
        val b = book ?: return
        if (com.bitchat.android.services.BlockList.isBlocked(context, p.noiseKeyHex)) return
        val sender = senderNostrHex.lowercase()
        when (p.kind) {
            FriendInvite.REQUEST -> {
                // Already friends with the same keys: my accept was probably lost, so send it again.
                if (p.nostrPubHex == sender && isMutualWithNostr(context, p.noiseKeyHex, sender)) {
                    sendAccept(context, p.token, p.noiseKeyHex, sender)
                    return
                }
                // I had added them too (we both sent a request): we're friends now, and their phone hears yes.
                if (addedMeBack(context, p, sender)) {
                    sendAccept(context, p.token, p.noiseKeyHex, sender)
                    b.cancelSent(p.noiseKeyHex)
                    return
                }
                val me = VerificationService.myNoiseKeyHex()
                val isNew = b.onRequest(sender, p, me) { k ->
                    MoshRuntime.isInitialised && MoshRuntime.mutualFriends().any { it.noiseKeyHex == k }
                }
                if (isNew) notify(context, NoteCopy.request(p.name, inPerson = false), request = true)
            }
            FriendInvite.ADDED_QR -> {
                val me = VerificationService.myNoiseKeyHex()
                if (!MoshRuntime.isInitialised) return
                if (b.onAddedQr(sender, p, MoshRuntime.qrNonces::wasIssued, me, ::isFriendKey)) {
                    requestFrom(p.noiseKeyHex)?.name?.let { requestShown(context, it) }
                } else if (isFriendKey(p.noiseKeyHex)) {
                    // They scanned me and I had already added them: we're friends both ways now.
                    addedMeBack(context, p, sender)
                    fillBlankName(context, p.noiseKeyHex, p.name)
                }
            }
            // 1.8.1: a friend changed their name. Signed by the internet key I hold for them. Older versions ignore it.
            FriendInvite.ADDED -> if (p.nostrPubHex == sender && savedNostr(context, p.noiseKeyHex) == sender) takeName(context, p)
            FriendInvite.ACCEPT -> {
                val match = b.onAccept(sender, p) ?: return
                befriend(context, match.link.noiseKeyHex, match.link.nostrPubHex, p.name.trim(), theyAddedUs = true)
                notify(context, NoteCopy.accepted(p.name), newFriendNoiseKeyHex = match.link.noiseKeyHex)
            }
        }
    }

    /**
     * Someone I already added says they added me. True (and saved) only when it is provably them: signed by the
     * internet key I hold for them, and newer than any "removed you" from them (relays replay old notes).
     */
    private fun addedMeBack(context: Context, p: FriendInvite, sender: String): Boolean {
        if (p.nostrPubHex != sender || !isFriendKey(p.noiseKeyHex) || savedNostr(context, p.noiseKeyHex) != sender) return false
        if (MoshRuntime.friendHeal?.isAfterRemoval(p.noiseKeyHex, p.madeAtMs()) == false) return false
        val key = ContactIdentityResolver.bytesFromHex(p.noiseKeyHex) ?: return false
        FavoritesPersistenceService.shared.updatePeerFavoritedUs(key, true)
        fillBlankName(context, p.noiseKeyHex, p.name)
        return true
    }

    /** The internet key I hold for this person, if any. */
    private fun savedNostr(context: Context, noiseKeyHex: String): String? {
        val key = ContactIdentityResolver.bytesFromHex(noiseKeyHex) ?: return null
        FavoritesPersistenceService.initialize(context.applicationContext)
        return FavoritesPersistenceService.shared.getFavoriteStatus(key)?.peerNostrPublicKey
            ?.let { ContactIdentityResolver.nostrPubkeyHex(it) }?.lowercase()
    }

    /** My internet key and the one I hold for this person, for the safety words; null when either is missing. */
    fun internetKeys(context: Context, noiseKeyHex: String): Pair<String, String>? {
        val mine = NostrIdentityBridge.getCurrentNostrIdentity(context)?.publicKeyHex?.lowercase() ?: return null
        return savedNostr(context, noiseKeyHex)?.let { mine to it }
    }

    /** I removed this person: my request to them ends too. */
    fun onRemoved(noiseKeyHex: String) { book?.cancelSent(noiseKeyHex); names?.forget(noiseKeyHex) }

    /** I blocked this person: as [onRemoved], their requests go, and the link they may hold stops working. */
    fun onBlocked(noiseKeyHex: String) {
        val b = book ?: return
        b.cancelSent(noiseKeyHex); b.removeRequest(noiseKeyHex.lowercase()); b.newToken()
    }

    /** A friend code opened from outside the app (the phone's own camera): the app asks before adding anyone. */
    val openedCode = MutableStateFlow<VerificationService.VerificationQR?>(null)

    /**
     * I scanned a friend code but we have no Bluetooth link (1.6): add them from the code (its signature was
     * checked by [VerificationService.verifyScannedQR]) and tell them over the internet, with the code's
     * one-time number as proof that I scanned it. False if the code has no internet key or I'm not ready.
     */
    fun addFromQr(context: Context, qr: VerificationService.VerificationQR): Boolean {
        val me = VerificationService.myNoiseKeyHex() ?: return false
        val myNostr = NostrIdentityBridge.getCurrentNostrIdentity(context)?.publicKeyHex?.lowercase() ?: return false
        val theirNostr = qr.npub?.let { ContactIdentityResolver.nostrPubkeyHex(it) } ?: return false
        val nonce = runCatching { android.util.Base64.decode(qr.nonceB64, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING) }
            .getOrNull()?.takeIf { it.size >= FriendInvite.TOKEN_BYTES }?.copyOf(FriendInvite.TOKEN_BYTES) ?: return false
        if (qr.noiseKeyHex.equals(me, ignoreCase = true)) return false
        val to = nostrKeyToKeep(isFriendKey(qr.noiseKeyHex), savedNostr(context, qr.noiseKeyHex), theirNostr)
        befriend(context, qr.noiseKeyHex.lowercase(), to, qr.nickname.trim().ifBlank { "Friend" }, theyAddedUs = false)
        val p = FriendInvite(FriendInvite.ADDED_QR, nonce, me, myNostr, myName(context), System.currentTimeMillis())
        return NostrTransport.getInstance(context).sendMoshPayload(MoshCodec.encode(p), qr.noiseKeyHex.lowercase(), to)
    }

    /**
     * I scanned [peerID]'s code and added them: tell them over Bluetooth, with my name, so they see a
     * request to add me back. Bluetooth only, because only there is the sender's key proven.
     */
    fun sendAdded(context: Context, peerID: String): Boolean {
        val b = book ?: return false
        val me = VerificationService.myNoiseKeyHex() ?: return false
        val myNostr = NostrIdentityBridge.getCurrentNostrIdentity(context)?.publicKeyHex?.lowercase() ?: return false
        val theirKey = MeshServiceHolder.getUnifiedOrCreate(context.applicationContext).getPeerInfo(peerID)?.noisePublicKey
            ?.joinToString("") { "%02x".format(it) } ?: return false
        val p = FriendInvite(FriendInvite.ADDED, FriendInvite.NO_TOKEN, me, myNostr, myName(context), System.currentTimeMillis())
        val ok = MeshServiceHolder.getUnifiedOrCreate(context.applicationContext).sendMoshPayload(MoshCodec.encode(p), peerID)
        if (ok) b.addedSent(theirKey)
        return ok
    }

    /** A FRIEND_INVITE over Bluetooth. [sessionNoiseKeyHex] is the key of the encrypted session it came on. */
    fun onMeshInvite(context: Context, sessionNoiseKeyHex: String, p: FriendInvite) {
        val b = book ?: return
        if (com.bitchat.android.services.BlockList.isBlocked(context, sessionNoiseKeyHex)) return
        if (p.kind != FriendInvite.ADDED) return // link requests and accepts travel over the internet only
        // Already added back before their name arrived: the stored name is blank, so fill it in (key proven by the session).
        if (p.noiseKeyHex.equals(sessionNoiseKeyHex, ignoreCase = true)) {
            fillBlankName(context, p.noiseKeyHex, p.name)
            takeName(context, p)
        }
        val before = requestFrom(p.noiseKeyHex)?.name
        val isNew = b.onAdded(p, sessionNoiseKeyHex.lowercase(), VerificationService.myNoiseKeyHex(), ::isFriendKey)
        val name = requestFrom(p.noiseKeyHex)?.name ?: return
        if (isNew) requestShown(context, name)
        // The plain favourite note usually arrives first: put the real name on the notification.
        else if (before == InviteBook.UNKNOWN_NAME && name != before) notify(context, NoteCopy.request(name, inPerson = true), request = true)
    }

    /** "[FAVORITED]" over Bluetooth (from any app version) from someone I haven't added. */
    fun onFavoritedNearby(context: Context, noiseKeyHex: String, nostrPubHex: String?) {
        val b = book ?: return
        if (com.bitchat.android.services.BlockList.isBlocked(context, noiseKeyHex)) return
        val isNew = b.onFavoritedNearby(noiseKeyHex.lowercase(), nostrPubHex?.lowercase().orEmpty(), VerificationService.myNoiseKeyHex(), ::isFriendKey)
        if (isNew) requestShown(context, InviteBook.UNKNOWN_NAME)
    }

    /** Requests from people I have since added myself (for example by scanning them back) are answered: drop them. */
    fun dropAnswered(context: Context) {
        val b = book ?: return
        val had = requests.value.size
        b.removeAnswered(::isFriendKey)
        if (had > 0 && requests.value.isEmpty()) cancelNotification(context)
    }

    /** The waiting request from this person, if any (for the bar in their chat). */
    fun requestFrom(noiseKeyHex: String?): InviteRequest? =
        noiseKeyHex?.lowercase()?.let { k -> requests.value.firstOrNull { it.noiseKeyHex == k } }

    private fun requestShown(context: Context, name: String) {
        MoshMonitor.event(context, "friend_request_shown")
        notify(context, NoteCopy.request(name, inPerson = true), request = true)
    }

    /** I added them (either way), so a request from them is answered. */
    private fun isFriendKey(noiseKeyHex: String): Boolean {
        val key = ContactIdentityResolver.bytesFromHex(noiseKeyHex) ?: return false
        return runCatching { FavoritesPersistenceService.shared.getFavoriteStatus(key)?.isFavorite == true }.getOrDefault(false)
    }

    /** Yes to a request: they become a full friend, and they hear back. Off the main thread. */
    fun accept(context: Context, r: InviteRequest): Boolean {
        val b = book ?: return false
        VerificationService.myNoiseKeyHex() ?: return false
        NostrIdentityBridge.getCurrentNostrIdentity(context) ?: return false
        befriend(context, r.noiseKeyHex, r.nostrPubHex, r.name.takeUnless { it == InviteBook.UNKNOWN_NAME } ?: "", theyAddedUs = true)
        if (r.inPerson) {
            // They added me after scanning my code: my favourite note makes us friends on their side too.
            val key = ContactIdentityResolver.bytesFromHex(r.noiseKeyHex)
            val peerID = key?.let { com.bitchat.android.noise.NoisePeerIdentity.derivePeerID(it) }
            if (peerID != null) runCatching { com.bitchat.android.services.MessageRouter.tryGetInstance()?.sendFavoriteNotification(peerID, true) }
                .onFailure { MoshMonitor.failed("friend_addback_failed", it) }
        } else {
            sendAccept(context, r.token, r.noiseKeyHex, r.nostrPubHex)
        }
        b.removeRequest(r.noiseKeyHex)
        cancelNotification(context)
        return true
    }

    /** From the ticker: repeat unanswered requests until they are accepted or the link runs out. */
    fun tick(context: Context) {
        val b = book ?: return
        if (!MoshRuntime.isInitialised) return
        dropAnswered(context)
        shareName(context)
        // People I added in person who haven't added me back: remind them while we're on Bluetooth together.
        if (MoshRuntime.prefs.bluetooth) MoshRuntime.friends.friends().filter { it.status == FriendStatus.WAITING_FOR_THEM }.forEach { f ->
            if (b.addedDue(f.noiseKeyHex) && MeshServiceHolder.getUnifiedOrCreate(context.applicationContext).getPeerInfo(f.peerID)?.isConnected == true) {
                sendAdded(context, f.peerID)
            }
        }
        if (!nostrAllowed(MoshRuntime.prefs)) return
        val due = b.dueResends()
        if (due.isEmpty()) return
        val me = VerificationService.myNoiseKeyHex() ?: return
        val myNostr = NostrIdentityBridge.getCurrentNostrIdentity(context)?.publicKeyHex?.lowercase() ?: return
        due.forEach { s ->
            val p = FriendInvite(FriendInvite.REQUEST, s.link.token, me, myNostr, myName(context), s.sentAtMs)
            NostrTransport.getInstance(context).sendMoshPayload(MoshCodec.encode(p), s.link.noiseKeyHex, s.link.nostrPubHex)
        }
    }

    private fun isMutualWithNostr(context: Context, noiseKeyHex: String, nostrHex: String): Boolean {
        val key = ContactIdentityResolver.bytesFromHex(noiseKeyHex) ?: return false
        if (!MoshRuntime.isInitialised || MoshRuntime.mutualFriends().none { it.noiseKeyHex == noiseKeyHex }) return false
        FavoritesPersistenceService.initialize(context.applicationContext)
        val stored = FavoritesPersistenceService.shared.getFavoriteStatus(key)?.peerNostrPublicKey ?: return false
        return ContactIdentityResolver.nostrPubkeyHex(stored)?.lowercase() == nostrHex
    }

    private fun sendAccept(context: Context, token: ByteArray, toNoise: String, toNostr: String) {
        val me = VerificationService.myNoiseKeyHex() ?: return
        val myNostr = NostrIdentityBridge.getCurrentNostrIdentity(context)?.publicKeyHex?.lowercase() ?: return
        val p = FriendInvite(FriendInvite.ACCEPT, token, me, myNostr, myName(context), System.currentTimeMillis())
        NostrTransport.getInstance(context).sendMoshPayload(MoshCodec.encode(p), toNoise, toNostr)
    }

    fun decline(context: Context, r: InviteRequest) {
        book?.decline(r)
        if (requests.value.isEmpty()) cancelNotification(context)
    }

    fun wipe() { book?.wipe(); pending?.clear(); closed(); names?.wipe() }

    /** Same records as a QR scan: favourite, verified fingerprint, their Nostr key. */
    private fun befriend(context: Context, noiseKeyHex: String, nostrPubHex: String, name: String, theyAddedUs: Boolean) {
        val key = ContactIdentityResolver.bytesFromHex(noiseKeyHex) ?: return
        FavoritesPersistenceService.initialize(context.applicationContext)
        val favs = FavoritesPersistenceService.shared
        val nostr = nostrKeyToKeep(isFriendKey(noiseKeyHex), savedNostr(context, noiseKeyHex), nostrPubHex)
        // An unknown name must not wipe a name already saved for them.
        favs.updateFavoriteStatus(key, name.trim().ifEmpty { favs.getFavoriteStatus(key)?.peerNickname?.trim().orEmpty() }.take(32), true)
        ContactIdentityResolver.npubFromHex(nostr)?.let { favs.updateNostrPublicKey(key, it) }
        if (theyAddedUs) favs.updatePeerFavoritedUs(key, true)
        val identity = SecureIdentityStateManager(context.applicationContext)
        identity.setVerifiedFingerprint(identity.generateFingerprint(key), true)
    }

    /** Saves [name] for a friend whose stored name is blank. */
    private fun fillBlankName(context: Context, noiseKeyHex: String, name: String) {
        val key = ContactIdentityResolver.bytesFromHex(noiseKeyHex) ?: return
        FavoritesPersistenceService.initialize(context.applicationContext)
        val favs = FavoritesPersistenceService.shared
        val rel = favs.getFavoriteStatus(key) ?: return
        val fill = nameToFill(rel.isFavorite, rel.peerNickname, name) ?: return
        favs.updateFavoriteStatus(key, fill, true)
    }

    internal fun myName(context: Context): String =
        context.getSharedPreferences("bitchat_prefs", Context.MODE_PRIVATE).getString("nickname", null)
            ?.trim()?.take(32)?.let { fitLabel(it) }?.ifBlank { null } ?: "A friend"

    /**
     * [request]: someone wants to be friends, so the notification has "See who it is" (board Shade).
     * [newFriendNoiseKeyHex]: we just became friends ("Jo added you"): it opens their chat, not an empty Requests page.
     */
    internal fun notify(context: Context, copy: NoteCopy.Note, request: Boolean = false, newFriendNoiseKeyHex: String? = null) {
        if (android.os.Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        runCatching {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm?.getNotificationChannel(CHANNEL_ID) == null) {
                nm?.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Friend requests", NotificationManager.IMPORTANCE_DEFAULT))
            }
            val friendPeer = newFriendNoiseKeyHex?.let { ContactIdentityResolver.bytesFromHex(it) }
                ?.let { com.bitchat.android.noise.NoisePeerIdentity.derivePeerID(it) }
            val target = Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            when (val to = com.bitchat.android.ui.mosh.ShellRoute.ofInviteNote(friendPeer)) {
                com.bitchat.android.ui.mosh.ShellRoute.NoteOpen.Requests -> target.putExtra(EXTRA_OPEN_REQUESTS, true)
                is com.bitchat.android.ui.mosh.ShellRoute.NoteOpen.Chat -> target
                    .putExtra(com.bitchat.android.ui.NotificationManager.EXTRA_OPEN_PRIVATE_CHAT, true)
                    .putExtra(com.bitchat.android.ui.NotificationManager.EXTRA_PEER_ID, to.peerID)
            }
            val open = PendingIntent.getActivity(context, NOTIFICATION_ID, target,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val n = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification).setContentTitle(copy.title).setContentText(copy.text)
                .setContentIntent(open).setAutoCancel(true)
                .apply { if (request) addAction(0, "See who it is", open) }
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(NotificationCompat.Builder(context, CHANNEL_ID).setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(copy.publicTitle).build())
                .build()
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, n)
        }.onFailure { MoshMonitor.failed("notify_failed", it) }
    }

    private fun cancelNotification(context: Context) { runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) } }

    private const val NOTIFICATION_ID = 0x48001
}

/** Invites sit in the encrypted MoshGrid preferences, one line per entry, fields separated by '|'. */
private class PrefsInvites(private val prefs: SharedPreferences) : InvitePersistence {
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = runCatching { Base64.decode(s, Base64.NO_WRAP) }.getOrNull()

    override fun loadToken(): Pair<ByteArray, Long>? {
        val v = prefs.getString("invite_token", null) ?: return null
        val t = unb64(v.substringBefore('|')) ?: return null
        val exp = v.substringAfter('|').toLongOrNull() ?: return null
        return (t to exp).takeIf { t.size == FriendInvite.TOKEN_BYTES }
    }

    override fun saveToken(token: ByteArray, expiresAtSec: Long) {
        prefs.edit().apply {
            if (token.isEmpty()) remove("invite_token") else putString("invite_token", b64(token) + "|" + expiresAtSec)
        }.apply()
    }

    override fun loadOlderTokens(): List<Pair<ByteArray, Long>> = prefs.getString("invite_tokens_older", null).orEmpty().lines().mapNotNull { line ->
        val t = unb64(line.substringBefore('|'))?.takeIf { it.size == FriendInvite.TOKEN_BYTES } ?: return@mapNotNull null
        line.substringAfter('|', "").toLongOrNull()?.let { t to it }
    }

    override fun saveOlderTokens(t: List<Pair<ByteArray, Long>>) {
        prefs.edit().putString("invite_tokens_older", t.joinToString("\n") { b64(it.first) + "|" + it.second }).apply()
    }

    override fun loadRequests(): List<InviteRequest> = prefs.getString("invite_requests", null).orEmpty().lines().mapNotNull { line ->
        val f = line.split('|')
        if (f.size != 5 && f.size != 6) return@mapNotNull null
        val name = unb64(f[2])?.toString(Charsets.UTF_8) ?: return@mapNotNull null
        val token = unb64(f[4]) ?: return@mapNotNull null
        // Rows saved before 1.7 have no source: an in-person one is treated as Bluetooth (asks before Add back).
        InviteRequest(f[0], f[1], name, f[3].toLongOrNull() ?: return@mapNotNull null, token,
            viaBluetooth = if (f.size == 6) f[5] == "b" else token.all { it == 0.toByte() })
    }

    override fun saveRequests(r: List<InviteRequest>) {
        prefs.edit().putString("invite_requests", r.joinToString("\n") {
            listOf(it.noiseKeyHex, it.nostrPubHex, b64(it.name.toByteArray(Charsets.UTF_8)), it.atMs.toString(), b64(it.token),
                if (it.viaBluetooth) "b" else "q").joinToString("|")
        }).apply()
    }

    override fun loadDeclined(): Map<String, Long> = prefs.getString("invite_declined", null).orEmpty().lines().mapNotNull { line ->
        line.substringAfter('|', "").toLongOrNull()?.let { line.substringBefore('|') to it }
    }.toMap()

    override fun saveDeclined(d: Map<String, Long>) {
        prefs.edit().putString("invite_declined", d.entries.joinToString("\n") { it.key + "|" + it.value }).apply()
    }

    override fun loadSent(): List<SentInvite> = prefs.getString("invite_sent", null).orEmpty().lines().mapNotNull { line ->
        val link = InviteLink.parse(line.substringBefore('|')) ?: return@mapNotNull null
        SentInvite(link, line.substringAfter('|').toLongOrNull() ?: return@mapNotNull null)
    }

    override fun saveSent(s: List<SentInvite>) {
        prefs.edit().putString("invite_sent", s.joinToString("\n") { it.link.encode() + "|" + it.sentAtMs }).apply()
    }
}
