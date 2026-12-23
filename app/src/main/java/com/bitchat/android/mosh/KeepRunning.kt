package com.bitchat.android.mosh

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.bitchat.android.BuildConfig

/**
 * 1.8.1: every phone setting that decides if MoshGrid keeps running, and the screen that changes it. Android lets an app
 * ask for the first; the other two it can only open. Makers' own switches (Xiaomi's Autostart, Samsung's sleeping apps)
 * can't be read or asked for at all: [BatteryGuide] gives the steps.
 */
object KeepRunning {
    /** True once Android lets MoshGrid off battery saving. */
    fun unrestricted(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

    /** Battery set to "Restricted": Android stops the background service (Android 9 and newer). */
    fun backgroundOff(context: Context): Boolean = Build.VERSION.SDK_INT >= 28 &&
        context.getSystemService(ActivityManager::class.java)?.isBackgroundRestricted == true

    /** Android will take the permissions back after months unopened (Android 11 and newer). */
    fun losesPermissions(context: Context): Boolean = Build.VERSION.SDK_INT >= 30 && !context.packageManager.isAutoRevokeWhitelisted

    /** Android's own yes or no box. The Play build may not ask, so it opens the list instead. */
    fun askBattery(context: Context) {
        val list = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + context.packageName))
        if (!open(context, if (BuildConfig.PLAY_STORE) list else direct)) open(context, list)
    }

    /** MoshGrid's page in the phone's settings: Battery is on it, and the switch about unused apps (on Android 11 one step in, under Permissions). */
    fun openAppSettings(context: Context) {
        open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)))
    }

    /** The phone's battery page (Samsung keeps its sleeping-apps lists there); MoshGrid's page when there is none. */
    fun openBatterySettings(context: Context) {
        if (!open(context, Intent(Intent.ACTION_POWER_USAGE_SUMMARY))) openAppSettings(context)
    }

    private fun open(context: Context, intent: Intent): Boolean =
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { MoshMonitor.failed("settings_open_failed", it) }.isSuccess
}
