package com.bitchat.android.mosh

/**
 * How full the signal circle on the Finding page is (0..1). Each band owns a step and the reading
 * only moves the fill inside it, so the circle never says more than the words do. Never metres.
 */
object SignalFill {
    private data class Step(val from: Double, val to: Double, val lowDbm: Double, val highDbm: Double)

    // The same edges as the words (SignalTrend), so circle and word never disagree.
    private fun edge(b: SignalBand) = SignalTrend.edge(b)!!
    private val steps = mapOf(
        SignalBand.WEAK to Step(0.08, 0.25, SignalTrend.FLOOR_DBM, edge(SignalBand.NEARBY)),
        SignalBand.NEARBY to Step(0.25, 0.5, edge(SignalBand.NEARBY), edge(SignalBand.CLOSE)),
        SignalBand.CLOSE to Step(0.5, 0.8, edge(SignalBand.CLOSE), edge(SignalBand.VERY_CLOSE)),
    )

    fun of(band: SignalBand, smoothedDbm: Double?): Double = when (band) {
        SignalBand.NONE -> 0.0
        SignalBand.VERY_CLOSE -> 1.0
        else -> {
            val s = steps.getValue(band)
            val t = smoothedDbm?.let { ((it - s.lowDbm) / (s.highDbm - s.lowDbm)).coerceIn(0.0, 1.0) } ?: 0.5
            s.from + t * (s.to - s.from)
        }
    }
}
