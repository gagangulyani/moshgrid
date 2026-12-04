package com.bitchat.android.mosh

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** 1.7.6: sending kept Find results to MoshGrid's server, only after a yes that said so. */
@RunWith(RobolectricTestRunner::class)
class MoshImproveSendTest {
    private fun prefs() = MoshPrefs(
        RuntimeEnvironment.getApplication().getSharedPreferences("improve-send-test", Context.MODE_PRIVATE).also { it.edit().clear().commit() })
    private val r = FindResults.Session(0, null).finish(true, 90_000, "1.7.6")
    private val hour = 3_600_000L
    private val delay = { 3 * hour }

    @Test fun `the line is what the server accepts`() {
        assertEquals("found|1-3 min|no signal|none|0|not asked|1.7.6", r.line())
    }

    @Test fun `a yes from 1_7_5 keeps but never sends until asked again`() {
        val p = prefs(); p.improveOptIn = true  // 1.7.5 saved only this
        assertTrue(MoshImprove.needsSendAnswer(p))
        MoshImprove.record(p, r, now = 0, delayMs = delay)
        assertEquals(1, MoshImprove.stored(p).size)
        assertFalse(MoshImprove.due(p, now = 100 * hour))
    }

    @Test fun `a new yes queues each search and sends it hours later`() {
        val p = prefs(); MoshImprove.setOptIn(p, true)
        assertFalse(MoshImprove.needsSendAnswer(p))
        MoshImprove.record(p, r, now = 0, delayMs = delay)
        MoshImprove.record(p, r, now = hour, delayMs = delay)
        assertFalse(MoshImprove.due(p, now = 3 * hour - 1))
        assertTrue(MoshImprove.due(p, now = 3 * hour))
        assertEquals("""{"v":1,"results":["${r.line()}","${r.line()}"]}""", MoshImprove.batchBody(p))
    }

    @Test fun `saying yes to sending queues what was kept`() {
        val p = prefs(); p.improveOptIn = true
        MoshImprove.record(p, r, now = 0, delayMs = delay)
        MoshImprove.answerSend(p, true, now = 10 * hour, delayMs = delay)
        assertFalse(MoshImprove.needsSendAnswer(p))
        assertTrue(MoshImprove.due(p, now = 13 * hour))
    }

    @Test fun `saying no to sending keeps collecting on the phone only`() {
        val p = prefs(); p.improveOptIn = true
        MoshImprove.answerSend(p, false, now = 0, delayMs = delay)
        assertFalse(MoshImprove.needsSendAnswer(p))
        MoshImprove.record(p, r, now = 0, delayMs = delay)
        assertEquals(1, MoshImprove.stored(p).size)
        assertFalse(MoshImprove.due(p, now = 100 * hour))
    }

    @Test fun `a sent batch leaves the queue`() {
        val p = prefs(); MoshImprove.setOptIn(p, true)
        MoshImprove.record(p, r, now = 0, delayMs = delay)
        val sent = MoshImprove.unsent(p)
        MoshImprove.onSent(p, sent, code = 204, now = 3 * hour, delayMs = delay)
        assertTrue(MoshImprove.unsent(p).isEmpty())
        assertFalse(MoshImprove.due(p, now = 100 * hour))
        assertEquals(1, MoshImprove.stored(p).size)  // still listed in You
    }

    @Test fun `results added while sending stay queued`() {
        val p = prefs(); MoshImprove.setOptIn(p, true)
        MoshImprove.record(p, r, now = 0, delayMs = delay)
        val sent = MoshImprove.unsent(p)
        MoshImprove.record(p, r, now = 3 * hour, delayMs = delay)
        MoshImprove.onSent(p, sent, code = 204, now = 3 * hour, delayMs = delay)
        assertEquals(1, MoshImprove.unsent(p).size)
        assertTrue(MoshImprove.due(p, now = 6 * hour))
    }

    @Test fun `a failed send tries again in an hour`() {
        val p = prefs(); MoshImprove.setOptIn(p, true)
        MoshImprove.record(p, r, now = 0, delayMs = delay)
        MoshImprove.onSent(p, MoshImprove.unsent(p), code = null, now = 3 * hour, delayMs = delay)
        assertEquals(1, MoshImprove.unsent(p).size)
        assertFalse(MoshImprove.due(p, now = 4 * hour - 1))
        assertTrue(MoshImprove.due(p, now = 4 * hour))
    }

    @Test fun `a batch the server refuses is dropped, not retried forever`() {
        val p = prefs(); MoshImprove.setOptIn(p, true)
        MoshImprove.record(p, r, now = 0, delayMs = delay)
        MoshImprove.onSent(p, MoshImprove.unsent(p), code = 400, now = 3 * hour, delayMs = delay)
        assertTrue(MoshImprove.unsent(p).isEmpty())
    }

    @Test fun `turning it off deletes the queue too`() {
        val p = prefs(); MoshImprove.setOptIn(p, true)
        MoshImprove.record(p, r, now = 0, delayMs = delay)
        MoshImprove.setOptIn(p, false)
        assertTrue(MoshImprove.unsent(p).isEmpty())
        assertFalse(MoshImprove.due(p, now = 100 * hour))
    }

    @Test fun `the wait is between 2 and 8 hours`() {
        repeat(200) { val d = MoshImprove.randomDelayMs(); assertTrue(d in 2 * hour..8 * hour) }
    }
}
