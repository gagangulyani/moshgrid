package com.bitchat.android.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.bitchat.android.mosh.KeepRunning
import com.bitchat.android.mosh.MoshRuntime
import com.bitchat.android.mosh.TurnOff
import com.bitchat.android.mosh.Watchdog

/** The 15-minute check: see [Watchdog]. */
class WatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        Watchdog.arm(app)
        val setUp = MoshRuntime.isInitialised && MoshRuntime.prefs.onboardingDone
        val off = TurnOff.isOff(app)
        val unrestricted = KeepRunning.unrestricted(app)
        if (Watchdog.shouldStart(setUp, off, unrestricted, MeshForegroundService.running)) {
            com.bitchat.android.mosh.MoshMonitor.event(app, "watchdog_restart")
            MeshForegroundService.start(app)
        } else if (setUp && !off && !unrestricted && !MeshForegroundService.running) {
            // Android won't let this check restart it: the person can, with one tap on the notice. The process may have
            // stayed alive since the stop, so bring its length up to date first.
            com.bitchat.android.mosh.MoshStartup.noteGap(app)
            com.bitchat.android.mosh.StopAlert.maybeTell(app, com.bitchat.android.mosh.StopAlert.Kind.IS_OFF)
        }
    }
}
