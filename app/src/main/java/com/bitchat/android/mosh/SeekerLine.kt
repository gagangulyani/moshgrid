package com.bitchat.android.mosh

/**
 * The small card on the lit-up screen (1.7.7): where the friend finding me is. Bluetooth "close" beats GPS;
 * an arrow only with a compass, so it can't point the wrong way; "about" when GPS error is as big as the distance.
 */
data class SeekerLine(val main: String, val sub: String?, val arrowDeg: Double?) {
    companion object {
        private const val STALE_MS = 600_000L

        fun of(name: String, me: LocationUpdate?, them: LocationUpdate?, headingDeg: Double?, band: SignalBand, nowMs: Long): SeekerLine {
            if (band == SignalBand.VERY_CLOSE) return SeekerLine("$name is next to you", "Look around", null)
            if (band == SignalBand.CLOSE) return SeekerLine("$name is close", "Keep holding it up", null)
            if (me == null || them == null || nowMs - them.takenAtMs > STALE_MS) return SeekerLine("$name is on the way", null, null)
            if (samePlace(me, them)) return SeekerLine("$name is right here", "Look around", null)
            return when (val g = guidance(me, them)) {
                // Within 20 m GPS can't give the direction (as on the Finding page): no arrow.
                Guidance.CloseLookAround -> SeekerLine("$name is within 20 m", "Keep holding it up", null)
                is Guidance.Arrow -> if (g.distanceM <= CLOSE_LOOK_AROUND_M) SeekerLine("$name is within 20 m", "Keep holding it up", null) else {
                    val dist = (if (g.rough) "about " else "") + distanceWords(g.distanceM)
                    if (headingDeg != null) {
                        val rel = ((g.bearingDeg - headingDeg) % 360 + 360) % 360
                        SeekerLine("$name · $dist", directionWords(rel), rel)
                    } else SeekerLine("$name · $dist", "to the ${compassWords(g.bearingDeg)}", null)
                }
            }
        }

        private fun distanceWords(d: Double): String =
            if (d < 1000) "${Math.round(d / 5.0) * 5} m" else "%.1f km".format(java.util.Locale.ROOT, d / 1000)
    }
}
