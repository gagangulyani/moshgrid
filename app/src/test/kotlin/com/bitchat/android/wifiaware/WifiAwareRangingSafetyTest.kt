package com.bitchat.android.wifiaware

import android.app.Application
import android.net.wifi.aware.WifiAwareManager
import android.net.wifi.rtt.WifiRttManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Close-range Find ranging must never run unless switched on, and must back off a friend it can't reach. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class WifiAwareRangingSafetyTest {
    private val peer = "0011223344556677"
    private val sample = RangeSample(2_000, 300, 1L)

    @After fun clear() {
        WifiAwareController.setRangingEnabled(false)
        WifiAwareController.resetRangingSeamsForTest()
        WifiAwareController.resetFindHoldsForTest()
    }

    // --- kill switch ---

    @Test fun `ranging is off by default`() = assertFalse(WifiAwareController.rangingEnabled)

    @Test fun `while ranging is off rangeTo emits nothing and never measures`() = runTest {
        var attempts = 0
        WifiAwareController.rangeAttempt = { attempts++; RangeAttempt.Measured(sample) }
        assertEquals(emptyList<RangeSample?>(), WifiAwareController.rangeTo(peer).toList())
        assertEquals(0, attempts)
    }

    @Test fun `while ranging is off a friend's Find can't turn the responder on`() {
        WifiAwareController.rttFeature = { true }
        WifiAwareController.acquireRangingResponder()
        assertFalse(WifiAwareController.rangingResponder)
    }

    @Test fun `switching ranging off turns the responder off`() {
        WifiAwareController.rttFeature = { true }
        WifiAwareController.setRangingEnabled(true)
        WifiAwareController.acquireRangingResponder()
        assertTrue(WifiAwareController.rangingResponder)
        WifiAwareController.setRangingEnabled(false)
        assertFalse(WifiAwareController.rangingResponder)
    }

    @Test fun `the responder stays on until the last Find session ends`() {
        WifiAwareController.rttFeature = { true }
        WifiAwareController.setRangingEnabled(true)
        val a = WifiAwareController.acquireRangingResponder()
        val b = WifiAwareController.acquireRangingResponder()
        a.close()
        a.close()  // closing twice doesn't release the other session
        assertTrue(WifiAwareController.rangingResponder)
        b.close()
        assertFalse(WifiAwareController.rangingResponder)
    }

    @Test fun `the rtt capability bit needs the switch on and working Wi-Fi RTT`() {
        val ok = RttSupport.Status(feature = true, available = true, locationOn = true, permitted = true)
        assertFalse(WifiAwareController.rttHint(switchOn = false, rtt = ok))
        assertTrue(WifiAwareController.rttHint(switchOn = true, rtt = ok))
        assertFalse(WifiAwareController.rttHint(true, ok.copy(feature = false)))
        assertFalse(WifiAwareController.rttHint(true, ok.copy(available = false)))
    }

    @Test fun `a measurement finished after ranging was switched off is dropped`() = runTest {
        WifiAwareController.setRangingEnabled(true)
        WifiAwareController.rangeAttempt = {
            WifiAwareController.setRangingEnabled(false)
            RangeAttempt.Measured(sample)
        }
        assertEquals(emptyList<RangeSample?>(), WifiAwareController.rangeTo(peer).toList())
    }

    // --- restart-crash fix ---

    @Test fun `without Wi-Fi RTT the responder stays off`() {
        WifiAwareController.setRangingEnabled(true)
        WifiAwareController.rttFeature = { false }
        WifiAwareController.acquireRangingResponder()
        assertFalse(WifiAwareController.rangingResponder)
    }

    @Test fun `publish asks for ranging only with Wi-Fi RTT`() {
        assertFalse(WifiAwareMeshService.publishRanging(requested = true, rttFeature = false))
        assertFalse(WifiAwareMeshService.publishRanging(requested = false, rttFeature = true))
        assertTrue(WifiAwareMeshService.publishRanging(requested = true, rttFeature = true))
    }

    @Test fun `a phone that refuses ranging still publishes and subscribes`() {
        val publishes = mutableListOf<Boolean>()
        var subscribed = false
        val ranging = WifiAwareMeshService.startPublishThenSubscribe(
            ranging = true,
            publish = { r -> publishes += r; if (r) throw IllegalArgumentException("ranging not supported") },
            subscribe = { subscribed = true },
        )
        assertEquals(listOf(true, false), publishes)
        assertFalse(ranging)
        assertTrue(subscribed)
    }

    @Test fun `a phone that accepts ranging publishes once`() {
        val publishes = mutableListOf<Boolean>()
        var subscribed = false
        val ranging = WifiAwareMeshService.startPublishThenSubscribe(true, { publishes += it }, { subscribed = true })
        assertEquals(listOf(true), publishes)
        assertTrue(ranging)
        assertTrue(subscribed)
    }

    // --- capability refresh ---

    @Test fun `the Aware state receiver also hears Wi-Fi RTT turning on or off`() {
        val filter = WifiAwareController.awareStateFilter()
        assertTrue(filter.hasAction(WifiAwareManager.ACTION_WIFI_AWARE_STATE_CHANGED))
        assertTrue(filter.hasAction(WifiRttManager.ACTION_WIFI_RTT_STATE_CHANGED))
    }

    // --- per-friend backoff ---

    @Test fun `a friend that never answers is retried more slowly then given up`() = runTest {
        WifiAwareController.setRangingEnabled(true)
        var attempts = 0
        WifiAwareController.rangeAttempt = { attempts++; RangeAttempt.Failed }
        val emitted = WifiAwareController.rangeTo(peer).toList()
        assertEquals(RangeBackoff.GIVE_UP_FAILURES, attempts)
        assertEquals(List(RangeBackoff.GIVE_UP_FAILURES) { null }, emitted)
        // Gaps after failures 1..7: 500, 500, 2 s, 4 s, 8 s, 15 s, 15 s.
        assertEquals(45_000L, currentTime)
        assertEquals(RangingState.GaveUp, WifiAwareController.rangingState(peer))
    }

    @Test fun `a given-up friend stays given up until the Find session ends`() = runTest {
        val hold = WifiAwareController.acquireFindHold()
        WifiAwareController.setRangingEnabled(true)
        var attempts = 0
        WifiAwareController.rangeAttempt = { attempts++; RangeAttempt.Failed }
        WifiAwareController.rangeTo(peer).toList()
        attempts = 0

        assertEquals(listOf<RangeSample?>(null), WifiAwareController.rangeTo(peer).toList())
        assertEquals("no radio work once given up", 0, attempts)

        hold.close()
        assertEquals(RangingState.Trying, WifiAwareController.rangingState(peer))
    }

    @Test fun `a good reading resets the failures`() = runTest {
        WifiAwareController.setRangingEnabled(true)
        var n = 0
        // Fail 7 times, succeed, then fail 7 more: never 8 in a row, so never given up.
        WifiAwareController.rangeAttempt = {
            n++
            if (n == 8) RangeAttempt.Measured(sample) else RangeAttempt.Failed
        }
        val seen = mutableListOf<RangeSample?>()
        try {
            WifiAwareController.rangeTo(peer).collect { s ->
                seen += s
                if (seen.size == 8) assertEquals(RangingState.Working, WifiAwareController.rangingState(peer))
                if (seen.size == 15) throw StopCollecting()
            }
        } catch (_: StopCollecting) {}
        assertEquals(15, seen.size)
        assertEquals(sample, seen[7])
        assertEquals(RangingState.Trying, WifiAwareController.rangingState(peer))
    }

    @Test fun `a working reading marks the friend Working`() = runTest {
        WifiAwareController.setRangingEnabled(true)
        WifiAwareController.rangeAttempt = { RangeAttempt.Measured(sample) }
        var got: RangeSample? = null
        try {
            WifiAwareController.rangeTo(peer).collect { got = it; throw StopCollecting() }
        } catch (_: StopCollecting) {}
        assertEquals(sample, got)
        assertEquals(RangingState.Working, WifiAwareController.rangingState(peer))
        assertEquals(RangingState.Working, WifiAwareController.rangingStates.value[peer])
    }

    @Test fun `no Wi-Fi RTT on this phone marks the friend Unsupported`() = runTest {
        WifiAwareController.setRangingEnabled(true)
        WifiAwareController.rangeAttempt = { RangeAttempt.Unsupported }
        var got: RangeSample? = sample
        try {
            WifiAwareController.rangeTo(peer).collect { got = it; throw StopCollecting() }
        } catch (_: StopCollecting) {}
        assertNull(got)
        assertEquals(RangingState.Unsupported, WifiAwareController.rangingState(peer))
    }

    private class StopCollecting : RuntimeException()
}
