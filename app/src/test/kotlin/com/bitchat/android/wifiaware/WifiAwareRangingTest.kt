package com.bitchat.android.wifiaware

import android.net.wifi.rtt.RangingResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Close-range Find's Wi-Fi Aware hooks (design §3.6b). */
@RunWith(RobolectricTestRunner::class)
class WifiAwareRangingTest {
    @After fun clear() {
        WifiAwareController.setIdlePaused(false)
        WifiAwareController.setRangingResponder(false)
        WifiAwareController.resetFindHoldsForTest()
    }

    @Test fun `a successful measurement becomes a sample`() =
        assertEquals(RangeSample(4_200, 600, 1_234L), RangeSample.of(RangingResult.STATUS_SUCCESS, 4_200, 600, 1_234L))

    @Test fun `a failed measurement is no sample`() =
        assertNull(RangeSample.of(RangingResult.STATUS_FAIL, 4_200, 600, 1_234L))

    @Test fun `a negative distance is no sample`() = assertNull(RangeSample.of(RangingResult.STATUS_SUCCESS, -1, 0, 1L))

    @Test fun `a friend Wi-Fi Aware cannot reach gives null, not a hang`() = runBlocking {
        assertNull(WifiAwareController.rangeTo("0011223344556677").first())
    }

    @Test fun `an accepted Find session keeps Wi-Fi Aware from resting`() {
        val hold = WifiAwareController.acquireFindHold()
        WifiAwareController.setIdlePaused(true)
        assertFalse("Find holds rest off", WifiAwareController.isIdlePaused())
        hold.close()
        assertTrue("rest resumes once Find ends", WifiAwareController.isIdlePaused())
        hold.close()  // closing twice is harmless
        assertTrue(WifiAwareController.isIdlePaused())
    }

    @Test fun `the ranging responder is off until Find turns it on`() {
        assertFalse(WifiAwareController.rangingResponder)
        WifiAwareController.setRangingResponder(true)
        assertTrue(WifiAwareController.rangingResponder)
    }
}
