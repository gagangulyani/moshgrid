package com.bitchat.android.services

/** What we know about the links to one friend right now. "Ready" = connected with a Noise session. */
data class LinkSnapshot(
    val wifiReady: Boolean,
    val wifiSeenAgoMs: Long?,
    val bleReady: Boolean,
    val bleSeenAgoMs: Long?,
    val internetAllowed: Boolean,
    val internetUp: Boolean,
    val nostrReachable: Boolean
)

/** Pure ordering of the paths a private message may take. Nearby first, then internet. */
object PathChooser {
    const val FRESH_MS = 75_000L

    private fun fresh(ready: Boolean, seenAgoMs: Long?): Boolean =
        ready && seenAgoMs != null && maxOf(seenAgoMs, 0L) <= FRESH_MS

    fun order(s: LinkSnapshot): List<RoutePath> {
        val wifiFresh = fresh(s.wifiReady, s.wifiSeenAgoMs)
        val bleFresh = fresh(s.bleReady, s.bleSeenAgoMs)
        val result = ArrayList<RoutePath>(3)
        if (wifiFresh) result += RoutePath.WIFI_AWARE
        if (bleFresh) result += RoutePath.BLUETOOTH
        if (s.internetAllowed && s.internetUp && s.nostrReachable) result += RoutePath.INTERNET
        if (s.wifiReady && !wifiFresh) result += RoutePath.WIFI_AWARE
        if (s.bleReady && !bleFresh) result += RoutePath.BLUETOOTH
        return result
    }

    fun next(s: LinkSnapshot, tried: Set<RoutePath>): RoutePath? =
        order(s).firstOrNull { it !in tried }
}
