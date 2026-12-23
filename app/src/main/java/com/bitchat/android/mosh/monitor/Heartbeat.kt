package com.bitchat.android.mosh.monitor

import android.app.ApplicationExitInfo
import java.io.File

/**
 * The mesh service writes a timestamp every minute. On the next start, a gap longer than
 * [GAP_THRESHOLD_MS] means the service was frozen or killed: the user was unreachable.
 */
class Heartbeat(private val file: File, private val clock: () -> Long = System::currentTimeMillis) {
    fun beat() {
        runCatching { file.parentFile?.mkdirs(); file.writeText(clock().toString()) }
    }

    /** A stop the person chose (Quit, or background off): the next start must not report a gap. */
    fun clear() { file.delete() }

    fun lastBeatMs(): Long? = runCatching { file.readText().trim().toLong() }.getOrNull()

    fun gapOnStartMs(): Long? {
        val last = lastBeatMs() ?: return null
        val gap = clock() - last
        return gap.takeIf { it > GAP_THRESHOLD_MS }
    }

    companion object {
        const val GAP_THRESHOLD_MS = 180_000L
        const val BEAT_INTERVAL_MS = 60_000L
    }
}

/** Why MoshGrid was not running, as the app explains it. [ours] means it is our bug: offer to report it. */
enum class StopCause(val ours: Boolean) {
    PHONE_RESTARTED(false), UPDATED(false), BATTERY(false), FORCE_STOPPED(false), PERMISSION_CHANGED(false),
    CRASHED(true), FROZE(true), UNKNOWN(true),
}

/**
 * The cause of a gap in the heartbeat. A phone restart leaves no exit record for that gap, so it is
 * detected from the boot time: the phone booted after our last beat. [exitReason] is the latest
 * ApplicationExitInfo reason (Android 11+), null when Android gives none.
 */
fun stopCause(exitReason: Int?, lastBeatMs: Long?, bootedAtMs: Long, updatedAtMs: Long? = null): StopCause = when {
    lastBeatMs != null && bootedAtMs > lastBeatMs -> StopCause.PHONE_RESTARTED
    // Before Android 14 an update was reported as "user requested", like a force stop: the install time says which.
    lastBeatMs != null && updatedAtMs != null && updatedAtMs > lastBeatMs -> StopCause.UPDATED
    exitReason == null -> StopCause.UNKNOWN
    else -> when (exitReason) {
        ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE,
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> StopCause.CRASHED
        ApplicationExitInfo.REASON_ANR -> StopCause.FROZE
        ApplicationExitInfo.REASON_LOW_MEMORY, ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
        ApplicationExitInfo.REASON_FREEZER, ApplicationExitInfo.REASON_SIGNALED, ApplicationExitInfo.REASON_OTHER -> StopCause.BATTERY
        ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED -> StopCause.FORCE_STOPPED
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> StopCause.PERMISSION_CHANGED
        ApplicationExitInfo.REASON_PACKAGE_UPDATED, ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> StopCause.UPDATED
        else -> StopCause.UNKNOWN
    }
}

/** Gaps worth a report: our own faults, and Android killing the app (the festival risk). Not restarts, updates or the person's own stops. */
fun shouldReportStop(cause: StopCause): Boolean = cause.ours || cause == StopCause.BATTERY

/** Report text: an event name per cause plus the minutes, in the form [Scrubber] lets through. */
fun stopReportText(cause: StopCause, minutes: Int): String = "app_stopped_${cause.name.lowercase()} $minutes"

/**
 * The exit that ended a gap: the first one after the last beat. The newest record can be a later one, for example a
 * process the 15-minute check woke and Android cleared again. [exits]: time to reason, in any order.
 */
fun exitAfter(exits: List<Pair<Long, Int>>, lastBeatMs: Long?): Int? =
    lastBeatMs?.let { last -> exits.filter { it.first >= last }.minByOrNull { it.first }?.second }

/**
 * 1.8.2: the last stop, kept on disk. The app is now woken every 15 minutes, and each wake starts the app again: without
 * this, one stop would be reported once per wake. It also keeps "MoshGrid was off" in the bell after a restart.
 */
class StopLog(private val file: File) {
    data class Stop(val lastBeatMs: Long, val minutes: Long, val cause: StopCause)

    fun save(s: Stop) {
        runCatching { file.parentFile?.mkdirs(); file.writeText("${s.lastBeatMs} ${s.minutes} ${s.cause.name}") }
    }

    /**
     * Saves a stop. True when it is a new one (report it). The same stop seen again later (the app was woken while
     * MoshGrid stayed off) only grows its length: the first wake can come minutes into a stop that lasts hours.
     */
    fun record(lastBeatMs: Long, minutes: Long, cause: () -> StopCause): Boolean {
        val saved = last()
        if (saved != null && saved.lastBeatMs == lastBeatMs) {
            if (minutes > saved.minutes) save(saved.copy(minutes = minutes))
            return false
        }
        save(Stop(lastBeatMs, minutes, cause()))
        return true
    }

    fun last(): Stop? = runCatching {
        val p = file.readText().trim().split(' ')
        Stop(p[0].toLong(), p[1].toLong(), StopCause.valueOf(p[2]))
    }.getOrNull()
}
