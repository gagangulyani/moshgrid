package com.bitchat.android.wifiaware

/** The one-line Wi-Fi Aware status on the Network page. */
object WifiAwareStatusLine {
    fun of(supported: Boolean, enabled: Boolean, hasPermission: Boolean, available: Boolean): String = when {
        !supported -> "Not available on this phone"
        !enabled -> "Off"
        !hasPermission -> "Needs Nearby Wi-Fi permission"
        // Supported, but the radio is down right now (Wi-Fi off, airplane mode, hotspot).
        !available -> "Waiting for Wi-Fi to be on"
        else -> "On"
    }
}
