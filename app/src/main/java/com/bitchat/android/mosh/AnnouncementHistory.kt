package com.bitchat.android.mosh

import com.bitchat.android.mosh.SavedJson.list
import com.bitchat.android.mosh.SavedJson.long
import com.bitchat.android.mosh.SavedJson.obj
import com.bitchat.android.mosh.SavedJson.pick
import com.bitchat.android.mosh.SavedJson.str
import com.google.gson.JsonObject

/**
 * Announcements this phone got, for "From MoshGrid" in Chats (1.7.5): newest first, each once, at most
 * [MAX]. Only announcements that passed [Announcements.parse] (the maker's signature) get here.
 */
object AnnouncementHistory {
    const val MAX = 20
    fun add(history: List<Announcements.Announcement>, a: Announcements.Announcement): List<Announcements.Announcement> =
        if (history.any { it.id == a.id }) history else (listOf(a) + history).sortedByDescending { it.atSec }.take(MAX)

    /** Fixed names, not reflection (1.7.11, see [SavedJson]). */
    fun encode(history: List<Announcements.Announcement>): String = SavedJson.array(history.map { a ->
        JsonObject().apply { addProperty("id", a.id); addProperty("text", a.text); a.link?.let { addProperty("link", it) }; addProperty("atSec", a.atSec) }
    }).toString()

    fun decode(json: String?): List<Announcements.Announcement> = SavedJson.parse(json).list { e ->
        val o = e.obj() ?: return@list null
        Announcements.Announcement(
            id = o.pick("id", "a").str()?.takeIf { it.isNotEmpty() } ?: return@list null,
            text = o.pick("text", "b").str()?.takeIf { it.isNotEmpty() } ?: return@list null,
            link = o.pick("link", "c").str(),
            atSec = o.pick("atSec", "d").long() ?: 0L,
        )
    }
}
