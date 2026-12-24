package com.bitchat.android.mosh

import com.bitchat.android.mosh.LookingFor.Entry
import com.bitchat.android.mosh.LookingFor.Route
import com.bitchat.android.mosh.LookingFor.Seen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.2 and R15: Looking for Jo stays on until Stop and rings once Jo is heard again; again only after Jo went quiet again. */
class LookingForTest {
    private val min = 60_000L
    private val t0 = 1_000_000_000L
    private val jo = "a1".repeat(32)
    private fun quietSince(ms: Long) = Seen(lastHeardMs = ms, connectedAtMs = null, connectedNow = false)

    @Test fun `start, then stop`() {
        val start = LookingFor.start(emptyMap(), jo, t0, mutualKeys = setOf(jo))
        assertEquals(Entry(t0, t0, 0L, true), start[jo])
        assertTrue(LookingFor.stop(start, jo).isEmpty())
    }

    @Test fun `a non-friend can't be looked for`() {
        assertTrue(LookingFor.start(emptyMap(), jo, t0, mutualKeys = setOf("b2".repeat(32))).isEmpty())
    }

    @Test fun `a removed or blocked friend ends it`() {
        val on = LookingFor.start(emptyMap(), jo, t0, setOf(jo))
        assertTrue(LookingFor.prune(on, mutualKeys = emptySet()).isEmpty())
        assertEquals(on, LookingFor.prune(on, setOf(jo)))
    }

    @Test fun `it survives a reload from what was saved`() {
        val e = mapOf(jo to Entry(t0, t0 + 5 * min, t0 + 5 * min, false), "b2".repeat(32) to Entry(t0, t0, 0L, true))
        assertEquals(e, LookingFor.decode(LookingFor.encode(e)))
        assertTrue("broken lines are dropped", LookingFor.decode(setOf("x|1", "", "zz|a|b|c|d")).isEmpty())
    }

    @Test fun `nothing from before the start rings`() {
        val e = Entry(t0, t0, 0L, true)
        assertNull(LookingFor.step(e, quietSince(t0 - 40 * min), t0 + min).ring)
        assertNull("a connection from before the start", LookingFor.step(e, Seen(t0 - 40 * min, t0 - min, true), t0 + min).ring)
    }

    @Test fun `heard again over the internet rings`() {
        val s = LookingFor.step(Entry(t0, t0, 0L, true), quietSince(t0 + 2 * min), t0 + 2 * min)
        assertEquals(Route.HEARD, s.ring)
        assertEquals(Entry(t0, t0 + 2 * min, t0 + 2 * min, false), s.entry)
    }

    @Test fun `a Bluetooth connection rings, and says so`() {
        val s = LookingFor.step(Entry(t0, t0, 0L, true), Seen(t0 - 40 * min, t0 + 3 * min, true), t0 + 3 * min)
        assertEquals(Route.BLUETOOTH, s.ring)
        assertEquals("heard and connected now: Bluetooth", Route.BLUETOOTH,
            LookingFor.step(Entry(t0, t0, 0L, true), Seen(t0 + 3 * min, t0 + 3 * min, true), t0 + 3 * min).ring)
    }

    @Test fun `after a found ring it stays on and doesn't ring again while Jo is around`() {
        var e = LookingFor.step(Entry(t0, t0, 0L, true), quietSince(t0 + min), t0 + min).entry
        for (m in 2..60) {
            val s = LookingFor.step(e, quietSince(t0 + m * min), t0 + m * min)
            assertNull("minute $m", s.ring); e = s.entry
        }
        assertFalse(e.armed)
    }

    @Test fun `it re-arms only once Jo has gone quiet again for 15 min`() {
        var e = LookingFor.step(Entry(t0, t0, 0L, true), quietSince(t0 + min), t0 + min).entry
        e = LookingFor.step(e, quietSince(t0 + min), t0 + 10 * min).entry
        assertFalse("10 min quiet is not enough", e.armed)
        e = LookingFor.step(e, Seen(t0 + min, t0 + min, connectedNow = true), t0 + 16 * min).entry
        assertFalse("connected now is not quiet", e.armed)
        e = LookingFor.step(e, quietSince(t0 + min), t0 + 17 * min).entry
        assertTrue(e.armed)
        assertEquals(t0 + 17 * min, e.sinceMs)
    }

    @Test fun `at most one ring per 30 min per friend`() {
        var e = LookingFor.step(Entry(t0, t0, 0L, true), quietSince(t0 + min), t0 + min).entry   // rang at +1
        e = LookingFor.step(e, quietSince(t0 + min), t0 + 17 * min).entry                        // quiet again, armed
        val early = LookingFor.step(e, quietSince(t0 + 30 * min), t0 + 30 * min)
        assertNull("heard again at +30, only 29 min after the last ring", early.ring)
        val later = LookingFor.step(early.entry, quietSince(t0 + 31 * min), t0 + 31 * min)
        assertEquals("rings once the 30 min are up, Jo still heard", Route.HEARD, later.ring)
    }

    @Test fun `a hear from inside the 30 min that has gone stale doesn't ring late`() {
        var e = LookingFor.step(Entry(t0, t0, 0L, true), quietSince(t0 + min), t0 + min).entry   // rang at +1
        e = LookingFor.step(e, quietSince(t0 + min), t0 + 17 * min).entry                        // quiet again, armed
        e = LookingFor.step(e, quietSince(t0 + 20 * min), t0 + 20 * min).entry                   // heard at +20, too soon
        val late = LookingFor.step(e, quietSince(t0 + 20 * min), t0 + 31 * min)
        assertNull("Jo went quiet again since +20: no ring at +31", late.ring)
        assertTrue(late.entry.armed)
        assertEquals("the stale hear is dropped", t0 + 31 * min, late.entry.sinceMs)
        assertEquals("heard again later rings", Route.HEARD, LookingFor.step(late.entry, quietSince(t0 + 32 * min), t0 + 32 * min).ring)
        assertEquals("connected now rings", Route.BLUETOOTH,
            LookingFor.step(e, Seen(t0 + 20 * min, t0 + 20 * min, connectedNow = true), t0 + 31 * min).ring)
    }

    @Test fun `a shorter quiet rule (debug hook) is used`() {
        var e = LookingFor.step(Entry(t0, t0, 0L, true), quietSince(t0 + 1_000), t0 + 1_000).entry
        e = LookingFor.step(e, quietSince(t0 + 1_000), t0 + 12_000, quietMs = 10_000).entry
        assertTrue(e.armed)
    }
}
