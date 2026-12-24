package com.bitchat.android.mosh

import java.util.UUID

/**
 * Help to friends: sends at once, then repeats every 2 minutes with the latest position until
 * cancelled. One alert at a time; the alert ID stays the same across repeats so receivers update
 * one pin instead of stacking alerts.
 *
 * Survives the app being killed ([persistence]): on restart the next tick resends straight away.
 * A cancel is repeated for [CANCEL_REPEAT_FOR_MS], because a cancel sent with no signal would
 * otherwise leave friends looking for someone who is fine.
 *
 * After [END_AFTER_MS] it ends by itself. That is never a cancel: friends are told it ran out, not that I'm OK.
 */
class HelpRepeater(
    private val clock: () -> Long,
    private val position: () -> LocationUpdate?,
    private val send: (MoshPayload) -> Map<String, MoshRoute>,
    private val persistence: HelpOutboxPersistence? = null,
    /**
     * Bluetooth-only send for the long tail of cancel repeats. A friend who got the Help over
     * Bluetooth and then drifted away may only be reachable again hours later; without the cancel
     * they would keep searching for someone who is fine. Null keeps the 15-minute window only.
     */
    private val lateResend: QuietResend? = null,
) {
    private var alertId: String? = null
    private var note: String = ""
    private var cancelledId: String? = null
    private var cancelledAtMs = 0L
    private var lastSentMs = 0L
    /** Set when state was restored after a restart: send on the next tick instead of waiting. */
    private var resumeDue = false
    /**
     * How long the alert has run since it was sent or last confirmed. Added up tick by tick, so a phone
     * clock that jumps a day can't end an alert.
     */
    private var onForMs = 0L
    private var lastTickMs = NO_TICK
    private var asked = false
    private var ranOut = false
    /** [cancelledId] ended without an "I'm OK": "stop" is repeated instead of a cancel. */
    private var notOk = false

    /** Route per friend for the most recent send. Empty means there was nobody to send to. */
    @Volatile var lastRoutes: Map<String, MoshRoute> = emptyMap()
        private set
    @Volatile var lastSentAtMs: Long = 0L
        private set

    val activeAlertId: String? get() = alertId
    /** What friends are told to look for; "" when nothing was written or no alert is on. */
    val activeNote: String get() = if (alertId == null) "" else note

    init {
        persistence?.load()?.let {
            alertId = it.alertId; note = it.note; cancelledId = it.cancelledId; cancelledAtMs = it.cancelledAtMs
            onForMs = it.onForMs; asked = it.asked; notOk = it.notOk
            resumeDue = true
        }
    }

    @Synchronized
    fun raise(note: String): String {
        val id = alertId ?: UUID.randomUUID().toString().take(16)
        alertId = id
        cancelledId = null
        this.note = note.take(MoshCodec.MAX_NOTE_BYTES)
        onForMs = 0L; lastTickMs = clock(); asked = false; ranOut = false
        save()
        sendNow()
        LocationSharer.retuneNow()   // fixes every 15 s while Help is on, even on a still phone
        AutoGigRunner.poke()         // my own Help: At a gig at once
        return id
    }

    /** On for an hour and not asked yet: "Still need help?". Nothing happens if it isn't answered. */
    val stillNeedDue: Boolean get() = alertId != null && !asked && onForMs >= STILL_NEED_AFTER_MS

    /** "Yes, keep it on": another [END_AFTER_MS] from now. */
    @Synchronized
    fun keepOn() { asked = true; onForMs = 0L; save() }

    /** True once after the alert ended by itself. */
    @Synchronized
    fun takeRanOut(): Boolean = ranOut.also { ranOut = false }

    @Synchronized
    fun tick() {
        val now = clock()
        if (alertId != null) {
            if (lastTickMs != NO_TICK) onForMs += (now - lastTickMs).coerceIn(0L, MAX_TICK_GAP_MS)
            lastTickMs = now
            if (onForMs >= END_AFTER_MS) { endWithoutOk("Timed out after 24 h. Not marked OK."); ranOut = true; return }
        }
        // Until a send has gone out over Bluetooth to someone, retry on every tick: after a restart or
        // out of range, the mesh session may come back any moment and Help should not wait 2 minutes.
        val viaMesh = lastRoutes.values.any { it == MoshRoute.MESH || it == MoshRoute.MESH_AND_NOSTR }
        val interval = if (viaMesh) REPEAT_MS else FAST_REPEAT_MS
        // Less than nothing since the last send: the phone's clock was set back. Send now, don't wait it out.
        val due = resumeDue || now - lastSentMs !in 0 until interval
        if (alertId != null) {
            if (due) sendNow()
            return
        }
        val cancelled = cancelledId ?: return
        val age = now - cancelledAtMs
        val quiet = lateResend
        val late = age > CANCEL_REPEAT_FOR_MS
        if ((late && quiet == null) || age > CANCEL_MESH_REPEAT_FOR_MS) {
            cancelledId = null; save(); return
        }
        if (late && quiet != null) {
            // After 15 minutes: Bluetooth every few minutes, the internet once, so no traffic piles up.
            if (resumeDue || now - lastSentMs !in 0 until LATE_CANCEL_REPEAT_MS) {
                resumeDue = false
                lastSentMs = now
                quiet.send(ending(cancelled), "c|$cancelled")
            }
            return
        }
        if (due) {
            resumeDue = false
            lastSentMs = now
            lastRoutes = send(ending(cancelled))
        }
    }

    /**
     * Ends the alert without an "I'm OK": it timed out, or MoshGrid is being turned off. Never a cancel, because
     * 1.8.0 and older show every cancel as "is OK now". They get one last alert with [why]; 1.8.1 also gets "stop".
     */
    @Synchronized
    fun endWithoutOk(why: String) {
        val id = alertId ?: return
        note = why
        sendNow()
        val now = clock()
        alertId = null; note = ""
        cancelledId = id; cancelledAtMs = now; notOk = true
        save()
        lastSentMs = now
        lastRoutes = send(ending(id))
    }

    /** What tells friends the alert [id] is over, sent again and again like a cancel always was. */
    private fun ending(id: String): MoshPayload =
        if (notOk) Ring(id, Ring.STOP, Ring.REASON_NONE, Ring.REPLY_NONE, "", cancelledAtMs) else HelpCancel(id, cancelledAtMs)

    @Synchronized
    fun cancel() {
        val id = alertId ?: return
        val now = clock()
        alertId = null
        cancelledId = id
        cancelledAtMs = now
        notOk = false
        save()
        lastSentMs = now
        lastRoutes = send(HelpCancel(id, now))
    }

    /**
     * Panic wipe: friends are told once that it ended, not that I'm OK (best effort, the identity is about to
     * go), then forget the alert, its cancel and the saved copy.
     */
    @Synchronized
    fun wipe() {
        endWithoutOk("MoshGrid was erased. Not marked OK.")
        alertId = null; note = ""; cancelledId = null; cancelledAtMs = 0L
        resumeDue = false; lastRoutes = emptyMap(); lastSentAtMs = 0L; ranOut = false; onForMs = 0L
        persistence?.save(null)
    }

    private fun save() {
        persistence?.save(if (alertId == null && cancelledId == null) null else HelpOutbox(alertId, note, cancelledId, cancelledAtMs, onForMs, asked, notOk))
    }

    private fun sendNow() {
        val id = alertId ?: return
        val now = clock()
        val fix = position()
        val alert = if (fix != null) {
            HelpAlert(id, fix.lat, fix.lon, accuracyFor(fix, now), safeNote(), now)
        } else {
            HelpAlert(id, 0.0, 0.0, UNKNOWN_ACCURACY_M, safeNote(), now)
        }
        resumeDue = false
        lastSentMs = now
        lastSentAtMs = now
        lastRoutes = send(alert)
        save()
    }

    private fun safeNote(): String {
        var n = note
        while (n.toByteArray(Charsets.UTF_8).size > MoshCodec.MAX_NOTE_BYTES) n = n.dropLast(1)
        return n
    }

    companion object {
        const val REPEAT_MS = 120_000L
        const val FAST_REPEAT_MS = 60_000L
        const val CANCEL_REPEAT_FOR_MS = 15 * 60_000L
        /** Bluetooth-only cancel repeats continue this long after a cancel. */
        const val CANCEL_MESH_REPEAT_FOR_MS = 3 * 3_600_000L
        const val LATE_CANCEL_REPEAT_MS = 180_000L
        private const val NO_TICK = -1L
        const val STILL_NEED_AFTER_MS = 3_600_000L
        const val END_AFTER_MS = 24 * 3_600_000L
        /** Longest time one tick can add: a minute between ticks, more when Android holds them back. */
        const val MAX_TICK_GAP_MS = 10 * 60_000L
        /** Accuracy used when the phone has no fix yet. Receivers show "location unknown". */
        const val UNKNOWN_ACCURACY_M = 1_000_000f
        /** How far someone may have walked since an old fix, for the uncertainty circle. */
        const val WALK_SPEED_MPS = 1.4f
        fun isLocationUnknown(h: HelpAlert) = h.accuracyM >= UNKNOWN_ACCURACY_M

        /** An old fix is still useful, but must not look exact: grow the circle by walking distance. */
        fun accuracyFor(fix: LocationUpdate, now: Long): Float {
            val ageS = ((now - fix.takenAtMs).coerceAtLeast(0)) / 1000f
            val grown = if (ageS > 60f) fix.accuracyM + ageS * WALK_SPEED_MPS else fix.accuracyM
            return grown.coerceAtMost(UNKNOWN_ACCURACY_M - 1f)
        }
    }
}
