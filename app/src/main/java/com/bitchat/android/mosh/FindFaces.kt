package com.bitchat.android.mosh

/**
 * 1.9 Find page (boards Find, FindMissing, FindNeedsHelp): who is a face on the compass and with which words,
 * who is with you (same spot, or next to you by Bluetooth), and who isn't showing and why.
 */
object FindFaces {
    /** Older than this a place is worse than none: off the compass, listed as not showing (as on a group's compass). */
    const val HIDE_AFTER_MS = GroupCompass.HIDE_AFTER_MS
    /** Nothing heard for this long: their phone has gone quiet ([FriendStateStore.SILENT_AFTER_MS]). */
    const val QUIET_AFTER_MS = FriendStateStore.SILENT_AFTER_MS

    data class Face(val peerID: String, val name: String, val distanceM: Double, val bearingDeg: Double,
                    val stale: Boolean, val help: Boolean) {
        val label: String get() = if (help) "$name needs help" else "$name · ${distanceWords(distanceM)}"
    }

    data class WithYou(val peerID: String, val name: String) {
        val label: String get() = "$name is with you"
    }

    /**
     * Why someone isn't on the compass. WAITING: they haven't accepted. PAUSED: their phone is heard but sends no place
     * (they stopped sharing with me, or turned sharing off). QUIET: nothing heard for [QUIET_AFTER_MS]. NO_PLACE: never a place.
     */
    enum class Why { WAITING, PAUSED, QUIET, NO_PLACE }

    /** [heardAtMs]: the last time anything came from them, for "Nothing heard for 25 min". */
    data class Missing(val peerID: String, val name: String, val why: Why, val heardAtMs: Long? = null) {
        fun line(nowMs: Long): String = when (why) {
            Why.WAITING -> "Hasn't accepted yet"
            Why.PAUSED -> "$name stopped sharing where they are"
            Why.QUIET -> "Nothing heard for " + ago(nowMs - (heardAtMs ?: nowMs))
            Why.NO_PLACE -> "No place from $name yet"
        }

        /** The sheet's button; none when there is nothing to do (they chose not to share). Quiet: "Look for", which opens QuietJo (8.1). */
        val action: String? get() = when (why) {
            Why.WAITING -> "Send your link again"
            Why.PAUSED -> null
            Why.QUIET -> "Look for $name"
            Why.NO_PLACE -> "Ask $name"
        }
    }

    data class Faces(val faces: List<Face>, val withYou: List<WithYou>, val missing: List<Missing>) {
        /** "Kai isn't showing", "Kai and Sam aren't showing", "3 friends aren't showing"; null when everyone shows. */
        val missingLine: String? get() = when (missing.size) {
            0 -> null
            1 -> "${missing[0].name} isn't showing"
            2 -> "${missing[0].name} and ${missing[1].name} aren't showing"
            else -> "${missing.size} friends aren't showing"
        }
    }

    /**
     * [locations]: friends' places (with Help positions merged in); [nextToYou]: friends Bluetooth hears right beside me;
     * [lastHeard]: when anything last came from each; [help]: friends whose Help is on. Without [me] nobody is drawn.
     */
    fun of(friends: List<Friend>, locations: Map<String, LocationUpdate>, nextToYou: Set<String>, now: Long, me: LocationUpdate?,
           lastHeard: Map<String, Long> = emptyMap(), help: Set<String> = emptySet()): Faces {
        val faces = ArrayList<Face>(); val withYou = ArrayList<WithYou>(); val missing = ArrayList<Missing>()
        for (f in friends) {
            if (f.status == FriendStatus.NOT_FRIEND) continue
            if (f.status == FriendStatus.WAITING_FOR_THEM) { missing += Missing(f.peerID, f.displayName, Why.WAITING); continue }
            val l = locations[f.peerID]
            val helpOn = f.peerID in help
            val dot = if (me != null && l != null) compassDot(me, l, now) else null
            when {
                !helpOn && (f.peerID in nextToYou || (dot != null && !dot.stale && dot.distanceM < SAME_PLACE_M)) ->
                    withYou += WithYou(f.peerID, f.displayName)
                l != null && now - l.takenAtMs <= HIDE_AFTER_MS -> if (dot != null)
                    faces += Face(f.peerID, f.displayName, dot.distanceM, dot.bearingDeg, dot.stale, helpOn)
                else -> {
                    val heard = listOfNotNull(lastHeard[f.peerID], l?.takenAtMs).maxOrNull()
                    val why = when {
                        heard == null -> Why.NO_PLACE
                        now - heard > QUIET_AFTER_MS -> Why.QUIET
                        l != null -> Why.PAUSED
                        else -> Why.NO_PLACE
                    }
                    missing += Missing(f.peerID, f.displayName, why, heard)
                }
            }
        }
        return Faces(faces, withYou, missing)
    }

    private fun ago(ms: Long): String = if (ms < 3_600_000L) "${(ms / 60_000).coerceAtLeast(1)} min" else "${ms / 3_600_000} h"
}
