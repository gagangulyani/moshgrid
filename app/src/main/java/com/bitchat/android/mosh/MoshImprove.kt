package com.bitchat.android.mosh

/** "Help improve MoshGrid" on the phone (1.7.5): stores a search's result only after the user's yes. */
object MoshImprove {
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
