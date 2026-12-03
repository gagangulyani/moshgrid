package com.bitchat.android.wifiaware

import android.net.wifi.rtt.RangingResult

/** One Wi-Fi RTT distance to a friend's phone (close-range Find). Never stored or sent. */
data class RangeSample(val distanceMm: Int, val stdDevMm: Int, val atElapsedMs: Long) {
    companion object {
        /**
         * A measurement the radio reported as good, else null. A negative distance (calibration
         * bias at very close range) means the phones are touching, so it becomes 0.
         */
        fun of(status: Int, distanceMm: Int, stdDevMm: Int, atElapsedMs: Long): RangeSample? =
            if (status != RangingResult.STATUS_SUCCESS) null
            else RangeSample(distanceMm.coerceAtLeast(0), stdDevMm.coerceAtLeast(0), atElapsedMs)
    }
}
