package com.bitchat.android.mosh

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/**
 * 1.9 "Who can see me" (board WhoSees): share where I am until I stop, or until 06:00. At the time only sharing goes
 * off ([MoshPrefs.shareLocation]); the location reader keeps going, because my own position feeds Help, Find and
 * staying put. Checked on every fix, every minute in the service, at service start and when the app opens. Pure.
 */
object ShareUntil {
    private val SIX: LocalTime = LocalTime.of(6, 0)

    /** The next 06:00 on this phone's clock, strictly after [nowMs]. */
    fun nextSix(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        val today = now.toLocalDate().atTime(SIX).atZone(zone)
        return (if (today.isAfter(now)) today else now.toLocalDate().plusDays(1).atTime(SIX).atZone(zone)).toInstant().toEpochMilli()
    }

    /** "Until 06:00": sharing on, and off again at the next 06:00. */
    fun untilSix(p: MoshPrefs, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()) {
        p.shareLocation = true
        p.shareUntilMs = nextSix(nowMs, zone)
    }

    /** "Until I stop". */
    fun untilIStop(p: MoshPrefs) { p.shareUntilMs = 0L }

    /** The switch: off by hand also forgets the time, so it can't switch anything later. */
    fun setSharing(p: MoshPrefs, on: Boolean) {
        p.shareLocation = on
        if (!on) p.shareUntilMs = 0L
    }

    /** At or after the time: sharing goes off and the time is forgotten. True when it just went off. */
    fun check(p: MoshPrefs, nowMs: Long): Boolean {
        val until = p.shareUntilMs
        if (until <= 0L || nowMs < until) return false
        p.shareLocation = false
        p.shareUntilMs = 0L
        return true
    }

    fun label(): String = "Until 06:00"
}
