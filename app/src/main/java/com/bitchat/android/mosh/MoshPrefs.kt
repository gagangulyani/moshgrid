package com.bitchat.android.mosh

import android.content.Context
import android.content.SharedPreferences

/** User choices for MoshGrid: which networks to use, sharing, monitoring. Asked in onboarding. */
class MoshPrefs(private val prefs: SharedPreferences) {
    var bluetooth: Boolean
        get() = prefs.getBoolean(KEY_BLUETOOTH, true)
        set(v) = prefs.edit().putBoolean(KEY_BLUETOOTH, v).apply()

    /** Internet path (Nostr relays). Unticked means fully offline. */
    var internet: Boolean
        get() = prefs.getBoolean(KEY_INTERNET, true)
        set(v) = prefs.edit().putBoolean(KEY_INTERNET, v).apply()

    /**
     * Crash reports: an explicit yes since 1.7.5 (off until chosen in setup or in You). Installs that finished
     * setup before keep the choice they saved then.
     */
    var monitoringOptIn: Boolean
        get() = prefs.getBoolean(KEY_MONITORING, false)
        set(v) = prefs.edit().putBoolean(KEY_MONITORING, v).apply()

    /** "Help improve MoshGrid" (1.7.5): keep how searches went (in buckets) to improve Find. Off until a yes. */
    var improveOptIn: Boolean
        get() = prefs.getBoolean("improve_opt_in", false)
        set(v) = prefs.edit().putBoolean("improve_opt_in", v).apply()

    /** The stored Find results ([FindResults.Result.line]), oldest first. */
    var findResultLines: List<String>
        get() = prefs.getString("find_results", null)?.split("\n")?.filter { it.isNotBlank() } ?: emptyList()
        set(v) = prefs.edit().putString("find_results", v.joinToString("\n")).apply()

    /** 1.7.6: the user answered "send them to MoshGrid?" (1.7.5's yes said nothing is sent, so it doesn't count). */
    var improveSendAsked: Boolean
        get() = prefs.getBoolean("improve_send_asked", false)
        set(v) = prefs.edit().putBoolean("improve_send_asked", v).apply()

    /** 1.7.6: yes to sending kept Find results to MoshGrid's server. */
    var improveSend: Boolean
        get() = prefs.getBoolean("improve_send", false)
        set(v) = prefs.edit().putBoolean("improve_send", v).apply()

    /** Find results waiting to be sent, oldest first. */
    var improveUnsent: List<String>
        get() = prefs.getString("improve_unsent", null)?.split("\n")?.filter { it.isNotBlank() } ?: emptyList()
        set(v) = prefs.edit().putString("improve_unsent", v.joinToString("\n")).apply()

    /** When the waiting batch goes (0: nothing waiting). */
    var improveSendAtMs: Long
        get() = prefs.getLong("improve_send_at", 0L)
        set(v) = prefs.edit().putLong("improve_send_at", v).apply()

    var shareLocation: Boolean
        get() = prefs.getBoolean(KEY_SHARE_LOCATION, true)
        set(v) = prefs.edit().putBoolean(KEY_SHARE_LOCATION, v).apply()

    /** "Read receipts" (WhatsApp): on by default. Off: none sent, and friends' "seen" shows as delivered. */
    var readReceipts: Boolean
        get() = prefs.getBoolean("read_receipts", true)
        set(v) = prefs.edit().putBoolean("read_receipts", v).apply()

    /** "Let friends ring me" (Friends page). On by default; Help is not affected. */
    var letFriendsRing: Boolean
        get() = prefs.getBoolean("let_friends_ring", true)
        set(v) = prefs.edit().putBoolean("let_friends_ring", v).apply()

    /** The one-line Ring explainer was shown (first bell tap only). */
    var ringExplained: Boolean
        get() = prefs.getBoolean("ring_explained", false)
        set(v) = prefs.edit().putBoolean("ring_explained", v).apply()

    /** Broadcast: the friends left unticked last time (see broadcastPicks). Empty means everyone is ticked. */
    var broadcastUnticked: Set<String>
        get() = prefs.getStringSet(KEY_BROADCAST_UNTICKED, emptySet())?.toSet() ?: emptySet()
        set(v) = prefs.edit().putStringSet(KEY_BROADCAST_UNTICKED, v).apply()

    /** 1.8.2: keep-running rows the person marked done or "my phone doesn't have this" (KeepOn.Row names). */
    var keepOnConfirmed: Set<String>
        get() = prefs.getStringSet("keep_on_confirmed", emptySet())?.toSet() ?: emptySet()
        set(v) = prefs.edit().putStringSet("keep_on_confirmed", v).apply()

    /** 1.8.2: the stop (its last beat) whose "MoshGrid was off" notice was tapped or closed. */
    var stopSeen: Long
        get() = prefs.getLong("stop_seen", 0L)
        set(v) = prefs.edit().putLong("stop_seen", v).apply()

    /** 1.8.2: the last stop (its last beat) told with a phone notification. */
    var stopTold: Long
        get() = prefs.getLong("stop_told", 0L)
        set(v) = prefs.edit().putLong("stop_told", v).apply()

    /** 1.8.2: the keep-running rows were shown once (in set-up, or at the first launch after updating). */
    var keepOnAsked: Boolean
        get() = prefs.getBoolean("keep_on_asked", false)
        set(v) = prefs.edit().putBoolean("keep_on_asked", v).apply()

    /** 1.9 (R5): who gets my meet-up when Meet me here came from a group (peer IDs); null: every friend. */
    var meetAudience: Set<String>?
        get() = if (prefs.contains(KEY_MEET_AUDIENCE)) prefs.getStringSet(KEY_MEET_AUDIENCE, emptySet())?.toSet() else null
        set(v) = if (v == null) prefs.edit().remove(KEY_MEET_AUDIENCE).apply() else prefs.edit().putStringSet(KEY_MEET_AUDIENCE, v).apply()

    /** 1.9 automatic At a gig: the local day its 4-hour budget is counted for, and how much of it is used. */
    var autoGigDay: Long
        get() = prefs.getLong("auto_gig_day", Long.MIN_VALUE)
        set(v) = prefs.edit().putLong("auto_gig_day", v).apply()
    var autoGigUsedMs: Long
        get() = prefs.getLong("auto_gig_used_ms", 0L)
        set(v) = prefs.edit().putLong("auto_gig_used_ms", v).apply()

    /** 1.9 (WhoSees): when "Until 06:00" turns sharing off; 0: until I stop it. */
    var shareUntilMs: Long
        get() = prefs.getLong("share_until_ms", 0L)
        set(v) = prefs.edit().putLong("share_until_ms", v).apply()
    /** 1.9 "Tell me when Jo is nearby" (task 6.8): friends' noise keys, lower case. Local only, wiped. */
    val nearbyWatch: Set<String> get() = prefs.getStringSet("nearby_watch", emptySet())?.toSet() ?: emptySet()
    fun setNearbyWatch(noiseKeyHex: String, on: Boolean) {
        val key = noiseKeyHex.lowercase()
        prefs.edit().putStringSet("nearby_watch", if (on) nearbyWatch + key else nearbyWatch - key).apply()
    }
    /** 1.9 Looking for (8.2): one line per friend looked for ([LookingFor.encode]); stays until Stop. */
    var lookingFor: Set<String>
        get() = prefs.getStringSet("looking_for", emptySet())?.toSet() ?: emptySet()
        set(v) = prefs.edit().putStringSet("looking_for", v).apply()

    var onboardingDone: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_DONE, false)
        set(v) = prefs.edit().putBoolean(KEY_ONBOARDING_DONE, v).apply()

    val offlineOnly: Boolean get() = !internet

    val pausedFriends: Set<String> get() = prefs.getStringSet(KEY_PAUSED, emptySet())?.toSet() ?: emptySet()

    fun setPaused(peerID: String, paused: Boolean) {
        val next = if (paused) pausedFriends + peerID else pausedFriends - peerID
        prefs.edit().putStringSet(KEY_PAUSED, next).apply()
    }

    /** Panic wipe: back to first-run defaults (onboarding shows again). */
    fun clear() { prefs.edit().clear().commit() }

    companion object {
        private const val FILE = "moshgrid_prefs"
        private const val KEY_BLUETOOTH = "bluetooth"
        private const val KEY_INTERNET = "internet"
        private const val KEY_MONITORING = "monitoring_opt_in"
        private const val KEY_SHARE_LOCATION = "share_location"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"
        private const val KEY_PAUSED = "paused_friends"
        private const val KEY_BROADCAST_UNTICKED = "broadcast_unticked"
        private const val KEY_MEET_AUDIENCE = "meet_audience"

        fun of(context: Context) = MoshPrefs(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))
    }
}

fun nostrAllowed(p: MoshPrefs): Boolean = p.internet
/** Crash reports go out only after setup (where the choice is asked), with Internet on and a yes. */
fun sentryAllowed(p: MoshPrefs): Boolean = p.internet && p.monitoringOptIn && p.onboardingDone
