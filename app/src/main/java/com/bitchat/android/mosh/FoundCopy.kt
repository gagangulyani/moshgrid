package com.bitchat.android.mosh

/**
 * 1.9 (board FoundRing): the found ring's page and notification. Lock screen rule: locked, only the name ("Jo is found ·
 * Unlock to see where"), never how far or which way. Pure, so it can be tested.
 */
object FoundCopy {
    data class Page(val title: String, val sub: String)

    /** [away]: "30 m", null when either place is unknown. */
    fun page(name: String, route: LookingFor.Route, away: String?, locked: Boolean): Page {
        val title = "$name is found"
        if (locked) return Page(title, "Unlock to see where")
        return Page(title, when (route) {
            LookingFor.Route.BLUETOOTH -> away?.let { "In Bluetooth range, about $it" } ?: "In Bluetooth range"
            LookingFor.Route.HEARD -> away?.let { "Heard again, $it away" } ?: "Heard again"
        })
    }

    /** The ringing notification: short (board Shade), and a lock screen version without the name. */
    fun note(name: String, route: LookingFor.Route, away: String?): NoteCopy.Note {
        val p = page(name, route, away, locked = false)
        return NoteCopy.Note(NoteCopy.named(name) { "$it is found" }, NoteCopy.cut(p.sub, NoteCopy.TEXT_MAX), "A friend is found", "Unlock to see where")
    }
}
