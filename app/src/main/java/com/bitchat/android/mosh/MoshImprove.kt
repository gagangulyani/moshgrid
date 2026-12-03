package com.bitchat.android.mosh

/** "Help improve MoshGrid" on the phone (1.7.5): stores a search's result only after the user's yes. */
object MoshImprove {
    /** What is kept today. A new line is added here (and in the privacy policy) when we keep something new of this kind. */
    val KEPT = listOf(
        "How each Find search went: found or not, how long it took (1-3 min, 3-10 min...), how close the signal got, " +
            "how old their location was, and whether you asked them to light up and what they answered.",
        "The MoshGrid version.",
    )
    /** Never kept or sent, whatever is added later. */
    const val NEVER = "Never your location or where you walked, names, friends, messages, photos, phone number or the time of day."
    /** Until MoshGrid has a server for it, nothing leaves the phone. */
    const val WHERE = "Kept on this phone for now: nothing is sent yet. When MoshGrid can receive it, sending will be added " +
        "here and in the privacy policy, and you can still say no. Turning this off deletes what was kept."

    fun record(prefs: MoshPrefs, r: FindResults.Result) {
        if (!prefs.improveOptIn) return
        val book = FindResults.Book(prefs.findResultLines)
        book.add(r)
        prefs.findResultLines = book.all().map { it.line() }
    }

    fun stored(prefs: MoshPrefs): List<FindResults.Result> = FindResults.Book(prefs.findResultLines).all()

    /** Saying no (or turning it off) deletes what was kept. */
    fun setOptIn(prefs: MoshPrefs, on: Boolean) {
        prefs.improveOptIn = on
        if (!on) prefs.findResultLines = emptyList()
    }
}
