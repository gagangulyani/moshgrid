package com.bitchat.android.wifiaware

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.rtt.WifiRttManager
import android.os.Build
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat

/** Whether this phone can range to a friend over Wi-Fi RTT (close-range Find). */
object RttSupport {
    data class Status(
        val feature: Boolean,
        val available: Boolean,
        val locationOn: Boolean,
        val permitted: Boolean,
    ) {
        val usable: Boolean get() = reason == null

        /** Why ranging can't run now, first blocker first, or null when it can. */
        val reason: Reason?
            get() = when {
                !feature -> Reason.NoFeature
                !permitted -> Reason.NoPermission
                !locationOn -> Reason.LocationOff
                !available -> Reason.WifiOrRttOff
                else -> null
            }
    }

    /** Why Wi-Fi RTT ranging is unavailable, so the UI can say e.g. "location is off". */
    enum class Reason { NoFeature, NoPermission, LocationOff, WifiOrRttOff }

    /** Stable: Android 9+ and the phone declares Wi-Fi RTT. */
    fun hasFeature(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            runCatching { context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_RTT) }.getOrDefault(false)

    fun evaluate(context: Context): Status = evaluate(context, ::systemRttAvailable)

    @VisibleForTesting
    internal fun evaluate(context: Context, rttAvailable: (Context) -> Boolean): Status {
        val ctx = context.applicationContext
        val feature = hasFeature(ctx)
        return Status(
            feature = feature,
            available = feature && runCatching { rttAvailable(ctx) }.getOrDefault(false),
            locationOn = runCatching {
                ctx.getSystemService(LocationManager::class.java)?.let(LocationManagerCompat::isLocationEnabled) == true
            }.getOrDefault(false),
            permitted = ContextCompat.checkSelfPermission(ctx, rangingPermission(Build.VERSION.SDK_INT)) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }

    /** The runtime permission Wi-Fi RTT ranging needs on [sdk]. */
    fun rangingPermission(sdk: Int): String =
        if (sdk >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.NEARBY_WIFI_DEVICES
        else Manifest.permission.ACCESS_FINE_LOCATION

    private fun systemRttAvailable(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            ctx.getSystemService(WifiRttManager::class.java)?.isAvailable == true
}
