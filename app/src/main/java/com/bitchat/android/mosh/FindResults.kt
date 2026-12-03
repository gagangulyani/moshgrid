package com.bitchat.android.mosh

/**
 * "Help improve MoshGrid" (1.7.5): how each search went, worked out on this phone in coarse buckets so
 * we can learn whether Find works in real crowds. Never a place, a path, a name, a friend or a time of day.
 * Kept on the phone (newest [Book.MAX]); nothing is sent until MoshGrid has a server to receive it, and
 * then only with the user's yes. The user can see every stored line in You, Help improve MoshGrid.
 */
object FindResults {
    data class Result(
        val outcome: String, val duration: String, val closest: String, val locationAge: String,
        val lightAsked: Boolean, val lightAnswer: String, val version: String,
    ) {
        fun line(): String = listOf(outcome, duration, closest, locationAge, if (lightAsked) "1" else "0", lightAnswer, version).joinToString("|")

        companion object {
            fun parse(line: String): Result? {
                val p = line.split("|")
                if (p.size != 7 || p[4] !in setOf("0", "1")) return null
                return Result(p[0], p[1], p[2], p[3], p[4] == "1", p[5], p[6])
            }
        }
    }

    /** One Finding page visit. [locationAgeMs]: how old their location was when I opened it (null: none). */
    class Session(private val startMs: Long, private val locationAgeMs: Long?) {
        private var best: SignalBand? = null
        private var asked = false
        private var answer = "not asked"

        fun onBand(band: SignalBand) {
            if (band == SignalBand.NONE) return
            if (best == null || band.ordinal < best!!.ordinal) best = band
        }

        fun onLight(state: MoshFlash.OutState?) {
            when (state) {
                MoshFlash.OutState.ASKING -> { asked = true; if (answer == "not asked") answer = "no answer" }
                MoshFlash.OutState.FLASHING -> { asked = true; answer = "lit up" }
                MoshFlash.OutState.NOT_NOW -> { asked = true; answer = "not now" }
                else -> Unit
            }
        }

        fun finish(found: Boolean, endMs: Long, version: String) = Result(
            if (found) "found" else "stopped", minutes(endMs - startMs), words(best), age(locationAgeMs), asked, answer, version)
    }

    fun minutes(ms: Long): String = when {
        ms < 60_000 -> "under 1 min"
        ms < 3 * 60_000 -> "1-3 min"
        ms < 10 * 60_000 -> "3-10 min"
        else -> "10 min or more"
    }

    fun age(ms: Long?): String = if (ms == null) "none" else minutes(ms)

    private fun words(b: SignalBand?): String = when (b) {
        SignalBand.VERY_CLOSE -> "next to you"
        SignalBand.CLOSE -> "close"
        SignalBand.NEARBY -> "nearby"
        SignalBand.WEAK -> "weak"
        else -> "no signal"
    }

    class Book(lines: List<String> = emptyList()) {
        private val results = ArrayDeque(lines.mapNotNull(Result::parse).takeLast(MAX))
        @Synchronized fun add(r: Result) { results.addLast(r); while (results.size > MAX) results.removeFirst() }
        @Synchronized fun all(): List<Result> = results.toList()
        @Synchronized fun clear() = results.clear()
        companion object { const val MAX = 50 }
    }
}
