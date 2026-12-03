package com.bitchat.android.wifiaware

/** How close-range Find's Wi-Fi RTT ranging to one friend is going. */
enum class RangingState {
    /** This phone can't range right now (no Wi-Fi RTT, RTT off, location off, or no permission). */
    Unsupported,
    /** Trying: no reading yet, or the last one failed. */
    Trying,
    /** The last reading was good. */
    Working,
    /** Too many failures in a row; no more ranging to this friend until the Find session ends. */
    GaveUp,
}

/** The outcome of one ranging try. */
sealed interface RangeAttempt {
    data class Measured(val sample: RangeSample) : RangeAttempt
    /** The radio tried and got no good reading. Counts towards [RangeBackoff]. */
    data object Failed : RangeAttempt
    /** No live Wi-Fi Aware discovery with this friend yet. No radio work, so not a failure. */
    data object NoHandle : RangeAttempt
    data object Unsupported : RangeAttempt
}

/** Per-friend retry schedule for Wi-Fi RTT ranging. */
object RangeBackoff {
    const val INTERVAL_MS = 500L
    /** Failures in a row before the gaps start growing. */
    const val FREE_FAILURES = 3
    /** Failures in a row before giving up on this friend. */
    const val GIVE_UP_FAILURES = 8
    const val MAX_GAP_MS = 15_000L
    private const val FIRST_BACKOFF_MS = 2_000L

    /** Wait before the next try after [consecutiveFailures] failures in a row, or null to give up. */
    fun gapMs(consecutiveFailures: Int): Long? = when {
        consecutiveFailures >= GIVE_UP_FAILURES -> null
        consecutiveFailures < FREE_FAILURES -> INTERVAL_MS
        else -> (FIRST_BACKOFF_MS shl (consecutiveFailures - FREE_FAILURES)).coerceAtMost(MAX_GAP_MS)
    }
}
