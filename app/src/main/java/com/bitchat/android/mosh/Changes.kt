package com.bitchat.android.mosh

import android.content.Context
import com.google.gson.JsonParser

/**
 * What each version brought (1.6). One list, app/src/main/assets/changes.json, newest first: the app's
 * "What's new" pop-up and About read it, website/build.py turns it into /changes and puts the newest
 * highlights in version.json (the update prompt shows them). Add an entry with every release.
 */
object Changes {
    data class Version(val version: String, val date: String, val highlights: List<String>, val details: List<String>)

    const val HISTORY_URL = "https://moshgrid.vercel.app/changes"

    fun parse(json: String): List<Version> = runCatching {
        JsonParser.parseString(json).asJsonObject.getAsJsonArray("versions").map { e ->
            val o = e.asJsonObject
            fun list(k: String) = o.getAsJsonArray(k)?.map { it.asString } ?: emptyList()
            Version(o.get("version").asString, o.get("date")?.asString.orEmpty(), list("highlights").take(5), list("details"))
        }
    }.getOrDefault(emptyList())

    fun find(all: List<Version>, versionName: String): Version? = all.firstOrNull { it.version == plain(versionName) }

    /** The pop-up after an update: only when an older version ran before (not on a fresh install). */
    fun showAfterUpdate(lastSeen: String?, current: String): Boolean = lastSeen != null && lastSeen != plain(current)

    /** 1.9: the version whose "What's new" row shows in Notifications until opened; null on a fresh install. */
    fun whatsNew(lastSeen: String?, current: String): String? = if (showAfterUpdate(lastSeen, current)) plain(current) else null

    fun plain(versionName: String) = versionName.substringBefore('-')

    fun load(context: Context): List<Version> =
        runCatching { context.assets.open("changes.json").bufferedReader().use { parse(it.readText()) } }.getOrDefault(emptyList())
}
