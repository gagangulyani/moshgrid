package com.bitchat.android.mosh

/**
 * 1.9 arrow page (boards FindJo … FindCompass, FindHelp) and a friend picked on the map (FindMapJo): one big button
 * for the one thing worth doing now, then a row of smaller ones. The same rules on both, so they never disagree.
 */
object FindActions {
    enum class Do { TELL, STOP, MESSAGE, LIGHT, LIGHT_OFF, ASK_PLACE, ON_MY_WAY, USE_MAP, RING, RING_AGAIN, MAP, COMPASS, MEET, CALL_112, MOVED, LOOK_FOR }

    data class Button(val action: Do, val label: String)

    /** [main] null: nothing to tap (I already said I'm on my way). */
    data class Actions(val main: Button?, val row: List<Button>)

    /**
     * [ask]: my search for them, if any ([FindSessionBook.Mine]); [canTell]: "Tell Jo I'm coming" can go
     * ([MoshFindSession.canTell]); [locationAgeMs]: how old their place is, null with none; [close]: within 20 m;
     * [compassUnsure]: the compass asks for a figure 8; [onMap]: the map's card, where Map becomes Compass;
     * [canRingAgain]: a minute into telling them, Ring starts a new search that rings their phone again.
     */
    data class State(
        val name: String,
        val ask: FindSessionBook.Mine? = null,
        val canTell: Boolean = true,
        val theirHelp: Boolean = false,
        val coming: Boolean = false,
        val locationAgeMs: Long? = 0L,
        val close: Boolean = false,
        val lightOn: Boolean = false,
        val compassUnsure: Boolean = false,
        val onMap: Boolean = false,
        val canRingAgain: Boolean = false,
        /** Board Waiting: they are coming to me and I said I'd stay put. */
        val findingMe: Boolean = false,
        /** Their phone has gone quiet ([QuietFriend.isQuiet]) and the quiet page can open: "Look for Jo" (8.1). */
        val quiet: Boolean = false,
    ) {
        val stale: Boolean get() = (locationAgeMs ?: 0L) > STALE_AFTER_MS
    }

    fun of(s: State): Actions {
        val n = s.name
        val telling = s.ask?.state == FindSessionBook.Mine.ASKING
        val ring = if (telling && s.canRingAgain) Button(Do.RING_AGAIN, "Ring") else Button(Do.RING, "Ring")
        val message = Button(Do.MESSAGE, "Message")
        // No place, no map to show them on.
        val map = if (s.onMap) Button(Do.COMPASS, "Compass") else if (s.locationAgeMs != null) Button(Do.MAP, "Map") else null
        val row = listOfNotNull(ring, message, map)
        return when {
            // Their phone stays silent while their Help is on: no ring, no light, no stay put.
            s.theirHelp -> Actions(if (s.coming) null else Button(Do.ON_MY_WAY, "I'm on my way"),
                listOfNotNull(Button(Do.CALL_112, "Call 112"), message, map))
            // They are coming to me and asked me to stay put (board Waiting).
            s.findingMe -> Actions(Button(Do.MOVED, MOVED_TEXT), listOf(Button(Do.RING, "Ring"), message, Button(Do.LIGHT, "Light up")))
            // Close by Bluetooth wins over no place or an old one: they are right around me.
            s.close -> Actions(if (s.lightOn) Button(Do.LIGHT_OFF, "Turn off the light") else Button(Do.LIGHT, "Light up $n's phone"), row)
            // Their phone has gone quiet: asking it or ringing it reaches nothing, Looking for rings me once it's back (8.1).
            s.quiet -> Actions(Button(Do.LOOK_FOR, "Look for $n"), listOfNotNull(message, map))
            s.locationAgeMs == null -> Actions(Button(Do.ASK_PLACE, "Ask $n"), listOf(Button(Do.RING, "Ring $n")))
            telling || s.ask?.state == FindSessionBook.Mine.STAYING -> Actions(Button(Do.STOP, "Stop"), row)
            s.ask?.state == FindSessionBook.Mine.NOT_NOW -> Actions(Button(Do.MESSAGE, "Message $n"), listOfNotNull(ring, Button(Do.MEET, "Meet me here"), map))
            s.stale -> Actions(Button(Do.ASK_PLACE, "Ask $n for a new place"), row)
            s.compassUnsure && !s.onMap -> Actions(Button(Do.USE_MAP, "Use the map"), listOf(ring, message))
            s.canTell -> Actions(Button(Do.TELL, "Tell $n I'm coming"), row)
            else -> Actions(Button(Do.MESSAGE, "Message $n"), row)
        }
    }

    /** Under their name: their Help, then my search's state, then an unsure compass; null for nothing. [note]: their Help's note. */
    fun headLine(s: State, note: String?, nowMs: Long): String? = when {
        // Said, not confirmed: nothing tells me their phone got it.
        s.theirHelp && s.coming -> "You told ${s.name} you're coming"
        s.theirHelp -> "Needs help" + (note?.let(HelpCopy::noteWords)?.let { " · look for $it" } ?: "")
        s.findingMe -> CallCopy.waiting(s.name, null, null, locked = false).sub
        s.ask != null -> FindSessionBook.statusLine(s.name, s.ask, nowMs)
        s.compassUnsure && !s.onMap -> "Direction isn't sure yet"
        else -> null
    }

    /** The arrow page's direction line; while they come to me (board Waiting) it says where they come from. */
    fun wayLine(words: String, findingMe: Boolean): String = if (findingMe) "Coming from $words" else words.replaceFirstChar { it.uppercase() }

    /** Board FindOld: "12 min ago, so Sam may have moved". */
    fun staleLine(name: String, ageMs: Long): String =
        (if (ageMs < 3_600_000L) "${ageMs / 60_000} min ago" else "${ageMs / 3_600_000} h ago") + ", so $name may have moved"

    /** Close for the buttons: Bluetooth (or a fresh GPS fix) says close ([closeRange]), or GPS does with a fresh place. */
    fun closeFor(closeRange: Boolean, gpsClose: Boolean, stale: Boolean): Boolean = closeRange || (gpsClose && !stale)

    /** What "Ask Sam" and "Ask Sam for a new place" send: a normal chat message (Ruling R3, no new payload). */
    const val ASK_PLACE_TEXT = "Can you send where you are?"

    /** What "I had to move" sends with ending the stay put (R9): a normal chat line. */
    const val MOVED_TEXT = "I had to move"
}
