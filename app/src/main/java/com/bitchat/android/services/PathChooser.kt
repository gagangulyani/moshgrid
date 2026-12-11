package com.bitchat.android.services

/**
 * What we know about the links to one friend right now. "Ready" = connected with a Noise session.
 * "Direct" = our own radio link to the friend's phone, not through other phones.
 * [internetUp] = relay socket open and network validated; [internetAnswering] = our relay sends OKs back.
 */
data class LinkSnapshot(
    val wifiReady: Boolean,
    val wifiSeenAgoMs: Long?,
    val bleReady: Boolean,
    val bleSeenAgoMs: Long?,
    val internetAllowed: Boolean,
    val internetUp: Boolean,
    val nostrReachable: Boolean,
    val wifiDirect: Boolean = false,
    val bleDirect: Boolean = false,
    val internetAnswering: Boolean = true
)

/**
 * How one try sends a message: paths best first, and whether to send on the first nearby path that
 * takes it AND the internet in the same try ([together]).
 */
data class PathPlan(val order: List<RoutePath>, val together: Boolean)

/**
 * Pure choice of the paths a private message takes (docs/MOSH_ROUTING.md):
 * - a direct, fresh nearby link: that link first, the internet only on a later try;
 * - otherwise: any nearby route (relayed or quiet) and the internet at once;
 * - our relay not answering: the internet is tried last, never dropped.
 */
object PathChooser {
    const val FRESH_MS = 75_000L

    private fun fresh(seenAgoMs: Long?): Boolean = seenAgoMs != null && seenAgoMs in 0..FRESH_MS

    private fun directFresh(ready: Boolean, direct: Boolean, seenAgoMs: Long?): Boolean =
        ready && direct && fresh(seenAgoMs)

    fun plan(s: LinkSnapshot): PathPlan {
        val wifiFirst = directFresh(s.wifiReady, s.wifiDirect, s.wifiSeenAgoMs)
        val bleFirst = directFresh(s.bleReady, s.bleDirect, s.bleSeenAgoMs)
        val internet = s.internetAllowed && s.internetUp && s.nostrReachable
        val internetGood = internet && s.internetAnswering
        val direct = wifiFirst || bleFirst
        val result = ArrayList<RoutePath>(3)
        if (wifiFirst) result += RoutePath.WIFI_AWARE
        if (bleFirst) result += RoutePath.BLUETOOTH
        if (direct && internetGood) result += RoutePath.INTERNET
        if (s.wifiReady && !wifiFirst) result += RoutePath.WIFI_AWARE
        if (s.bleReady && !bleFirst) result += RoutePath.BLUETOOTH
        if (internet && !(direct && internetGood)) result += RoutePath.INTERNET
        // Nearby route but no direct fresh link, and a working internet: send on both now.
        val together = !direct && internetGood && result.size > 1
        return PathPlan(result, together)
    }

    fun order(s: LinkSnapshot): List<RoutePath> = plan(s).order

    fun next(s: LinkSnapshot, tried: Set<RoutePath>): RoutePath? =
        order(s).firstOrNull { it !in tried }
}
