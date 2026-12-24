package com.bitchat.android.mesh

import android.content.Context

/**
 * "At a gig" (1.8, W9; automatic since 1.9, see [AutoGig]): while on, Bluetooth scans without pauses and announces
 * every 20 s, also with the screen off, so friends link up sooner in a crowd. It costs battery: 4 hours a day at most,
 * and never at 15% battery or less. [PowerManager] applies it.
 */
object AtAGig {
    const val DURATION_MS: Long = 4 * 60 * 60_000L
    const val END_BATTERY_PERCENT: Int = 15
    const val ANNOUNCE_INTERVAL_MS: Long = 20_000L

    fun canStart(batteryPercent: Int): Boolean = batteryPercent > END_BATTERY_PERCENT
}

/** Where 1.8's switch kept its end time. 1.9 only reads it to clear it once ([AutoGig.clearOldSwitch]). */
internal object AtAGigStore {
    private const val PREFS = "moshgrid_at_a_gig"
    private const val KEY_UNTIL = "until_ms"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context): Long? = runCatching {
        prefs(context).let { if (it.contains(KEY_UNTIL)) it.getLong(KEY_UNTIL, 0L) else null }
    }.getOrNull()

    fun clear(context: Context) {
        prefs(context).edit().clear().commit()
    }
}
