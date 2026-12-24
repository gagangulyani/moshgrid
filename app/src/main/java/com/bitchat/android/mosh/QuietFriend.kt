package com.bitchat.android.mosh

/**
 * 1.9 (board QuietJo): a friend whose phone has gone quiet. Nothing has come from it for [LookingFor.QUIET_MS]; the
 * page shows their last place and their battery then. The place word ("by the bar") only when the last place was at a
 * meet-up spot with a name. Pure, so it can be tested.
 */
object QuietFriend {
    /**
     * [header]: "Phone quiet for 40 min", under the name; [placeLabel]: "Last place, 40 min ago"; [place]: "210 m · by the bar";
     * [placeWord]: "by the bar", also for the ask to friends (8.6); [battery]: "12%". Null parts aren't shown.
     */
    data class Copy(val header: String, val title: String, val text: String, val placeLabel: String?, val place: String?,
                    val placeWord: String?, val battery: String?, val quietMinutes: Long?)

    fun isQuiet(lastHeardMs: Long?, nowMs: Long, quietMs: Long = LookingFor.QUIET_MS): Boolean =
        lastHeardMs == null || nowMs - lastHeardMs > quietMs

    /** "by the bar" when [last] is within [SpotLines.HERE_M] of a spot with a name that is on. */
    fun placeWord(last: LocationUpdate?, spot: MeetingPoint?): String? {
        if (last == null || spot == null || spot.cleared) return null
        val label = spot.label.trim().takeUnless { it.isEmpty() || it == MeetHere.DEFAULT_LABEL } ?: return null
        if (!SpotLines.isHere(distanceM(last.lat, last.lon, spot.lat, spot.lon))) return null
        return "by " + (HelpCopy.noteWords(label) ?: return null)
    }

    /** Null when they aren't quiet. [last]: their last place, with their battery then; [me]: mine, for how far. */
    fun of(name: String, lastHeardMs: Long?, last: LocationUpdate?, me: LocationUpdate?, spot: MeetingPoint?, nowMs: Long,
           quietMs: Long = LookingFor.QUIET_MS): Copy? {
        if (!isQuiet(lastHeardMs, nowMs, quietMs)) return null
        val mins = lastHeardMs?.let { ((nowMs - it).coerceAtLeast(0) / 60_000).coerceAtLeast(1) }
        val word = placeWord(last, spot)
        val away = if (last != null && me != null) distanceWords(distanceM(me.lat, me.lon, last.lat, last.lon)) else null
        return Copy(
            header = if (mins == null) "Phone quiet" else "Phone quiet for ${short(mins)}",
            title = "$name's phone has gone quiet",
            text = (if (mins == null) "Nothing from it yet. " else "Nothing from it for ${long(mins)}. ") +
                "It may be off, out of battery, or the phone stopped MoshGrid.",
            placeLabel = last?.let { "Last place, ${short(((nowMs - it.takenAtMs).coerceAtLeast(0) / 60_000).coerceAtLeast(1))} ago" },
            place = listOfNotNull(away, word).joinToString(" · ").ifEmpty { null }?.takeIf { last != null },
            placeWord = word,
            battery = last?.batteryPct?.takeIf { it in 1..100 }?.let { "$it%" },
            quietMinutes = mins,
        )
    }

    /** "40 min", "2 h". */
    fun short(mins: Long): String = if (mins < 60) "$mins min" else "${mins / 60} h"
    /** "40 minutes", "2 hours", for a sentence. */
    private fun long(mins: Long): String = when {
        mins < 60 -> if (mins == 1L) "1 minute" else "$mins minutes"
        mins < 120 -> "1 hour"
        else -> "${mins / 60} hours"
    }
}
