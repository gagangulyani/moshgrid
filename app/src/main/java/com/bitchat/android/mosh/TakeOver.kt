package com.bitchat.android.mosh

import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/**
 * A friend's ring or Alert takes over the screen, like an incoming call: the notification carries a
 * full-screen intent (Android opens [com.bitchat.android.ui.mosh.AlertScreenActivity] on the lock screen
 * or when the screen is off), and while the phone is unlocked the screen is opened directly when
 * MoshGrid is in front or the user allowed "over other apps".
 */
object TakeOver {
    const val EXTRA_KIND = "moshgrid_takeover_kind"
    const val EXTRA_PEER = "moshgrid_takeover_peer"
    const val KIND_RING = "ring"
    const val KIND_HELP = "help"

    /** Does [incoming] take the screen from what is [showing]? An Alert outranks a ring, and stays until handled. */
    fun replaces(showing: String?, incoming: String): Boolean =
        showing == null || (showing == KIND_RING && incoming == KIND_HELP) || (showing == KIND_RING && incoming == KIND_RING)

    /** Open the screen now (not only through the notification)? Never over the lock screen this way. */
    fun openDirectly(locked: Boolean, appInFront: Boolean, canDrawOverApps: Boolean): Boolean =
        !locked && (appInFront || canDrawOverApps)

    fun intent(context: Context, kind: String, peer: String?): Intent =
        Intent(context, com.bitchat.android.ui.mosh.AlertScreenActivity::class.java)
            .putExtra(EXTRA_KIND, kind).putExtra(EXTRA_PEER, peer)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)

    fun pending(context: Context, kind: String, peer: String?, requestCode: Int): PendingIntent =
        PendingIntent.getActivity(context, requestCode, intent(context, kind, peer),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Android 14+ may refuse full-screen alerts for this app; the user can allow them in Settings. */
    fun canFullScreen(context: Context): Boolean =
        android.os.Build.VERSION.SDK_INT < 34 ||
            context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() != false

    /** A working internet connection right now (not just the Internet switch). */
    fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun canDrawOverApps(context: Context): Boolean = android.provider.Settings.canDrawOverlays(context)

    /** After posting the loud notification: open the screen directly when Android allows it. */
    fun maybeOpen(context: Context, kind: String, peer: String?) {
        val locked = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        val front = androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.currentState
            .isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
        if (!openDirectly(locked, front, canDrawOverApps(context))) return
        runCatching { context.startActivity(intent(context, kind, peer)) }
            .onFailure { MoshMonitor.failed("takeover_open_failed", it) }
    }

    fun fullScreenSettings(context: Context): Intent =
        Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
            android.net.Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun overAppsSettings(context: Context): Intent =
        Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            android.net.Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
