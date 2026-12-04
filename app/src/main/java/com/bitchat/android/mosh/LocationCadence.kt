package com.bitchat.android.mosh

/**
 * How often to ask Android for a location fix (1.7.5, battery). Before, every 15 s, which kept GPS on
 * nearly all the time even with the phone on a table. A still phone asks once a minute; it speeds up for
 * [MOVING_WINDOW_MS] after Android's significant-motion sensor fires, always while my Help is on, and to
 * [SEARCH_MS] while a friend is finding me and I agreed to stay put. No sensor: it never slows down.
 */
class LocationCadence(private val motionSensor: Boolean, startedAtMs: Long = Long.MIN_VALUE / 2) {
    private var lastMotionMs = startedAtMs

    @Synchronized fun onMotion(atMs: Long) { lastMotionMs = atMs }

    /** [findOpen]: Find is on screen, so walking toward a friend must move me on the compass straight away. */
    @Synchronized fun intervalMs(nowMs: Long, helpOn: Boolean, beingFound: Boolean, findOpen: Boolean = false): Long = when {
        beingFound || findOpen -> SEARCH_MS
        helpOn || !motionSensor -> MOVING_MS
        nowMs - lastMotionMs < MOVING_WINDOW_MS -> MOVING_MS
        else -> STILL_MS
    }

    companion object {
        const val SEARCH_MS = 4_000L
        const val MOVING_MS = 15_000L
        const val STILL_MS = 60_000L
        const val MOVING_WINDOW_MS = 120_000L
    }
}
