package com.bitchat.android.ui.mosh

import org.junit.Assert.assertTrue
import org.junit.Test

class FlashFrameTest {
    @Test fun `flashes at most twice a second`() {
        // Count off-to-on transitions over 10 s sampled every 10 ms.
        var flashes = 0; var last = false
        for (t in 0L..10_000L step 10) { val on = flashFrameOn(t, reducedMotion = false); if (on && !last) flashes++; last = on }
        assertTrue("flashes=$flashes", flashes in 5..20)
    }

    @Test fun `reduced motion is a steady colour`() {
        assertTrue((0L..5_000L step 50).all { flashFrameOn(it, reducedMotion = true) })
    }
}
