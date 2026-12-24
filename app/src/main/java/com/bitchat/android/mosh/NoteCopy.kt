package com.bitchat.android.mosh

/**
 * 1.9 (board Shade): the words of every phone notification, short. A title of at most 30 letters and a text of at most
 * 40, so nothing is cut by the phone mid-word. A long name is shortened in the middle ("Maximiliana-…Oosterhout"), so two
 * friends whose long names start the same stay told apart. Pure, so it can be tested.
 *
 * Lock screen rule: [Note.publicTitle] and [Note.publicText] are what a locked phone shows ("A friend needs help"):
 * never a name, a distance, a direction, a place or a note.
 */
object NoteCopy {
    const val TITLE_MAX = 30
    const val TEXT_MAX = 40
    private const val DOTS = "…"

    data class Note(val title: String, val text: String?, val publicTitle: String, val publicText: String? = null)

    private fun len(s: String) = s.codePointCount(0, s.length)
    private fun head(s: String, n: Int) = s.substring(0, s.offsetByCodePoints(0, n.coerceIn(0, len(s))))
    private fun tail(s: String, n: Int) = s.substring(s.offsetByCodePoints(s.length, -n.coerceIn(0, len(s))))

    /** [s] in at most [max] letters, cut at the end with "…". */
    fun cut(s: String, max: Int): String {
        val t = s.trim().replace(Regex("\\s+"), " ")
        return if (len(t) <= max) t else head(t, max - 1).trimEnd() + DOTS
    }

    /** A name in at most [room] letters: its start and its end, so "…Heuvel" and "…Visser" still differ. */
    fun name(name: String, room: Int): String {
        val n = name.trim().replace(Regex("\\s+"), " ")
        if (len(n) <= room) return n
        if (room < 6) return cut(n, room)
        val end = (room - 1) / 3
        return head(n, room - 1 - end).trimEnd() + DOTS + tail(n, end).trimStart()
    }

    /** [words] with two names in it, the longer one shortened first, so the words around them ("are ringing") stay whole. */
    fun two(a: String, b: String, max: Int = TITLE_MAX, words: (String, String) -> String): String {
        val x = a.trim().replace(Regex("\\s+"), " "); val y = b.trim().replace(Regex("\\s+"), " ")
        val whole = words(x, y)
        if (len(whole) <= max) return whole
        val room = max - len(words("", ""))
        val half = room / 2
        val (rx, ry) = when {
            len(x) <= half -> len(x) to room - len(x)
            len(y) <= room - half -> room - len(y) to len(y)
            else -> half to room - half
        }
        return words(name(x, rx), name(y, ry))
    }

    /** [words] with [name] in it, the name shortened so the whole fits [max]. */
    fun named(name: String, max: Int = TITLE_MAX, words: (String) -> String): String {
        val whole = words(name.trim())
        if (len(whole) <= max) return whole
        val room = max - len(words(""))
        return if (room >= 6) words(name(name, room)) else cut(words(name(name, 6)), max)
    }

    // A friend's Help (board Shade: "Priya needs help", "On my way", "See where").
    fun help(name: String, note: String, noPlace: Boolean) = Note(
        named(name) { "$it needs help" },
        cut(HelpCopy.noteWords(note)?.replaceFirstChar { it.uppercase() } ?: if (noPlace) "No place came with it" else "Tap to see where", TEXT_MAX),
        "A friend needs help", "Unlock to see where")

    /** Help's quiet news ([HelpCopy.stopped], [HelpCopy.ended], my own Help running out): already short words. */
    fun calm(words: Pair<String, String>) = Note(cut(words.first, TITLE_MAX), cut(words.second, TEXT_MAX), "Help news from MoshGrid")
    fun helpStopped(name: String) = calm(named(name) { HelpCopy.stopped(it).first } to HelpCopy.stopped(name).second)
    fun helpEnded(name: String) = calm(named(name) { HelpCopy.ended(it).first } to HelpCopy.ended(name).second)

    // Find (board Shade: "Jo is coming to you", "Can you stay where you are?", "Answer").
    fun coming(name: String) = Note(named(name) { "$it is coming to you" }, "Can you stay where you are?", "A friend is coming to you")
    fun finding(name: String) = Note(named(name) { "Finding $it" }, "Asked to stay put · ends in 15 min", "Finding a friend")
    fun staying(name: String) = Note(named(name) { "Staying put for $it" }, "Sharing where you are · ends in 15 min", "Staying put for a friend")
    fun flash(name: String) = Note(named(name) { "$it is looking for you" }, "Light up your screen so they spot you", "A friend is looking for you")

    /** A friend's meet-up ("Ben wants to meet at Big tree" / "90 m away"). [label] blank or the default: no place word. */
    fun meet(name: String, label: String, away: String?): Note {
        val spot = label.trim().takeUnless { it.isEmpty() || it == MeetHere.DEFAULT_LABEL }
        val title = if (spot == null) named(name) { "$it wants to meet up" }
        else named(name) { "$it wants to meet at $spot" }
        return Note(title, away?.let { "$it away" } ?: "Tap for the way there", "A friend wants to meet")
    }

    /** A group message: the group's name, then who and what. The phone expands it (R12: only chat messages do). */
    fun group(groupName: String, from: String, preview: String, unread: Int) = Note(cut(groupName, TITLE_MAX),
        cut(if (unread > 1) "${name(from, 12)}: $preview ($unread new)" else "${name(from, 12)}: $preview", TEXT_MAX), "New group message")

    // Friends (board Shade: "Maya wants to be friends" / "Scanned your code" / "See who it is").
    fun request(name: String, inPerson: Boolean) = Note(named(name) { "$it wants to be friends" },
        if (inPerson) "Scanned your code" else "Used your link", "Friend request")
    fun accepted(name: String) = Note(named(name) { "$it added you" }, "You're friends now", "New friend")

    /** A ring ("Ben is ringing"); [line]: the group and why ("Camp crew: Meet up now"), or null for a one-to-one ring. */
    fun ring(names: List<String>, line: String?): Note {
        val title = when (names.size) {
            0, 1 -> named(names.firstOrNull() ?: "A friend") { "$it is ringing" }
            2 -> two(names[0], names[1]) { a, b -> "$a and $b are ringing" }
            else -> named(names[0]) { "$it and ${names.size - 1} others are ringing" }
        }
        return Note(title, cut(line ?: "Tap to open the chat", TEXT_MAX), if (names.size > 1) "Friends are ringing" else "A friend is ringing")
    }

    // MoshGrid itself.
    /** MoshGrid was stopped by the phone for [minutes] (as the bell's "MoshGrid was off for 2 h"). Names nobody. */
    fun stopped(minutes: Long): Note {
        val title = cut("MoshGrid was off for ${StopAlert.duration(minutes)}", TITLE_MAX)
        return Note(title, "Friends couldn't find you. Tap to fix", title)
    }
    fun service(friendsSeeing: Int, sharing: Boolean, lookingFor: List<String> = emptyList()): Note = when {
        lookingFor.isNotEmpty() -> Note(
            if (lookingFor.size == 1) named(lookingFor[0]) { "Looking for $it" } else "Looking for ${lookingFor.size} friends",
            if (lookingFor.size == 1) named(lookingFor[0], TEXT_MAX) { "Rings when $it is found" } else "Rings when one is found", "MoshGrid is on")
        !sharing -> Note("MoshGrid is on", "Not sharing where you are", "MoshGrid is on")
        friendsSeeing == 1 -> Note("MoshGrid is on", "1 friend can see you", "MoshGrid is on")
        friendsSeeing > 1 -> Note("MoshGrid is on", "$friendsSeeing friends can see you", "MoshGrid is on")
        else -> Note("MoshGrid is on", "Friends can reach you", "MoshGrid is on")
    }

    fun update(versionName: String?) = Note(cut("MoshGrid ${versionName ?: "update"} is ready", TITLE_MAX), "Tap to install it", "Update ready")
    fun news(firstLine: String) = Note("News from MoshGrid", cut(firstLine, TEXT_MAX), "News from MoshGrid")
    fun resumeLocation() = Note("Tap to share where you are", "Restarted, so friends can't see you", "Tap to share where you are")

    /** 8.5 (board NearbyShade): Jo was looked for and is heard again. [away]: "210 m", null when unknown. */
    fun back(name: String, away: String?) = Note(named(name) { "$it is back" }, away?.let { "Heard again, $it away" } ?: "Heard again",
        "A friend is back")
}
