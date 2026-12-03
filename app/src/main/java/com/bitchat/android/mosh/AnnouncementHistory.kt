package com.bitchat.android.mosh

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/**
 * Announcements this phone got, for "From MoshGrid" in Chats (1.7.5): newest first, each once, at most
 * [MAX]. Only announcements that passed [Announcements.parse] (the maker's signature) get here.
 */
object AnnouncementHistory {
    const val MAX = 20
    private val gson = Gson()

    fun add(history: List<Announcements.Announcement>, a: Announcements.Announcement): List<Announcements.Announcement> =
        if (history.any { it.id == a.id }) history else (listOf(a) + history).sortedByDescending { it.atSec }.take(MAX)

    fun encode(history: List<Announcements.Announcement>): String = gson.toJson(history)

    fun decode(json: String?): List<Announcements.Announcement> = if (json == null) emptyList() else runCatching {
        gson.fromJson<List<Announcements.Announcement>>(json, object : TypeToken<List<Announcements.Announcement>>() {}.type)
            ?.filter { it.id.isNotEmpty() && it.text.isNotEmpty() } ?: emptyList()
    }.getOrDefault(emptyList())
}
