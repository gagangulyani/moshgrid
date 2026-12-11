package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnOffStateTest {

    @Test
    fun `on by default and never off`() {
        val s = TurnOffState()
        assertFalse(s.off)
        assertEquals(0L, s.offForMs(nowMs = 5_000))
    }

    @Test
    fun `turning off remembers when`() {
        val s = TurnOffState().turnedOff(nowMs = 1_000)
        assertTrue(s.off)
        assertEquals(1_000L, s.offSinceMs)
    }

    @Test
    fun `turning off again keeps the first time`() {
        val s = TurnOffState().turnedOff(nowMs = 1_000).turnedOff(nowMs = 9_000)
        assertEquals(1_000L, s.offSinceMs)
    }

    @Test
    fun `time off is now minus when it was turned off`() {
        val s = TurnOffState().turnedOff(nowMs = 1_000)
        assertEquals(3_600_000L, s.offForMs(nowMs = 3_601_000))
    }

    @Test
    fun `a clock set back counts as no time off`() {
        val s = TurnOffState().turnedOff(nowMs = 10_000)
        assertEquals(0L, s.offForMs(nowMs = 2_000))
    }

    @Test
    fun `off with no saved time counts as no time off`() {
        assertEquals(0L, TurnOffState(off = true, offSinceMs = null).offForMs(nowMs = 2_000))
    }

    @Test
    fun `turning on forgets the time`() {
        val s = TurnOffState().turnedOff(nowMs = 1_000).turnedOn()
        assertFalse(s.off)
        assertNull(s.offSinceMs)
    }
}
