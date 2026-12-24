package com.bitchat.android.mosh

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.bitchat.android.mosh.monitor.StopCause
import com.bitchat.android.mosh.monitor.StopLog
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 1.8.2: a short phone notification about a stop, once per stop, so the person knows without opening MoshGrid.
 * [Kind.WAS_OFF] when the service is back (restarted in the background); [Kind.IS_OFF] when the 15-minute check can't
 * restart it (battery not Unrestricted). Tapping IS_OFF starts the service from the notification, which Android allows
 * even from the background and with location. The bell says the same thing when MoshGrid is open.
 */
object StopAlert {
    enum class Kind { WAS_OFF, IS_OFF }

    const val EXTRA_KEEP_ON = "moshgrid_keep_on"
    private const val CHANNEL = "mosh_status"
    private const val ID = 10_016
    /** A stop is only told right after it ended (or while it lasts): never hours later. */
    private const val FRESH_MS = 10 * 60_000L
    private const val DAY_MS = 24 * 3_600_000L

    /** Tapping WAS_OFF asks the open app for the keep-running rows. */
    val openRequest = MutableStateFlow<Long?>(null)

    /** A stop worth telling: one the phone's settings can prevent, 15 minutes or longer, within a day. The bell uses it too. */
    fun worth(s: StopLog.Stop, nowMs: Long): Boolean =
        s.cause in setOf(StopCause.BATTERY, StopCause.FORCE_STOPPED, StopCause.UNKNOWN) &&
            s.minutes >= Notices.STOP_MINUTES && nowMs - s.lastBeatMs <= DAY_MS

    /** [seen]: the bell notice was tapped or closed; [told]: the last stop already told (its last beat). */
    fun shouldTell(s: StopLog.Stop?, nowMs: Long, seen: Long, told: Long, onScreen: Boolean): Boolean {
        if (s == null || onScreen || s.lastBeatMs == seen || s.lastBeatMs == told || !worth(s, nowMs)) return false
        return nowMs - (s.lastBeatMs + s.minutes * 60_000L) <= FRESH_MS
    }

    fun text(kind: Kind, s: StopLog.Stop): Pair<String, String> = when (kind) {
        Kind.WAS_OFF -> "MoshGrid was stopped for ${duration(s.minutes)}" to "Friends couldn't find you. Tap to fix"
        Kind.IS_OFF -> "MoshGrid is off" to "Friends can't find you. Tap to turn on"
    }

    fun duration(minutes: Long): String = if (minutes < 60) "$minutes min" else "${minutes / 60} h"

    /** Posts the notice if [shouldTell]. Main thread (it reads whether MoshGrid is on screen). */
    fun maybeTell(context: Context, kind: Kind) {
        runCatching {
            if (!MoshRuntime.isInitialised) return
            val prefs = MoshRuntime.prefs
            val s = MoshStartup.stops(context).last()
            val onScreen = androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.currentState
                .isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
            if (!shouldTell(s, System.currentTimeMillis(), prefs.stopSeen, prefs.stopTold, onScreen) || s == null) return
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "MoshGrid on or off", NotificationManager.IMPORTANCE_DEFAULT))
            }
            // Its own channel, not Help's: muting Help alerts mustn't hide this, but muting this channel does.
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return
            val tap = when (kind) {
                Kind.WAS_OFF -> PendingIntent.getActivity(context, ID,
                    Intent(context, com.bitchat.android.MainActivity::class.java).putExtra(EXTRA_KEEP_ON, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                Kind.IS_OFF -> PendingIntent.getForegroundService(context, ID,
                    Intent(context, com.bitchat.android.service.MeshForegroundService::class.java)
                        .setAction(com.bitchat.android.service.MeshForegroundService.ACTION_START),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            }
            val (title, line) = text(kind, s)
            NotificationManagerCompat.from(context).notify(ID, NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(com.bitchat.android.R.drawable.ic_notification)
                .setContentTitle(title).setContentText(line)
                .setContentIntent(tap).setAutoCancel(true)
                // Board NearbyShade: "Fix it" opens the same rows as a tap.
                .apply { if (kind == Kind.WAS_OFF) addAction(0, "Fix it", tap) }.build())
            prefs.stopTold = s.lastBeatMs
            MoshMonitor.event(context, "stop_told_" + kind.name.lowercase())
        }.onFailure { MoshMonitor.failed("stop_tell_failed", it) }
    }

    /** MoshGrid is open: the bell shows it, so the phone notice goes. */
    fun clear(context: Context) { runCatching { NotificationManagerCompat.from(context).cancel(ID) } }
}
