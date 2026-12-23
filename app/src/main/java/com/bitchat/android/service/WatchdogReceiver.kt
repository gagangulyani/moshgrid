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
        if (Watchdog.shouldStart(setUp, TurnOff.isOff(app), KeepRunning.unrestricted(app), MeshForegroundService.running)) {
            com.bitchat.android.mosh.MoshMonitor.event(app, "watchdog_restart")
            MeshForegroundService.start(app)
        }
    }
}
