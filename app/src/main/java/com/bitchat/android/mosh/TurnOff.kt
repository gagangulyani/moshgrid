package com.bitchat.android.mosh

import android.content.Context
import android.content.Intent

/** What "Turn off MoshGrid" saved: off or on, and since when. Pure, so the rules are testable. */
data class TurnOffState(val off: Boolean = false, val offSinceMs: Long? = null) {
    /** Turning off twice keeps the first time, so the outbox pause covers the whole time off. */
    fun turnedOff(nowMs: Long): TurnOffState = if (off) this else TurnOffState(off = true, offSinceMs = nowMs)

    fun turnedOn(): TurnOffState = TurnOffState()

    /** How long it has been off, for pausing the outbox's 24 h clock. 0 when on or the clock went back. */
    fun offForMs(nowMs: Long): Long = if (!off || offSinceMs == null) 0L else (nowMs - offSinceMs).coerceAtLeast(0L)
}

/**
 * "Turn off MoshGrid": a saved switch read first by every path that starts MoshGrid (app start,
 * boot, app update, notification actions). While off nothing runs: no Bluetooth, no relay, no service,
 * no outbox, no Find or Help. Only opening MoshGrid and tapping "Turn on" turns it back on.
 * Plain prefs (not secret), written synchronously because the process is killed right after.
 */
object TurnOff {
    /** On MainActivity's intent: open on the "Turn off MoshGrid?" sheet (the notification's Turn off). */
    const val EXTRA_ASK_TURN_OFF = "moshgrid_ask_turn_off"
    private const val PREFS = "moshgrid_turn_off"
    private const val KEY_OFF = "off"
    private const val KEY_SINCE = "off_since_ms"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun state(context: Context): TurnOffState {
        val p = prefs(context)
        return TurnOffState(p.getBoolean(KEY_OFF, false), if (p.contains(KEY_SINCE)) p.getLong(KEY_SINCE, 0L) else null)
    }

    fun isOff(context: Context): Boolean = runCatching { state(context).off }.getOrDefault(false)

    /** Saves "off". True once it is on disk. */
    fun markOff(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val s = state(context).turnedOff(nowMs)
        return prefs(context).edit().putBoolean(KEY_OFF, true).putLong(KEY_SINCE, s.offSinceMs ?: nowMs).commit()
    }

    /** Saves "on" and returns how long it was off. */
    fun markOn(context: Context, nowMs: Long = System.currentTimeMillis()): Long {
        val offFor = state(context).offForMs(nowMs)
        clear(context)
        return offFor
    }

    /** Erase everything / panic wipe. */
    fun clear(context: Context) {
        prefs(context).edit().clear().commit()
    }

    /**
     * Turn MoshGrid off: save the switch, clear every MoshGrid notification, then the mesh service's
     * full shutdown (Bluetooth, Wi-Fi Aware, relays, the open screens) and kill the process.
     */
    fun turnOff(context: Context) {
        val app = context.applicationContext
        markOff(app)
        // Off means off: turning back on later doesn't bring back the battery-hungry "At a gig".
        runCatching { com.bitchat.android.mesh.PowerManager.endAtAGig(app, count = true) }
        runCatching { androidx.core.app.NotificationManagerCompat.from(app).cancelAll() }
        val quit = Intent(app, com.bitchat.android.service.MeshForegroundService::class.java)
            .setAction(com.bitchat.android.service.MeshForegroundService.ACTION_QUIT)
        runCatching { app.startService(quit) }.onFailure {
            // No service to stop it (Android refused the start): kill the process here.
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }

    /**
     * Turn MoshGrid on from the "MoshGrid is off" screen: clear the switch and give saved messages (and my waiting
     * deletes) back the time spent off (off the main thread: the outbox is in encrypted storage). The caller then starts
     * what app start skipped ([com.bitchat.android.BitchatApplication.startRadios]) and recreates the screen.
     */
    fun turnOn(context: Context) {
        val offFor = markOn(context)
        runCatching { com.bitchat.android.services.MessageRouter.extendSavedDeadlines(context.applicationContext, offFor) }
            .onFailure { MoshMonitor.failed("turn_on_outbox_failed", it) }
        runCatching { com.bitchat.android.services.MessageDeletes.extendSavedDeadlines(context.applicationContext, offFor) }
            .onFailure { MoshMonitor.failed("turn_on_deletes_failed", it) }
    }
}
