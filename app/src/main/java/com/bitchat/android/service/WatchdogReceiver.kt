package com.bitchat.android.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.bitchat.android.mosh.MoshRuntime
import com.bitchat.android.mosh.TurnOff
import com.bitchat.android.mosh.Watchdog

/** The 15-minute check: see [Watchdog]. */
class WatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        Watchdog.arm(app)
        val setUp = MoshRuntime.isInitialised && MoshRuntime.prefs.onboardingDone
        if (!Watchdog.shouldStart(setUp, TurnOff.isOff(app), MeshForegroundService.running)) return
        // Always tried: allowed on Android 8-11 and with battery Unrestricted. Only a refused start means "is off"
        // (app start may already have started it in this process; a second start is harmless).
        val started = MeshForegroundService.start(app)
        if (started) {
            com.bitchat.android.mosh.MoshMonitor.event(app, "watchdog_restart")
            return
        }
        // The process may have stayed alive since the stop: bring its length up to date, then tell the person.
        com.bitchat.android.mosh.MoshStartup.noteGap(app)
        com.bitchat.android.mosh.StopAlert.maybeTell(app, com.bitchat.android.mosh.StopAlert.Kind.IS_OFF)
        // Only this stop (the one since the last beat) counts, never an older saved one.
        val lastBeat = com.bitchat.android.mosh.MoshStartup.heartbeat(app).lastBeatMs()
        val stop = com.bitchat.android.mosh.MoshStartup.stops(app).last()?.takeIf { it.lastBeatMs == lastBeat }
        if (!Watchdog.keepChecking(false, stop?.minutes)) Watchdog.cancel(app)
    }
}
