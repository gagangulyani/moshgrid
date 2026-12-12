package com.bitchat.android.mosh

import com.bitchat.android.nostr.NostrEvent
import java.util.Random

/**
 * Short invite links, made by 1.6 to 1.8.0 and only opened since (1.8.1 shares the whole invite): `https://moshgrid.vercel.app/add#K7QX2M9P` instead of ~160 characters.
 * The full invite (exactly what a long link holds: name, public keys, token, expiry) waits on MoshGrid's own
 * relay as a Nostr event (kind [KIND], d-tag `moshgrid-invite:<code>`, NIP-40 expiration) for [LIFE_SEC].
 * The code stays after '#', so the website never sees it. See docs/MOSH_INVITES.md.
 */
object ShortLinks {
    /** No 0/O or 1/I: easy to read out. 32 symbols, 8 of them: 40 bits. */
    const val ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
    const val LENGTH = 8
    const val KIND = 30078
    /** The relay deletes events older than 4 days; the link says so. */
    const val LIFE_SEC = 4 * 24 * 3600L
    private const val D_PREFIX = "moshgrid-invite:"

    fun newCode(random: Random = java.security.SecureRandom()): String =
        (1..LENGTH).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")

    fun url(code: String): String = InviteLink.PREFIX + code

    /** The code from a short link, a moshgrid:// link or a bare code; null for anything else (a long link too). */
    fun parse(text: String): String? {
        val code = text.trim().substringAfter('#', text.trim()).trim().uppercase()
        return code.takeIf { it.length == LENGTH && it.all { c -> c in ALPHABET } }
    }

    fun dTag(code: String) = D_PREFIX + code

    fun unsignedEvent(code: String, link: InviteLink, nowSec: Long, pubkeyHex: String): NostrEvent =
        NostrEvent(pubkey = pubkeyHex, createdAt = nowSec.toInt(), kind = KIND,
            tags = listOf(listOf("d", dTag(code)), listOf("expiration", (nowSec + LIFE_SEC).toString())),
            content = link.encode())

    /** The invite in [ev] if it is the one for [code] and hasn't expired. Fail-closed. */
    fun fromEvent(ev: NostrEvent, code: String, nowSec: Long): InviteLink? {
        if (ev.kind != KIND || ev.tags.none { it.size >= 2 && it[0] == "d" && it[1] == dTag(code) }) return null
        val exp = ev.tags.firstOrNull { it.size >= 2 && it[0] == "expiration" }?.get(1)?.toLongOrNull() ?: return null
        if (exp < nowSec || exp - ev.createdAt > LIFE_SEC + 60) return null
        return InviteLink.parse(ev.content)
    }

    /**
     * The invite for [code] among what the relay returned. The event must be signed by the invite's own Nostr
     * key (so nobody can put someone else's keys behind a code), and every valid answer must be the same invite;
     * two different ones means someone is squatting the code: refuse.
     */
    fun pick(events: List<NostrEvent>, code: String, nowSec: Long): InviteLink? {
        val found = events.mapNotNull { ev -> fromEvent(ev, code, nowSec)?.takeIf { it.nostrPubHex.equals(ev.pubkey, ignoreCase = true) } }
        return found.distinct().singleOrNull()
    }
}
