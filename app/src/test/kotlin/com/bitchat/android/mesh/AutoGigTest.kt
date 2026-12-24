package com.bitchat.android.mesh

import android.content.Context
import com.bitchat.android.mosh.LocationUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** 2.8: At a gig turns itself on and off. */
@RunWith(RobolectricTestRunner::class)
class AutoGigTest {
    private val min = 60_000L
    private val hour = 60 * min
    private val day = 20_000L
    private val me = LocationUpdate(0.5, 0.25, 5f, 0L, 80)
    /** About [m] metres north of me (synthetic). */
    private fun north(m: Double) = (0.5 + m / 111_320.0) to 0.25

    @Test fun `each reason counts`() {
        assertFalse(AutoGig.reasons(false, false, emptyList(), null, me).any)
        assertTrue(AutoGig.reasons(findOnScreen = true, myHelp = false, friendHelps = emptyList(), meetup = null, me = me).any)
        assertTrue(AutoGig.reasons(false, myHelp = true, friendHelps = emptyList(), meetup = null, me = me).any)
        assertTrue(AutoGig.reasons(false, false, friendHelps = listOf(north(500.0)), meetup = null, me = me).any)
        assertTrue(AutoGig.reasons(false, false, emptyList(), meetup = north(1_900.0), me = me).any)
    }

    @Test fun `a far meet-up and far Help don't count, my own Help always does`() {
        assertFalse(AutoGig.reasons(false, false, friendHelps = listOf(north(2_500.0)), meetup = north(50_000.0), me = me).any)
        // Without a fix of mine, nothing is near.
        assertFalse(AutoGig.reasons(false, false, friendHelps = listOf(north(10.0)), meetup = north(10.0), me = null).any)
        assertTrue(AutoGig.reasons(false, myHelp = true, friendHelps = emptyList(), meetup = null, me = null).any)
    }

    private fun run(s0: AutoGig.State, from: Long, to: Long, reason: Boolean, d: Long = day, battery: Int = 80): AutoGig.State {
        var s = s0; var t = from
        while (t <= to) { s = AutoGig.step(s, t, d, reason, battery); t += min }
        return s
    }

    @Test fun `on with a reason, and 10 minutes after the last reason ends (R11)`() {
        var s = AutoGig.step(AutoGig.State(), 0L, day, reason = true, battery = 80)
        assertTrue(s.on)
        s = AutoGig.step(s, 1 * min, day, reason = false, battery = 80)
        assertTrue(s.on)
        s = AutoGig.step(s, 10 * min, day, reason = false, battery = 80)
        assertTrue(s.on)
        s = AutoGig.step(s, 11 * min, day, reason = false, battery = 80)
        assertFalse(s.on)
    }

    @Test fun `never at or under 15 percent`() {
        assertFalse(AutoGig.step(AutoGig.State(), 0L, day, reason = true, battery = 15).on)
        assertTrue(AutoGig.step(AutoGig.State(), 0L, day, reason = true, battery = 16).on)
    }

    @Test fun `4 hours a day in all, across two gigs, and a reason after that doesn't restart it`() {
        var s = run(AutoGig.State(), 0L, 2 * hour, reason = true)
        s = run(s, 2 * hour + min, 3 * hour, reason = false)
        assertFalse(s.on)
        val used = s.usedMs
        assertTrue("used $used", used in (2 * hour + 9 * min)..(2 * hour + 12 * min))
        // Second gig the same day: it stops once 4 hours are used in all.
        s = run(s, 5 * hour, 5 * hour + (4 * hour - used) - min, reason = true)
        assertTrue(s.on)
        s = run(s, 5 * hour + (4 * hour - used), 9 * hour, reason = true)
        assertFalse(s.on)
        assertTrue(s.usedMs <= AutoGig.BUDGET_MS)
    }

    @Test fun `a new local day re-arms it`() {
        val spent = AutoGig.State(day = day, usedMs = AutoGig.BUDGET_MS)
        assertFalse(AutoGig.step(spent, 0L, day, reason = true, battery = 80).on)
        val next = AutoGig.step(spent, 0L, day + 1, reason = true, battery = 80)
        assertTrue(next.on)
        assertEquals(day + 1, next.day)
        assertEquals(0L, next.usedMs)
    }

    @Test fun `a clock set back doesn't add budget`() {
        var s = run(AutoGig.State(), 10 * hour, 13 * hour, reason = true)
        val used = s.usedMs
        // Back a day and some hours: the highest day seen is kept, nothing taken off what was used.
        s = AutoGig.step(s, 1 * hour, day - 1, reason = true, battery = 80)
        assertEquals(day, s.day)
        assertTrue(s.usedMs >= used)
        s = run(s, 1 * hour + min, 4 * hour, reason = true, d = day - 1)
        assertFalse(s.on)
        assertTrue(s.usedMs <= AutoGig.BUDGET_MS)
    }

    @Test fun `a clock set back a day and forward again doesn't re-arm the same real day`() {
        var s = run(AutoGig.State(), 10 * hour, 14 * hour + min, reason = true)
        assertFalse("budget used up", s.on)
        s = AutoGig.step(s, 15 * hour - 24 * hour, day - 1, reason = true, battery = 80)   // back to yesterday
        s = AutoGig.step(s, 15 * hour + min, day, reason = true, battery = 80)            // and forward to today
        assertFalse("still today: no new budget", s.on)
        s = AutoGig.step(s, 24 * hour + 10 * hour, day + 1, reason = true, battery = 80)
        assertTrue("the next real day re-arms", s.on)
    }

    @Test fun `a day saved while the clock was ahead doesn't block the next days`() {
        // The budget was used up on a day five days ahead; then the clock was put right.
        var s = AutoGig.State(day = day + 5, usedMs = AutoGig.BUDGET_MS)
        s = AutoGig.step(s, 10 * hour, day, reason = true, battery = 80)
        assertEquals(day, s.day)
        assertFalse("what was used is still used today", s.on)
        s = AutoGig.step(s, 24 * hour + 10 * hour, day + 1, reason = true, battery = 80)
        assertTrue("a new budget the next real day", s.on)
    }

    @Test fun `stopping the ticker ends At a gig and keeps it off`() {
        val ctx = RuntimeEnvironment.getApplication() as Context
        val pm = PowerManager.getInstance(ctx)
        pm.setAtAGig(true, count = false)
        val ticker = com.bitchat.android.mosh.MoshTicker(ctx, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined))
        ticker.stop()
        assertFalse(pm.atAGig.value)
        assertTrue(com.bitchat.android.mosh.AutoGigRunner.halted)
        com.bitchat.android.mosh.AutoGigRunner.tick(ctx)
        assertFalse(pm.atAGig.value)
        com.bitchat.android.mosh.AutoGigRunner.started()
        assertFalse(com.bitchat.android.mosh.AutoGigRunner.halted)
    }

    @Test fun `the local day follows the phone's time zone`() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val plus5 = java.util.TimeZone.getTimeZone("GMT+05:30")
        val t = 19_000L * 24 * hour + 20 * hour  // 20:00 UTC is 01:30 the next day at +05:30
        assertEquals(19_000L, AutoGig.localDay(t, utc))
        assertEquals(19_001L, AutoGig.localDay(t, plus5))
    }

    @Test fun `a 1_8 switch left on is cleared once`() {
        val ctx = RuntimeEnvironment.getApplication() as Context
        // What 1.8's switch left: its end time in its own prefs file.
        ctx.getSharedPreferences("moshgrid_at_a_gig", Context.MODE_PRIVATE).edit().putLong("until_ms", System.currentTimeMillis() + hour).commit()
        org.junit.Assert.assertNotNull(AtAGigStore.load(ctx))
        AutoGig.clearOldSwitch(ctx)
        assertNull(AtAGigStore.load(ctx))
        AutoGig.clearOldSwitch(ctx)
        assertNull(AtAGigStore.load(ctx))
    }
}
