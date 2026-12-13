package com.bitchat.android.ui.mosh

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadingWobbleTest {
    private fun at(deg: Double?, calibrate: Boolean = false) = Compass(deg, available = true, needsCalibration = calibrate)

    @Test fun a_still_phone_does_not_redraw_and_a_turn_does() {
        assertFalse(worthShowing(at(90.0), at(90.4)))
        assertFalse(worthShowing(at(359.8), at(0.3)))
        assertTrue(worthShowing(at(90.0), at(91.2)))
        assertTrue(worthShowing(at(359.5), at(0.9)))
    }

    @Test fun losing_the_direction_or_needing_calibration_always_shows() {
        assertTrue(worthShowing(at(90.0), at(null)))
        assertTrue(worthShowing(at(null), at(90.0)))
        assertTrue(worthShowing(at(90.0), at(90.1, calibrate = true)))
        assertFalse(worthShowing(at(null), at(null)))
    }
}
