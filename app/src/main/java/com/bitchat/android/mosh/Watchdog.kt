package com.bitchat.android.mosh

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock

/**
 * 1.8.2: restarts the mesh service when Android killed it. An alarm every 15 minutes that also fires while the
 * phone sleeps (setAndAllowWhileIdle; in Doze Android may space it out further). Android lets an app start a
 * foreground service from the background only with an exemption (Android 12+); the one used here is battery
 * Unrestricted, which set-up asks for. The start is always tried (Android 8-11 allow it, and app start tries it too):
 * when Android refuses, the person gets "MoshGrid is off" with a tap that starts it, and once that stop was long enough
 * to tell, the checks stop until MoshGrid is opened, so a phone that can't be helped isn't woken every 15 minutes.
 * A restart from the background gets no location: the service then posts "Tap to keep sharing your location".
 * Force stop cancels the alarm too.
 */
object Watchdog {
    const val INTERVAL_MS = 15 * 60_000L
    private const val REQUEST = 10_015

    fun shouldStart(setUp: Boolean, turnedOff: Boolean, running: Boolean): Boolean = setUp && !turnedOff && !running

    /** After a check: arm the next one unless Android refused the start and the stop is long enough to have been told. */
    fun keepChecking(started: Boolean, stopMinutes: Long?): Boolean =
        started || stopMinutes == null || stopMinutes < Notices.STOP_MINUTES

    private fun intent(context: Context) = PendingIntent.getBroadcast(context, REQUEST,
        Intent(context, com.bitchat.android.service.WatchdogReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** No more checks until MoshGrid starts again (app start, service start or boot arm it). */
    fun cancel(context: Context) {
        runCatching { context.getSystemService(AlarmManager::class.java)?.cancel(intent(context)) }
    }

    /**
     * Sets the next check. Called at app start, boot, service start and by each check. Not before set-up or while
     * turned off: it would wake the phone for nothing. Finishing set-up and Turn on start the service, which arms it.
     */
    fun arm(context: Context) {
        if (!(MoshRuntime.isInitialised && MoshRuntime.prefs.onboardingDone) || TurnOff.isOff(context)) return
        runCatching {
            val am = context.getSystemService(AlarmManager::class.java) ?: return
            val pi = intent(context)
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + INTERVAL_MS, pi)
        }.onFailure { MoshMonitor.failed("watchdog_arm_failed", it) }
    }
}
