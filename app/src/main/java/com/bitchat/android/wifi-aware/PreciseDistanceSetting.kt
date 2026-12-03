package com.bitchat.android.wifiaware

import android.content.Context

/**
 * Settings → "Precise distance (test)": Wi-Fi RTT distance on the Finding page. Off by default until it has been
 * checked on real phones (plan revision 6, rule S3). Applying it turns [WifiAwareController]'s kill switch.
 */
object PreciseDistanceSetting {
    private const val PREFS = "mosh_find"
    private const val KEY = "precise_distance"

    fun isOn(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun set(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
    }
}
