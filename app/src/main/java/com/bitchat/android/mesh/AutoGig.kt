package com.bitchat.android.mesh

import android.content.Context
import com.bitchat.android.mosh.LocationUpdate
import com.bitchat.android.mosh.distanceM

/**
 * 1.9: At a gig turns itself on and off (no switch). Reasons: Find on screen; my own Help on; a friend's Help or a
 * meet-up spot, only when my last fix is within [NEAR_M] of it (a meet-up reaches every friend wherever they are, and
 * lasts 12 h: a friend's festival must not drain my phone at home). It ends [TAIL_MS] after the last reason ended
 * (R11), never runs at or under [AtAGig.END_BATTERY_PERCENT], and runs [BUDGET_MS] per local day in all: a reason
 * that comes back after that waits for the next day. Pure; [com.bitchat.android.mosh.AutoGigRunner] applies it.
 */
object AutoGig {
    const val TAIL_MS = 10 * 60_000L
    const val BUDGET_MS = AtAGig.DURATION_MS
    const val NEAR_M = 2_000.0

    data class Reasons(val findOnScreen: Boolean, val myHelp: Boolean, val friendHelpNear: Boolean, val meetupNear: Boolean) {
        val any: Boolean get() = findOnScreen || myHelp || friendHelpNear || meetupNear
    }

    /** [friendHelps]/[meetup]: where they are (lat, lon); [me]: my last fix, without which nothing is near. */
    fun reasons(findOnScreen: Boolean, myHelp: Boolean, friendHelps: List<Pair<Double, Double>>, meetup: Pair<Double, Double>?,
                me: LocationUpdate?): Reasons {
        fun near(p: Pair<Double, Double>) = me != null && distanceM(me.lat, me.lon, p.first, p.second) <= NEAR_M
        return Reasons(findOnScreen, myHelp, friendHelps.any(::near), meetup?.let(::near) == true)
    }

    /**
     * [day]/[usedMs]: the local day the budget is for and how much of it is used (kept in MoshPrefs). [lastReasonMs]:
     * when a reason was last there, for the tail; [lastTickMs]: the step before, for counting time on.
     */
    data class State(val day: Long = Long.MIN_VALUE, val usedMs: Long = 0L, val on: Boolean = false,
                     val lastReasonMs: Long? = null, val lastTickMs: Long? = null)

    /**
     * One look at the reasons at [nowMs] on local [day]. [State.day] is the highest day seen, and the budget re-arms only
     * when [day] passes it, so a clock set back a day and forward again gives no time back. A saved day more than a day
     * ahead (the clock was ahead, then put right) becomes [day] with what was used kept, so the next real day re-arms.
     */
    fun step(s: State, nowMs: Long, day: Long, reason: Boolean, battery: Int): State {
        val ran = if (s.on && s.lastTickMs != null) (nowMs - s.lastTickMs).coerceAtLeast(0L) else 0L
        var used = s.usedMs + ran
        var d = s.day
        if (day > d) { d = day; used = 0L } else if (day < d - 1) d = day
        val last = if (reason) nowMs else s.lastReasonMs?.takeIf { nowMs >= it }
        val wanted = reason || (last != null && nowMs - last <= TAIL_MS)
        val on = wanted && used < BUDGET_MS && AtAGig.canStart(battery)
        return State(d, used.coerceAtMost(BUDGET_MS), on, last, nowMs)
    }

    /** Days since 1970 on the phone's clock in [zone], so the budget re-arms at local midnight. */
    fun localDay(nowMs: Long, zone: java.util.TimeZone): Long = Math.floorDiv(nowMs + zone.getOffset(nowMs), 86_400_000L)

    /** 1.9 first start: a 1.8 switch left on would run with no way to stop it. Cheap to call on every start. */
    fun clearOldSwitch(context: Context) {
        if (AtAGigStore.load(context) != null) AtAGigStore.clear(context)
    }
}
