package com.bitchat.android.mosh

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.Base64

/** What an invite link carries. Anyone who sees the link sees this: name and public keys, never a location. */
class InviteLink(
    val noiseKeyHex: String,
    val nostrPubHex: String,
    val token: ByteArray,
    val expiresAtSec: Long,
    val name: String,
) {
    fun url(): String = PREFIX + encode()

    fun encode(): String {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply {
            writeByte(VERSION); write(hex(noiseKeyHex)); write(hex(nostrPubHex)); write(token); writeLong(expiresAtSec)
            val n = name.toByteArray(Charsets.UTF_8); writeByte(n.size); write(n)
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray())
    }

    override fun equals(other: Any?) = other is InviteLink && other.noiseKeyHex == noiseKeyHex && other.nostrPubHex == nostrPubHex &&
        other.token.contentEquals(token) && other.expiresAtSec == expiresAtSec && other.name == name
    override fun hashCode() = noiseKeyHex.hashCode() * 31 + token.contentHashCode()

    companion object {
        const val HOST = "moshgrid.vercel.app"
        const val PREFIX = "https://$HOST/add#"
        private const val VERSION = 1
        private val HEX_KEY = Regex("^[0-9a-f]{64}$")

        /**
         * Reads a link: the https form, the moshgrid:// form, or the bare code. Fail-closed:
         * anything malformed is null. Expiry is checked by the caller (it needs a clock).
         */
        fun parse(text: String): InviteLink? = try {
            val code = text.trim().substringAfter('#', text.trim()).trim()
            val b = Base64.getUrlDecoder().decode(code)
            val input = DataInputStream(ByteArrayInputStream(b))
            if (input.readUnsignedByte() != VERSION) null else {
                val noise = ByteArray(32).also { input.readFully(it) }
                val nostr = ByteArray(32).also { input.readFully(it) }
                val token = ByteArray(FriendInvite.TOKEN_BYTES).also { input.readFully(it) }
                val exp = input.readLong()
                val n = ByteArray(input.readUnsignedByte()).also { input.readFully(it) }
                val name = String(n, Charsets.UTF_8)
                val link = InviteLink(hexOf(noise), hexOf(nostr), token, exp, name)
                link.takeIf {
                    input.available() == 0 && HEX_KEY.matches(it.noiseKeyHex) && HEX_KEY.matches(it.nostrPubHex) &&
                        name.isNotBlank() && n.size <= MoshCodec.MAX_LABEL_BYTES && exp > 0 && !noise.all { x -> x == 0.toByte() }
                }
            }
        } catch (_: Exception) {
            null
        }

        private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        private fun hexOf(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    }
}

/** Someone who used my link and is waiting for me to say yes. */
class InviteRequest(val noiseKeyHex: String, val nostrPubHex: String, val name: String, val atMs: Long, val token: ByteArray,
                    /** Came over Bluetooth, where nothing proves they saw my code (a QR request carries my code's one-time number). */
                    val viaBluetooth: Boolean = false) {
    override fun equals(other: Any?) = other is InviteRequest && other.noiseKeyHex == noiseKeyHex && other.nostrPubHex == nostrPubHex &&
        other.name == name && other.atMs == atMs && other.token.contentEquals(token) && other.viaBluetooth == viaBluetooth
    override fun hashCode() = noiseKeyHex.hashCode()
    /** They scanned my code in person and added me (no link token). */
    val inPerson: Boolean get() = token.all { it == 0.toByte() }
    /** Add back asks "only if you just showed them your code" first: anyone nearby can claim this. */
    val needsConfirm: Boolean get() = inPerson && viaBluetooth
}

/** A request I sent with someone's link, waiting for their yes. */
data class SentInvite(val link: InviteLink, val sentAtMs: Long)

interface InvitePersistence {
    fun loadToken(): Pair<ByteArray, Long>?
    fun saveToken(token: ByteArray, expiresAtSec: Long)
    /** Tokens of links I sent before the current one, until they run out. */
    fun loadOlderTokens(): List<Pair<ByteArray, Long>> = emptyList()
    fun saveOlderTokens(t: List<Pair<ByteArray, Long>>) {}
    fun loadRequests(): List<InviteRequest>
    fun saveRequests(r: List<InviteRequest>)
    fun loadSent(): List<SentInvite>
    fun saveSent(s: List<SentInvite>)
    fun loadDeclined(): Map<String, Long> = emptyMap()
    fun saveDeclined(d: Map<String, Long>) {}
}

/**
 * Invite links and requests. See docs/MOSH_INVITES.md.
 * - My link holds a random token, valid [LINK_VALID_MS]. It is renewed by itself once it has less than [MIN_LEFT_MS]
 *   left; links already sent keep working until they run out. Only [newToken] (Make a new link) stops them early.
 * - A request counts only if its Nostr key is the one that signed it ([senderNostrHex]), it carries
 *   an unexpired token of mine, and it is not from me or from someone already a friend.
 * - An accept counts only if it answers a request I sent with that person's link.
 */
/**
 * The name to save for a friend I already added whose stored name is blank (they were added back
 * before their name arrived), or null to leave it. Placeholder names never overwrite.
 */
fun nameToFill(isFavorite: Boolean, stored: String, incoming: String): String? {
    if (!isFavorite || stored.isNotBlank()) return null
    val name = incoming.trim().take(32)
    return name.takeUnless { it.isEmpty() || it == InviteBook.UNKNOWN_NAME }
}

/** [name] cut at a whole character so it fits a link (a Hindi letter takes three bytes, an emoji four). */
fun fitLabel(name: String): String {
    var n = name
    while (n.toByteArray(Charsets.UTF_8).size > MoshCodec.MAX_LABEL_BYTES) n = n.dropLast(if (n.last().isLowSurrogate()) 2 else 1)
    return n.trim()
}

/**
 * The internet key to keep for someone: while they are my friend it never changes because of a code or link. A friend
 * code is signed only by a key inside itself, so anyone could make one naming my friend's key and their own internet key.
 */
fun nostrKeyToKeep(isFavorite: Boolean, saved: String?, incoming: String): String =
    saved?.takeIf { isFavorite && it.isNotBlank() } ?: incoming

class InviteBook(
    private val clock: () -> Long,
    private val random: (Int) -> ByteArray,
    private val persistence: InvitePersistence? = null,
) {
    private var token: Pair<ByteArray, Long>? = persistence?.loadToken()
    private var older: List<Pair<ByteArray, Long>> = persistence?.loadOlderTokens().orEmpty()
    private val _requests = MutableStateFlow(persistence?.loadRequests().orEmpty())
    val requests: StateFlow<List<InviteRequest>> = _requests.asStateFlow()
    /** Requests I said no to: person and token, to when. Their phone repeats a request, so a no must stick. */
    private val declined = HashMap(persistence?.loadDeclined().orEmpty())
    private val _sent = MutableStateFlow(persistence?.loadSent().orEmpty())
    val sent: StateFlow<List<SentInvite>> = _sent.asStateFlow()

    /** My current link's token and expiry (seconds), made fresh if there is none or it is getting old. */
    @Synchronized
    fun currentToken(): Pair<ByteArray, Long> {
        val t = token
        if (t != null && t.second * 1000 > clock() + MIN_LEFT_MS) return t
        return makeToken(listOfNotNull(t) + older)
    }

    /** A new link, and every link I sent before stops working. */
    @Synchronized
    fun newToken(): Pair<ByteArray, Long> = makeToken(emptyList())

    private fun makeToken(keep: List<Pair<ByteArray, Long>>): Pair<ByteArray, Long> {
        older = keep.filter { it.second * 1000 > clock() }.take(MAX_OLDER)
        persistence?.saveOlderTokens(older)
        val t = random(FriendInvite.TOKEN_BYTES) to (clock() + LINK_VALID_MS) / 1000
        token = t
        persistence?.saveToken(t.first, t.second)
        return t
    }

    /** True if it was kept as a new request (show it; maybe notify). */
    @Synchronized
    fun onRequest(senderNostrHex: String, p: FriendInvite, myNoiseKeyHex: String?, isFriend: (String) -> Boolean): Boolean {
        if (p.kind != FriendInvite.REQUEST || p.nostrPubHex != senderNostrHex) return false
        if ((listOfNotNull(token) + older).none { p.token.contentEquals(it.first) && it.second * 1000 >= clock() }) return false
        if (p.noiseKeyHex == myNoiseKeyHex || isFriend(p.noiseKeyHex) || wasDeclined(p.noiseKeyHex, p.token)) return false
        val old = _requests.value.firstOrNull { it.noiseKeyHex == p.noiseKeyHex }
        val others = _requests.value.filterNot { it.noiseKeyHex == p.noiseKeyHex }
        if (others.size >= MAX_REQUESTS) return false
        set(others + InviteRequest(p.noiseKeyHex, p.nostrPubHex, p.name.trim(), clock(), p.token))
        // New, or it replaces their unnamed "added you" from Bluetooth (which lands first when they're nearby):
        // announce it. A repeat of the same link request stays quiet.
        return old == null || old.inPerson
    }

    /**
     * Someone who scanned my code added me, told over Bluetooth. Counts only if the key it names is the
     * key of the encrypted session it came on ([sessionNoiseKeyHex]): a key claimed over the internet is
     * not proof. Fills in the name of a request made from an older app's favourite note.
     */
    @Synchronized
    fun onAdded(p: FriendInvite, sessionNoiseKeyHex: String, myNoiseKeyHex: String?, isFriend: (String) -> Boolean): Boolean {
        if (p.kind != FriendInvite.ADDED || !p.noiseKeyHex.equals(sessionNoiseKeyHex, ignoreCase = true)) return false
        return putInPerson(p.noiseKeyHex, p.nostrPubHex, p.name.trim(), myNoiseKeyHex, isFriend, replaceName = true, bluetooth = true)
    }

    /**
     * 1.6: someone scanned my friend code and added me over the internet. Only accepted when it is signed by the
     * Nostr key it names and carries a one-time number my own QR code showed ([issued]).
     */
    @Synchronized
    fun onAddedQr(senderNostrHex: String, p: FriendInvite, issued: (ByteArray) -> Boolean, myNoiseKeyHex: String?,
                  isFriend: (String) -> Boolean): Boolean {
        if (p.kind != FriendInvite.ADDED_QR || !p.nostrPubHex.equals(senderNostrHex, ignoreCase = true) || !issued(p.token)) return false
        return putInPerson(p.noiseKeyHex, p.nostrPubHex, p.name.trim(), myNoiseKeyHex, isFriend, replaceName = true)
    }

    /** An older app's "[FAVORITED]" note over Bluetooth from someone I haven't added: a request with no name yet. */
    @Synchronized
    fun onFavoritedNearby(noiseKeyHex: String, nostrPubHex: String, myNoiseKeyHex: String?, isFriend: (String) -> Boolean): Boolean =
        putInPerson(noiseKeyHex, nostrPubHex, UNKNOWN_NAME, myNoiseKeyHex, isFriend, replaceName = false, bluetooth = true)

    private fun putInPerson(noise: String, nostr: String, name: String, me: String?, isFriend: (String) -> Boolean, replaceName: Boolean,
                            bluetooth: Boolean = false): Boolean {
        if (noise == me || isFriend(noise)) return false
        // Bluetooth notes repeat for a day. A new scan of my code (over the internet) is a new request.
        if (bluetooth && wasDeclined(noise, FriendInvite.NO_TOKEN)) return false
        val old = _requests.value.firstOrNull { it.noiseKeyHex == noise }
        val others = _requests.value.filterNot { it.noiseKeyHex == noise }
        if (old == null && others.size >= MAX_REQUESTS) return false
        val keepName = old != null && (!replaceName || name.isBlank())
        val r = InviteRequest(noise, nostr.ifEmpty { old?.nostrPubHex.orEmpty() }, if (keepName) old!!.name else name,
            old?.atMs ?: clock(), old?.token ?: FriendInvite.NO_TOKEN,
            // Proven once (QR) stays proven; a Bluetooth claim alone stays unproven.
            viaBluetooth = if (old == null) bluetooth else old.viaBluetooth && bluetooth)
        if (r != old) set(others + r)
        return old == null
    }

    private val addedSends = HashMap<String, LongArray>()

    /** Whether to tell [noiseKeyHex] again that I added them: every [ADDED_RESEND_MS], for [ADDED_RESEND_FOR_MS]. */
    @Synchronized
    fun addedDue(noiseKeyHex: String): Boolean {
        val s = addedSends[noiseKeyHex] ?: return true
        val now = clock()
        return now - s[0] < ADDED_RESEND_FOR_MS && now - s[1] >= ADDED_RESEND_MS
    }

    @Synchronized
    fun addedSent(noiseKeyHex: String) {
        val now = clock()
        val s = addedSends.getOrPut(noiseKeyHex) { longArrayOf(now, now) }
        s[1] = now
    }

    /** Drop requests from people I have added since (we added each other, so nothing is left to answer). */
    @Synchronized
    fun removeAnswered(isFriend: (String) -> Boolean) {
        val keep = _requests.value.filterNot { isFriend(it.noiseKeyHex) }
        if (keep.size != _requests.value.size) set(keep)
    }

    @Synchronized
    fun removeRequest(noiseKeyHex: String) = set(_requests.value.filterNot { it.noiseKeyHex == noiseKeyHex })

    @Synchronized
    fun decline(r: InviteRequest) {
        val now = clock()
        declined.values.removeAll { now - it >= LINK_VALID_MS }
        declined[declineKey(r.noiseKeyHex, r.token)] = now
        persistence?.saveDeclined(declined)
        removeRequest(r.noiseKeyHex)
    }

    private fun wasDeclined(noise: String, token: ByteArray): Boolean {
        val at = declined[declineKey(noise, token)] ?: return false
        return clock() - at < if (token.all { it == 0.toByte() }) ADDED_RESEND_FOR_MS else LINK_VALID_MS
    }

    private fun declineKey(noise: String, token: ByteArray) = noise.lowercase() + token.joinToString("") { "%02x".format(it) }

    /** I removed or blocked this person: stop asking them, and a late yes from them counts for nothing. */
    @Synchronized
    fun cancelSent(noiseKeyHex: String) {
        val keep = _sent.value.filterNot { it.link.noiseKeyHex.equals(noiseKeyHex, ignoreCase = true) }
        if (keep.size == _sent.value.size) return
        _sent.value = keep
        persistence?.saveSent(keep)
    }

    /** Remembers a request I am sending with [link]. Null if the link is expired or mine. */
    @Synchronized
    fun send(link: InviteLink, myNoiseKeyHex: String?): SentInvite? {
        if (link.expiresAtSec * 1000 < clock() || link.noiseKeyHex == myNoiseKeyHex) return null
        val s = SentInvite(link, clock())
        _sent.value = _sent.value.filterNot { it.link.noiseKeyHex == link.noiseKeyHex }.filter { clock() - it.sentAtMs < LINK_VALID_MS } + s
        persistence?.saveSent(_sent.value)
        return s
    }

    private val lastResent = HashMap<String, Long>()

    /**
     * Requests I sent that are still unanswered and due again. The relay queue lives in memory and the
     * other phone may have been offline, so a request is repeated every [RESEND_MS] until it is
     * accepted or the link runs out. Receivers keep one request per person, so repeats are harmless.
     */
    @Synchronized
    fun dueResends(): List<SentInvite> {
        val now = clock()
        return _sent.value.filter { s ->
            now - s.sentAtMs < LINK_VALID_MS && s.link.expiresAtSec * 1000 > now &&
                now - (lastResent[s.link.noiseKeyHex] ?: s.sentAtMs) >= RESEND_MS
        }.onEach { lastResent[it.link.noiseKeyHex] = now }
    }

    /** The request this accept answers, or null if it answers nothing I sent. The match is removed. */
    @Synchronized
    fun onAccept(senderNostrHex: String, p: FriendInvite): SentInvite? {
        if (p.kind != FriendInvite.ACCEPT || p.nostrPubHex != senderNostrHex) return null
        val match = _sent.value.firstOrNull {
            it.link.nostrPubHex == senderNostrHex && it.link.noiseKeyHex == p.noiseKeyHex &&
                it.link.token.contentEquals(p.token) && clock() - it.sentAtMs < LINK_VALID_MS
        } ?: return null
        _sent.value = _sent.value - match
        persistence?.saveSent(_sent.value)
        return match
    }

    @Synchronized
    fun wipe() {
        token = null
        older = emptyList(); persistence?.saveOlderTokens(older)
        lastResent.clear()
        addedSends.clear()
        declined.clear(); persistence?.saveDeclined(emptyMap())
        set(emptyList())
        _sent.value = emptyList(); persistence?.saveSent(emptyList())
        persistence?.saveToken(ByteArray(0), 0)
    }

    private fun set(r: List<InviteRequest>) { _requests.value = r; persistence?.saveRequests(r) }

    companion object {
        const val LINK_VALID_MS = 7 * 24 * 60 * 60_000L
        /** A link handed out works for at least 6 days (the app says so), so the token is renewed about daily. */
        const val MIN_LEFT_MS = 6 * 24 * 60 * 60_000L
        private const val MAX_OLDER = 8
        const val MAX_REQUESTS = 20
        const val UNKNOWN_NAME = "Someone nearby"
        const val ADDED_RESEND_MS = 10 * 60_000L
        const val ADDED_RESEND_FOR_MS = 24 * 60 * 60_000L
        const val RESEND_MS = 30 * 60_000L
    }
}
