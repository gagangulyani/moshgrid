package com.bitchat.android.services

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayAnswerWatchTest {
    private var now = 1_000_000L
    private val watch = RelayAnswerWatch({ now })

    @Test
    fun `answering when nothing was sent yet`() {
        assertTrue(watch.answering())
    }

    @Test
    fun `one missed OK is not enough to call it down`() {
        watch.sent("a")
        now += RelayAnswerWatch.OK_WAIT_MS + 1
        assertTrue(watch.answering())
    }

    @Test
    fun `two missed OKs in a row mark the relay not answering`() {
        watch.sent("a"); watch.sent("b")
        now += RelayAnswerWatch.OK_WAIT_MS + 1
        assertFalse(watch.answering())
    }

    @Test
    fun `an OK in between resets the count`() {
        watch.sent("a")
        now += RelayAnswerWatch.OK_WAIT_MS + 1
        watch.answering()
        watch.sent("b"); watch.ok("b")
        watch.sent("c")
        now += RelayAnswerWatch.OK_WAIT_MS + 1
        assertTrue(watch.answering())
    }

    @Test
    fun `an OK that arrives in time is not a miss`() {
        watch.sent("a"); watch.sent("b")
        now += 2_000
        watch.ok("a"); watch.ok("b")
        now += RelayAnswerWatch.OK_WAIT_MS
        assertTrue(watch.answering())
    }

    @Test
    fun `not answering holds for at least 30 s even if an OK comes back`() {
        watch.sent("a"); watch.sent("b")
        now += RelayAnswerWatch.OK_WAIT_MS + 1
        assertFalse(watch.answering())
        watch.sent("c"); now += 1_000; watch.ok("c")
        assertFalse(watch.answering())
        now += RelayAnswerWatch.HOLD_DOWN_MS
        assertTrue(watch.answering())
    }

    @Test
    fun `stays down after 30 s when no OK came back`() {
        watch.sent("a"); watch.sent("b")
        now += RelayAnswerWatch.OK_WAIT_MS + 1
        assertFalse(watch.answering())
        now += RelayAnswerWatch.HOLD_DOWN_MS * 3
        assertFalse(watch.answering())
    }

    @Test
    fun `an OK for an id never sent is ignored`() {
        watch.sent("a"); watch.sent("b")
        now += RelayAnswerWatch.OK_WAIT_MS + 1
        assertFalse(watch.answering())
        now += RelayAnswerWatch.HOLD_DOWN_MS
        watch.ok("zzz")
        assertFalse(watch.answering())
    }

    @Test
    fun `reset forgets everything`() {
        watch.sent("a"); watch.sent("b")
        now += RelayAnswerWatch.OK_WAIT_MS + 1
        assertFalse(watch.answering())
        watch.reset()
        assertTrue(watch.answering())
    }

    @Test
    fun `onDown fires once per outage`() {
        var downs = 0
        val w = RelayAnswerWatch({ now }) { downs++ }
        w.sent("a"); w.sent("b")
        now += RelayAnswerWatch.OK_WAIT_MS + 1
        w.answering(); w.answering()
        org.junit.Assert.assertEquals(1, downs)
    }
}
