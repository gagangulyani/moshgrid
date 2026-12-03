package com.bitchat.android.testhook

/** Debug only: a spoken field-test walk, one step after another. Synthetic instructions, no location. */
class FieldScript(val steps: List<Step>) {
    /** [still]: stand without moving (counts for the signal at that spot); otherwise moving to it or walking. */
    data class Step(val id: String, val seconds: Int, val say: String, val still: Boolean = false)

    val totalSeconds: Int = steps.sumOf { it.seconds }

    fun stepAt(elapsedSec: Int): Step? {
        if (elapsedSec < 0) return null
        var start = 0
        for (s in steps) {
            if (elapsedSec < start + s.seconds) return s
            start += s.seconds
        }
        return null
    }

    fun startsAt(elapsedSec: Int): Boolean {
        var start = 0
        for (s in steps) {
            if (elapsedSec == start) return true
            start += s.seconds
        }
        return false
    }

    /** Seconds left in the step running at [elapsedSec]. */
    fun leftAt(elapsedSec: Int): Int {
        var start = 0
        for (s in steps) {
            if (elapsedSec < start + s.seconds) return start + s.seconds - elapsedSec
            start += s.seconds
        }
        return 0
    }

    /** What to say this second: the step's instruction at its start, then a countdown. */
    fun cueAt(elapsedSec: Int): String? {
        val step = stepAt(elapsedSec) ?: return null
        if (startsAt(elapsedSec)) return step.say
        val left = leftAt(elapsedSec)
        return when {
            left == 10 && step.seconds >= 20 -> "10 seconds left."
            left in 1..3 -> "$left"
            else -> null
        }
    }

    companion object {
        private fun move(id: String, say: String, seconds: Int = 10) = Step("${id}_move", seconds, say)
        private fun hold(id: String, seconds: Int = 20) =
            Step(id, seconds, "Stop. Stand still. Don't move for $seconds seconds.", still = true)

        /** About 6 minutes: still spots for the signal bands, then walking and turning for the direction. */
        val DISTANCE = FieldScript(listOf(
            Step("ready", 10, "Field test starting. Keep this app open, phone in front of you. " +
                "You will hear a tick each time a reading comes in. Put the two phones next to each other."),
            hold("touching"),
            move("1m", "Move to one metre apart. You have 10 seconds."),
            hold("1m"),
            move("3m", "Walk to three metres, about four steps. You have 10 seconds."),
            hold("3m"),
            move("6m", "Walk to six metres, about eight steps. You have 10 seconds."),
            hold("6m"),
            move("10m", "Walk to ten metres, about thirteen steps. You have 15 seconds.", seconds = 15),
            hold("10m"),
            Step("walk_back", 30, "Now walk slowly straight back to the other phone. Keep walking. Don't stop."),
            hold("next_to", 15),
            Step("turn", 40, "Turn slowly on the spot, one full turn in 40 seconds. Keep the phone in front of you."),
            Step("walk_away", 30, "Walk slowly away in a straight line. Keep walking. Don't stop."),
            hold("far", 10),
        ))

        private fun face(d: String, seconds: Int = 20) = Step("face_$d", seconds,
            "Stop. Turn to face the other phone, phone in front of you. Stand still for $seconds seconds.", still = true)
        private fun back(d: String) = Step("back_$d", 15,
            "Now turn around, your back to the other phone. Stand still for 15 seconds.", still = true)

        /**
         * Walk 5, about 7 minutes: everything in one recording. Facing the other phone is the true direction;
         * back to it measures body shadow; then a slow turn, a sideways walk, and walks at normal speed.
         */
        val FULL = FieldScript(listOf(
            Step("ready", 15, "Field test starting. Keep this app open and the phone in front of you, " +
                "screen facing you, like reading a message. Put the two phones next to each other."),
            Step("together", 20, "Stand still for 20 seconds.", still = true),
            move("1m", "Step back to one metre. 10 seconds."), face("1m"), back("1m"),
            move("2m", "Turn and walk to two metres, three steps. 10 seconds."), face("2m"), back("2m"),
            move("4m", "Turn and walk to four metres, five steps. 10 seconds."), face("4m"), back("4m"),
            move("8m", "Turn and walk to eight metres, about ten steps. 15 seconds.", seconds = 15), face("8m"), back("8m"),
            move("back4m", "Turn and walk back to four metres. 15 seconds.", seconds = 15),
            face("4m_again", 10),
            Step("turn_4m", 40, "Turn slowly on the spot, one full turn in 40 seconds. Keep the phone in front of you."),
            face("after_turn", 10),
            Step("sideways", 15, "Turn right and walk slowly, six steps, then stop. 15 seconds."),
            face("sideways", 10),
            Step("walk_to", 20, "Walk at normal speed straight to the other phone. Stop when you reach it."),
            Step("next_to", 10, "Stand still next to it.", still = true),
            Step("walk_away_fast", 20, "Turn around and walk away at normal speed. Keep walking. Don't stop."),
            face("far", 10),
            Step("walk_back_fast", 20, "Walk back at normal speed to the other phone. Stop when you reach it."),
            Step("end_together", 10, "Stand still next to it.", still = true),
        ))

        /** Walk 6, about 4 minutes: checks the 1.7.5 fixes. Turns at 1 and 2 m, then walks in and out. */
        val CHECK = FieldScript(listOf(
            Step("ready", 15, "Check walk starting. Phone in front of you, screen facing you. " +
                "Stand one metre from the other phone."),
            face("1m", 10),
            Step("turn_1m", 40, "Turn slowly on the spot, one full turn in 40 seconds. Don't step away."),
            face("1m_after", 10),
            move("2m", "Walk to two metres, two steps. 10 seconds."),
            face("2m", 10),
            Step("turn_2m", 40, "Turn slowly on the spot, one full turn in 40 seconds. Don't step away."),
            face("2m_after", 10),
            Step("walk_out", 25, "Turn around and walk slowly away, about ten metres. Keep walking."),
            face("far", 10),
            Step("walk_in", 25, "Walk slowly back to the other phone. Stop when you reach it."),
            Step("end_together", 10, "Stand still next to it.", still = true),
        ))
    }
}
