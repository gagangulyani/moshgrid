package com.bitchat.android.mosh

import com.bitchat.android.mosh.monitor.StopCause
import com.bitchat.android.mosh.monitor.StopLog.Stop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StopAlertTest {
    private val min = 60_000L
    private val beat = 1_000_000_000L
    /** A 2-hour battery stop that just ended. */
    private val stop = Stop(beat, 120, StopCause.BATTERY)
    private val now = beat + 121 * min

    private fun tell(s: Stop? = stop, nowMs: Long = now, seen: Long = 0, told: Long = 0, onScreen: Boolean = false) =
        StopAlert.shouldTell(s, nowMs, seen, told, onScreen)

    @Test fun `a long stop that just ended is told once, while MoshGrid isn't on screen`() {
        assertTrue(tell())
        assertFalse("told already", tell(told = beat))
        assertFalse("seen in the bell", tell(seen = beat))
        assertFalse("the bell shows it", tell(onScreen = true))
    }

    @Test fun `nothing to tell for short stops, restarts, updates or crashes`() {
        assertFalse(tell(Stop(beat, 10, StopCause.BATTERY), nowMs = beat + 11 * min))
        for (c in listOf(StopCause.PHONE_RESTARTED, StopCause.UPDATED, StopCause.CRASHED)) assertFalse(c.name, tell(stop.copy(cause = c)))
        assertFalse(tell(null))
    }

    @Test fun `an old stop is never told late, when the service restarts for another reason`() =
        assertFalse(tell(nowMs = now + 4 * 60 * min))

    @Test fun `two short texts, back on or still off`() {
        assertEquals("MoshGrid was off for 2 h" to "Friends couldn't find you. Tap to fix.", StopAlert.text(StopAlert.Kind.WAS_OFF, stop))
        assertEquals("MoshGrid is off" to "Friends can't find you. Tap to turn it back on.", StopAlert.text(StopAlert.Kind.IS_OFF, stop))
    }

    @Test fun `people who set up before this step are asked once, only if something is left`() {
        assertTrue(KeepOn.askExisting(asked = false, left = 2))
        assertFalse(KeepOn.askExisting(asked = true, left = 2))
        assertFalse(KeepOn.askExisting(asked = false, left = 0))
    }
}
