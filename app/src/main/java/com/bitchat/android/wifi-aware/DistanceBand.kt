package com.bitchat.android.wifiaware

/**
 * Wi-Fi RTT distance as words (plan revision 6 B). Phones measure to about a metre with a bias of a few metres that
 * differs per pair, so only bands are shown, from the median of the last few readings, and nothing when the
 * readings are old or the radio says it is unsure.
 */
object DistanceBand {
    const val LAST = 5
    const val FRESH_MS = 3_000L
    /** The radio's own spread above this: not worth showing. */
    const val MAX_SPREAD_MM = 3_000

    fun words(samples: List<RangeSample>, nowMs: Long): String? {
        val recent = samples.takeLast(LAST)
        if (recent.isEmpty() || nowMs - recent.last().atElapsedMs > FRESH_MS) return null
        if (median(recent.map { it.stdDevMm }) > MAX_SPREAD_MM) return null
        val m = median(recent.map { it.distanceMm }) / 1000.0
        return when {
            m < 2 -> "within 2 m"
            m < 5 -> "about 2 to 5 m"
            m < 10 -> "about 5 to 10 m"
            m < 20 -> "about 10 to 20 m"
            else -> "more than 20 m"
        }
    }

    private fun median(xs: List<Int>): Int = xs.sorted()[xs.size / 2]
}
