package com.bitchat.android.mosh

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock

/**
 * 1.8.2: restarts the mesh service when Android killed it. An alarm every 15 minutes that also fires while the
 * phone sleeps (setAndAllowWhileIdle; in Doze Android may space it out further). Android lets an app start a
 * foreground service from the background only with an exemption; the one used here is battery Unrestricted, which
 * set-up asks for. Without it the start would be refused, so it isn't tried. A restart from the background gets no
 * location: the service then posts "Tap to keep sharing your location". Force stop cancels the alarm too.
 */
object Watchdog {
    const val INTERVAL_MS = 15 * 60_000L
    private const val REQUEST = 10_015

    fun shouldStart(setUp: Boolean, turnedOff: Boolean, unrestricted: Boolean, running: Boolean): Boolean =
        setUp && !turnedOff && unrestricted && !running

    /**
     * Sets the next check. Called at app start, boot, service start and by each check. Not before set-up or while
     * turned off: it would wake the phone for nothing. Finishing set-up and Turn on start the service, which arms it.
     */
    fun arm(context: Context) {
        if (!(MoshRuntime.isInitialised && MoshRuntime.prefs.onboardingDone) || TurnOff.isOff(context)) return
        runCatching {
            val am = context.getSystemService(AlarmManager::class.java) ?: return
            val pi = PendingIntent.getBroadcast(context, REQUEST,
                Intent(context, com.bitchat.android.service.WatchdogReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + INTERVAL_MS, pi)
        }.onFailure { MoshMonitor.failed("watchdog_arm_failed", it) }
    }
}
