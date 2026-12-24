package com.bitchat.android.mosh

/**
 * 1.9 (ask list 18, R15): "Looking for" a friend whose phone went quiet. It stays on from Start until Stop, also with
 * MoshGrid in the background and after a restart, and rings like a call when the friend is found: anything heard from
 * them after the start (a payload over Bluetooth or the internet) or a Bluetooth connection to their phone. After a found
 * ring it stays on, and re-arms only once they have gone quiet again; at most one ring per [RING_GAP_MS].
 * Local only: no wire change. Pure, so it can be tested.
 */
object LookingFor {
    /** Quiet: nothing for this long (as [FriendStateStore.SILENT_AFTER_MS]). */
    const val QUIET_MS = FriendStateStore.SILENT_AFTER_MS
    const val RING_GAP_MS = 30 * 60_000L
    /** At ring time Jo must be connected, or heard this recently (Ruling: no late ring for a hear that has gone stale). */
    const val FRESH_MS = 2 * 60_000L

    /**
     * [startMs]: when Start was tapped; [sinceMs]: only what is heard after this counts (the start, the last ring, or when
     * they went quiet again); [lastRingMs]: 0 before the first ring; [armed]: a find now rings.
     */
    data class Entry(val startMs: Long, val sinceMs: Long, val lastRingMs: Long = 0L, val armed: Boolean = true)

    /** What this phone knows of them: [lastHeardMs] from [FriendStateStore.lastHeardMs], their Bluetooth connection. */
    data class Seen(val lastHeardMs: Long?, val connectedAtMs: Long?, val connectedNow: Boolean)

    /** How they were found: their phone is connected over Bluetooth, or something of theirs came in. */
    enum class Route { BLUETOOTH, HEARD }

    data class Step(val entry: Entry, val ring: Route?)

    /** Keyed by the friend's noise key. Only mutual friends can be looked for. */
    fun start(all: Map<String, Entry>, key: String, nowMs: Long, mutualKeys: Set<String>): Map<String, Entry> =
        if (key !in mutualKeys) prune(all, mutualKeys) else prune(all, mutualKeys) + (key to Entry(nowMs, nowMs))

    fun stop(all: Map<String, Entry>, key: String): Map<String, Entry> = all - key

    /** Removing or blocking a friend ends looking for them. */
    fun prune(all: Map<String, Entry>, mutualKeys: Set<String>): Map<String, Entry> = all.filterKeys { it in mutualKeys }

    fun step(e: Entry, s: Seen, nowMs: Long, quietMs: Long = QUIET_MS): Step {
        if (!e.armed) {
            val last = listOfNotNull(s.lastHeardMs, s.connectedAtMs).maxOrNull()
            val quiet = !s.connectedNow && (last == null || nowMs - last > quietMs)
            return Step(if (quiet) e.copy(armed = true, sinceMs = nowMs) else e, null)
        }
        val byBluetooth = (s.connectedAtMs ?: Long.MIN_VALUE) > e.sinceMs
        val heard = (s.lastHeardMs ?: Long.MIN_VALUE) > e.sinceMs
        if (!byBluetooth && !heard) return Step(e, null)
        if (e.lastRingMs != 0L && nowMs - e.lastRingMs < RING_GAP_MS) return Step(e, null)
        // A hear from inside the gap may be old by now: ring only if Jo is still there, else forget it and wait.
        val fresh = s.connectedNow || listOfNotNull(s.lastHeardMs, s.connectedAtMs).any { nowMs - it <= FRESH_MS }
        if (!fresh) return Step(e.copy(sinceMs = nowMs), null)
        val route = if (byBluetooth || s.connectedNow) Route.BLUETOOTH else Route.HEARD
        return Step(e.copy(sinceMs = nowMs, lastRingMs = nowMs, armed = false), route)
    }

    /** One saved line per friend in [MoshPrefs.lookingFor]: "key|start|since|lastRing|armed". */
    fun encode(all: Map<String, Entry>): Set<String> =
        all.map { (k, e) -> "$k|${e.startMs}|${e.sinceMs}|${e.lastRingMs}|${if (e.armed) 1 else 0}" }.toSet()

    fun decode(lines: Set<String>): Map<String, Entry> = lines.mapNotNull { line ->
        val f = line.split('|')
        if (f.size != 5 || f[0].isBlank()) return@mapNotNull null
        val start = f[1].toLongOrNull(); val since = f[2].toLongOrNull(); val ring = f[3].toLongOrNull()
        if (start == null || since == null || ring == null || f[4] !in setOf("0", "1")) null
        else f[0] to Entry(start, since, ring, f[4] == "1")
    }.toMap()
}
