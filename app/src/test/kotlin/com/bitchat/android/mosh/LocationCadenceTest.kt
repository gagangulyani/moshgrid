package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 1.7.5 battery: a fix every 15 s kept GPS on nearly all the time, even on a table. Still phones ask
 * once a minute; moving, Help on, or a friend finding me (stay put) ask often.
 */
class LocationCadenceTest {
    private val c = LocationCadence(motionSensor = true)

    @Test fun `a phone that hasn't moved asks once a minute`() {
        assertEquals(LocationCadence.STILL_MS, c.intervalMs(nowMs = 10 * 60_000, helpOn = false, beingFound = false))
    }

    @Test fun `moving asks every 15 s for two minutes after the last movement`() {
        c.onMotion(atMs = 1_000)
        assertEquals(LocationCadence.MOVING_MS, c.intervalMs(1_000 + LocationCadence.MOVING_WINDOW_MS - 1, false, false))
        assertEquals(LocationCadence.STILL_MS, c.intervalMs(1_000 + LocationCadence.MOVING_WINDOW_MS, false, false))
    }

    @Test fun `my Help alert always asks often`() {
        assertEquals(LocationCadence.MOVING_MS, c.intervalMs(10 * 60_000, helpOn = true, beingFound = false))
    }

    @Test fun `a friend finding me gets my position every few seconds`() {
        assertEquals(LocationCadence.SEARCH_MS, c.intervalMs(10 * 60_000, helpOn = false, beingFound = true))
    }

    @Test fun `without a motion sensor it never slows down`() {
        assertEquals(LocationCadence.MOVING_MS, LocationCadence(motionSensor = false).intervalMs(10 * 60_000, false, false))
    }

    @Test fun `just started counts as moving, so the first minutes stay fresh`() {
        val fresh = LocationCadence(motionSensor = true, startedAtMs = 0)
        assertEquals(LocationCadence.MOVING_MS, fresh.intervalMs(60_000, false, false))
    }

    @Test fun `Find on screen asks every few seconds, so walking toward a friend moves me on the compass`() {
        assertEquals(LocationCadence.SEARCH_MS, c.intervalMs(10 * 60_000, helpOn = false, beingFound = false, findOpen = true))
    }
}
