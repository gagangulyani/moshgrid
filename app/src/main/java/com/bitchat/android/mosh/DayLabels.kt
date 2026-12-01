package com.bitchat.android.mosh

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Day labels for chat dividers, like WhatsApp: "Today", "Yesterday", a weekday name for the last
 * week, then a date ("3 June", with the year when it is not this year). Days split at the phone's
 * local midnight.
 */
object DayLabels {
    private const val DAY_MS = 86_400_000L

    /** Local calendar day number, so two instants compare by the phone's midnight. */
    private fun dayNumber(ms: Long, zone: TimeZone): Long = Math.floorDiv(ms + zone.getOffset(ms), DAY_MS)

    fun sameDay(aMs: Long, bMs: Long, zone: TimeZone = TimeZone.getDefault()): Boolean =
        dayNumber(aMs, zone) == dayNumber(bMs, zone)

    fun label(
        atMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        zone: TimeZone = TimeZone.getDefault(),
        locale: Locale = Locale.getDefault(),
    ): String {
        val daysAgo = dayNumber(nowMs, zone) - dayNumber(atMs, zone)
        fun format(pattern: String) = SimpleDateFormat(pattern, locale).apply { timeZone = zone }.format(Date(atMs))
        val year = { ms: Long -> Calendar.getInstance(zone, locale).apply { timeInMillis = ms }.get(Calendar.YEAR) }
        return when {
            daysAgo <= 0 -> "Today"
            daysAgo == 1L -> "Yesterday"
            daysAgo < 7 -> format("EEEE")
            year(atMs) == year(nowMs) -> format("d MMMM")
            else -> format("d MMMM yyyy")
        }
    }
}
