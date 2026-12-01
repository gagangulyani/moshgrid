package com.bitchat.android.wifiaware

/**
 * When Wi-Fi Aware discovery may rest to save battery (smart network design 4.3): only while
 * Bluetooth is on and has seen no MoshGrid phone for [GRACE_MS], and no Wi-Fi Aware link is up.
 * With Bluetooth off it never rests: Wi-Fi Aware is then the only nearby radio.
 */
object WifiAwareIdlePolicy {
    const val GRACE_MS = 2 * 60_000L

    fun shouldRun(bluetoothOn: Boolean, bleNearby: Int, awareLinks: Int, lastNearbyMs: Long?, nowMs: Long): Boolean = when {
        !bluetoothOn -> true
        bleNearby > 0 || awareLinks > 0 -> true
        lastNearbyMs == null -> false
        else -> nowMs - lastNearbyMs < GRACE_MS
    }
}
