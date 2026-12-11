package com.bitchat.android.mesh

import android.content.Context

/**
 * "At a gig" (1.8, W9): a switch the user turns on for a night out. While on, Bluetooth scans without
 * pauses and announces every 20 s, also with the screen off, so friends link up sooner in a crowd.
 * It costs battery, so it ends by itself: 4 hours after it was turned on, or at 15% battery.
 * Pure rules here; [PowerManager] holds the state and applies it.
 */
object AtAGig {
    const val DURATION_MS: Long = 4 * 60 * 60_000L
    const val END_BATTERY_PERCENT: Int = 15
    const val ANNOUNCE_INTERVAL_MS: Long = 20_000L

    enum class End { TIME, BATTERY }

    fun canStart(batteryPercent: Int): Boolean = batteryPercent > END_BATTERY_PERCENT

    fun untilFor(nowMs: Long): Long = nowMs + DURATION_MS

    /** Why the gig ending at [untilMs] is over at [nowMs], or null while it runs (or when none is on). */
    fun ended(untilMs: Long?, nowMs: Long, batteryPercent: Int): End? = when {
        untilMs == null -> null
        nowMs >= untilMs -> End.TIME
        // The clock was set back: never let it run longer than it was turned on for.
        untilMs - nowMs > DURATION_MS -> End.TIME
        batteryPercent <= END_BATTERY_PERCENT -> End.BATTERY
        else -> null
    }
}

/** Where the end time is kept, so a restart of the app keeps the gig. Plain prefs: an end time, nothing more. */
internal object AtAGigStore {
    private const val PREFS = "moshgrid_at_a_gig"
    private const val KEY_UNTIL = "until_ms"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context): Long? = runCatching {
        prefs(context).let { if (it.contains(KEY_UNTIL)) it.getLong(KEY_UNTIL, 0L) else null }
    }.getOrNull()

    fun save(context: Context, untilMs: Long) {
        prefs(context).edit().putLong(KEY_UNTIL, untilMs).apply()
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().commit()
    }
}
