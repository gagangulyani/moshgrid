package com.bitchat.android.mosh

import android.content.Context
import com.bitchat.android.mesh.AutoGig
import com.bitchat.android.mesh.PowerManager

/**
 * Applies [AutoGig]: looks at the reasons when one may have changed (Find opens or closes, a meet-up or a Help is
 * set or arrives) and every minute (the tail and the day's budget), and turns At a gig on or off. The day and the
 * time used are kept in [MoshPrefs] (auto_gig_day, auto_gig_used_ms), so a restart doesn't hand out a new budget.
 */
object AutoGigRunner {
    private var findOpen = 0
    private var state: AutoGig.State? = null
    @Volatile private var lastReasons: AutoGig.Reasons? = null

    @Synchronized fun findOnScreen(on: Boolean) {
        findOpen = (findOpen + if (on) 1 else -1).coerceAtLeast(0)
        poke()
    }

    /** One thread for pokes: callers may hold their own locks (Help's raise), so the look happens after they return. */
    private val pokes by lazy { java.util.concurrent.Executors.newSingleThreadExecutor() }

    /** A reason may have changed: look now instead of at the next minute. */
    fun poke() {
        val app = MoshRuntime.appContextOrNull() ?: return
        pokes.execute { runCatching { tick(app) }.onFailure { MoshMonitor.failed("auto_gig_failed", it) } }
    }

    @Synchronized fun tick(context: Context, nowMs: Long = System.currentTimeMillis()) {
        if (halted) { PowerManager.getInstance(context).setAtAGig(false); return }
        if (!MoshRuntime.isInitialised) return
        val prefs = MoshRuntime.prefs
        val s0 = state ?: AutoGig.State(day = prefs.autoGigDay, usedMs = prefs.autoGigUsedMs)
        val helps = MoshRuntime.store.activeHelp.value.values.filter { !HelpRepeater.isLocationUnknown(it) }.map { it.lat to it.lon }
        val r = AutoGig.reasons(findOpen > 0, MoshRuntime.help.activeAlertId != null, helps,
            MoshRuntime.store.meetingPoint.value?.let { it.lat to it.lon }, MoshRuntime.myLocation.value)
        lastReasons = r
        val pm = PowerManager.getInstance(context)
        val s = AutoGig.step(s0, nowMs, AutoGig.localDay(nowMs, java.util.TimeZone.getDefault()), r.any, pm.batteryPercent())
        state = s
        // Kept only once it has run: a phone that never goes At a gig writes nothing (and a wipe stays wiped).
        if (s.on || s0.on) {
            if (s.day != prefs.autoGigDay) prefs.autoGigDay = s.day
            if (s.usedMs != prefs.autoGigUsedMs) prefs.autoGigUsedMs = s.usedMs
        }
        pm.setAtAGig(s.on)
    }

    /** Turn off and the wipes: off now, no tail; the budget is read again from [MoshPrefs] next time. */
    @Synchronized fun reset() { state = null }

    /** The minute ticker stopped (MoshGrid stopped, the process lives on): off, and pokes can't turn it on again. */
    @Volatile var halted = false
        private set
    @Synchronized fun stopped(context: Context) {
        halted = true
        PowerManager.endAtAGig(context, count = true)
    }
    @Synchronized fun started() { halted = false }

    /** Debug hook: why it is on, and how much of today's budget is used. */
    @Synchronized fun debugState(): Pair<AutoGig.Reasons?, AutoGig.State?> = lastReasons to state

    /** Debug hook (release test): end the tail now, as if the last reason ended more than 10 minutes ago. */
    @Synchronized fun endTailForTest(context: Context) {
        state = state?.copy(lastReasonMs = null)
        tick(context)
    }
}
