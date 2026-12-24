package com.bitchat.android.mosh

/** 1.9 words for a meet-up that is on (boards FindSpotOn, SpotMine, SpotEnd, FindSpot, SpotThere). Pure. */
object SpotLines {
    /** Within this of the spot, "You're here" (board SpotThere): inside GPS error an arrow would only wander. */
    const val HERE_M = 20.0

    /** The spot's face on the compass and the map: "Big tree · 90 m". */
    fun face(label: String, distanceM: Double): String = "$label · ${if (isHere(distanceM)) "here" else distanceWords(distanceM)}"

    fun mine(until: String): String = "Yours, until $until"

    fun setBy(name: String, until: String): String = "Set by $name, until $until"

    fun isHere(distanceM: Double?): Boolean = distanceM != null && distanceM <= HERE_M

    /**
     * At the spot: who is with you, then how far the others are, nearest first, three at most.
     * [people]: names and their distance from the spot.
     */
    fun there(people: List<Pair<String, Double>>): String {
        val near = people.sortedBy { it.second }.take(3)
        if (near.isEmpty()) return "Nobody else is here yet."
        val (with, away) = near.partition { isHere(it.second) }
        val parts = ArrayList<String>()
        when (with.size) {
            0 -> Unit
            1 -> parts += "${with[0].first} is with you."
            else -> parts += with.dropLast(1).joinToString(", ") { it.first } + " and ${with.last().first} are with you."
        }
        away.forEach { (n, d) -> parts += "$n is ${distanceWords(d)} away." }
        return parts.joinToString(" ")
    }

    /** Board SpotEnd. */
    fun endBody(names: List<String>): String = "The spot disappears for " + when (names.size) {
        0 -> "your friends"
        1 -> names[0]
        else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
    } + " too."

    fun tellLabel(name: String): String = "Tell $name I'm coming"

    /** R2: "Tell Ben I'm coming" sends this as a normal chat message. */
    fun comingText(label: String): String =
        if (label.isBlank() || label == MeetHere.DEFAULT_LABEL) "On my way to the meeting point" else "On my way to $label"
}
