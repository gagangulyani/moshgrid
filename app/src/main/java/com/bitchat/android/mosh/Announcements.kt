package com.bitchat.android.mosh

import com.bitchat.android.nostr.NostrEvent
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Announcements from MoshGrid's maker to everyone (1.6), e.g. "Gates open at 6".
 *
 * A Nostr event (kind 30078, d-tag `moshgrid-announcement`, so the relay keeps only the newest) signed by the
 * maker key built into the app (BuildConfig.MAKER_PUBKEY; empty means off). The app reads it from MoshGrid's own
 * relay and passes it on over Bluetooth to nearby MoshGrid phones, up to [MAX_HOPS] hops; every phone checks the
 * signature itself, so a phone in between can't change or fake one. Content: {"id","text","link"?}.
 * See docs/MOSH_ANNOUNCEMENTS.md.
 */
object Announcements {
    data class Announcement(val id: String, val text: String, val link: String?, val atSec: Long)

    const val KIND = 30078
    const val D_TAG = "moshgrid-announcement"
    const val MAX_TEXT = 280
    const val MAX_AGE_SEC = 24 * 3600L
    const val MAX_HOPS = 3
    private const val SITE = "https://moshgrid.vercel.app/"

    fun unsignedEvent(id: String, text: String, link: String?, atSec: Long, expiresSec: Long, pubkeyHex: String): NostrEvent =
        NostrEvent(pubkey = pubkeyHex, createdAt = atSec.toInt(), kind = KIND,
            tags = listOf(listOf("d", D_TAG), listOf("expiration", expiresSec.toString())),
            content = JsonObject().apply { addProperty("id", id); addProperty("text", text); if (link != null) addProperty("link", link) }.toString())

    /** The announcement in [ev] if the maker signed it and it is still current. Fail-closed. */
    fun parse(ev: NostrEvent, makerPubHex: String, nowSec: Long): Announcement? = runCatching {
        if (makerPubHex.isBlank() || !ev.pubkey.equals(makerPubHex, ignoreCase = true)) return null
        if (ev.kind != KIND || ev.tags.none { it.size >= 2 && it[0] == "d" && it[1] == D_TAG }) return null
        val exp = ev.tags.firstOrNull { it.size >= 2 && it[0] == "expiration" }?.get(1)?.toLongOrNull() ?: return null
        if (exp <= nowSec || nowSec - ev.createdAt > MAX_AGE_SEC || ev.createdAt - nowSec > 600) return null
        if (!ev.isValidSignature()) return null
        val o = JsonParser.parseString(ev.content).asJsonObject
        fun str(k: String) = o.get(k)?.takeIf { it.isJsonPrimitive }?.asString
        val id = str("id")?.takeIf { it.isNotBlank() && it.length <= 64 } ?: return null
        val text = str("text")?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_TEXT } ?: return null
        val link = str("link")?.takeIf { it.isNotBlank() }
        if (link != null && !link.startsWith(SITE)) return null
        Announcement(id, text, link, ev.createdAt.toLong())
    }.getOrNull()

    /** Pass an announcement that has travelled [hops] Bluetooth hops on to nearby phones? */
    fun shouldPassOn(hops: Int): Boolean = hops < MAX_HOPS
}
