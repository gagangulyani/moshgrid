package com.bitchat.android.wifiaware

import android.net.wifi.rtt.RangingResult

/** One Wi-Fi RTT distance to a friend's phone (close-range Find). Never stored or sent. */
data class RangeSample(val distanceMm: Int, val stdDevMm: Int, val atElapsedMs: Long) {
    companion object {
        /** A measurement the radio reported as good, else null. */
        fun of(status: Int, distanceMm: Int, stdDevMm: Int, atElapsedMs: Long): RangeSample? =
            if (status != RangingResult.STATUS_SUCCESS || distanceMm < 0) null
            else RangeSample(distanceMm, stdDevMm.coerceAtLeast(0), atElapsedMs)
    }
}
