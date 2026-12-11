package com.bitchat.android.mosh

import com.bitchat.android.model.DeliveryStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class SendRuleAndTicksTest {
    private fun at(lat: Double, lon: Double, t: Long) = LocationUpdate(lat, lon, 5f, t, 50)
    // 0.0001 degrees of latitude is about 11.1 m.
    private val tenMetres = 0.00009
    private val sixteenMetres = 0.000144

    @Test fun sends_first_fix() = assertTrue(shouldSend(null, at(0.0, 0.0, 0), 0))
    @Test fun does_not_send_after_10m_and_60s() = assertFalse(shouldSend(at(0.0, 0.0, 0), at(tenMetres, 0.0, 60_000), 60_000))
    @Test fun sends_after_16m() = assertTrue(shouldSend(at(0.0, 0.0, 0), at(sixteenMetres, 0.0, 30_000), 30_000))
    @Test fun sends_after_120s_without_moving() = assertTrue(shouldSend(at(0.0, 0.0, 0), at(0.0, 0.0, 120_000), 120_000))

    @Test
    fun distance_of_one_degree_latitude_is_about_111km() {
        assertEquals(111_195.0, distanceM(0.0, 0.0, 1.0, 0.0), 50.0)
    }

    @Test fun sending_is_clock() = assertEquals(Tick.CLOCK, tickFor(DeliveryStatus.Sending))
    @Test fun sent_is_one_grey() = assertEquals(Tick.ONE_GREY, tickFor(DeliveryStatus.Sent))
    @Test fun delivered_is_two_grey() = assertEquals(Tick.TWO_GREY, tickFor(DeliveryStatus.Delivered("x", Date(0))))
    @Test fun read_is_two_blue() = assertEquals(Tick.TWO_BLUE, tickFor(DeliveryStatus.Read("x", Date(0))))
    @Test fun failed_is_not_sent() = assertEquals(Tick.NOT_SENT, tickFor(DeliveryStatus.Failed("x")))
    @Test fun partially_delivered_is_two_grey() = assertEquals(Tick.TWO_GREY, tickFor(DeliveryStatus.PartiallyDelivered(1, 2)))

    // 1.8: time alone never turns a message red; after 90 s in the outbox a grey line says it is still trying.
    @Test fun sent_a_day_ago_is_still_one_grey_tick() = assertEquals(Tick.ONE_GREY, tickFor(DeliveryStatus.Sent))
    @Test fun no_line_before_90_s() =
        assertEquals(StatusLine.NONE, statusLineFor(DeliveryStatus.Sent, waitingSinceMs = 0, nowMs = 89_999))
    @Test fun still_trying_after_90_s_in_the_outbox() {
        assertEquals(StatusLine.STILL_TRYING, statusLineFor(DeliveryStatus.Sent, waitingSinceMs = 0, nowMs = 90_000))
        assertEquals(StatusLine.STILL_TRYING, statusLineFor(DeliveryStatus.Sending, waitingSinceMs = 0, nowMs = 600_000))
    }
    @Test fun no_line_when_the_outbox_does_not_hold_it() =
        assertEquals(StatusLine.NONE, statusLineFor(DeliveryStatus.Sent, waitingSinceMs = null, nowMs = 600_000))
    @Test fun no_line_once_delivered() {
        assertEquals(StatusLine.NONE, statusLineFor(DeliveryStatus.Delivered("x", Date(0)), waitingSinceMs = 0, nowMs = 600_000))
        assertEquals(StatusLine.NONE, statusLineFor(DeliveryStatus.Read("x", Date(0)), waitingSinceMs = 0, nowMs = 600_000))
    }
    @Test fun failed_is_the_red_line() =
        assertEquals(StatusLine.NOT_SENT, statusLineFor(DeliveryStatus.Failed("x"), waitingSinceMs = null, nowMs = 0))
    @Test fun line_copy() {
        assertEquals("Not delivered yet · still trying", statusLineText(StatusLine.STILL_TRYING))
        assertEquals("Not sent · Tap to try again", statusLineText(StatusLine.NOT_SENT))
        assertEquals(null, statusLineText(StatusLine.NONE))
    }

    // Receiver: written more than 10 minutes before it arrived.
    @Test fun arrived_late_after_more_than_10_minutes() {
        assertFalse(arrivedLate(writtenAtMs = 0, receivedAtMs = 600_000))
        assertTrue(arrivedLate(writtenAtMs = 0, receivedAtMs = 600_001))
        assertFalse(arrivedLate(writtenAtMs = 0, receivedAtMs = null))
    }
    @Test fun arrived_late_copy() = assertEquals("sent 22:31 · arrived late", arrivedLateText(0) { "22:31" })

    @Test fun last_known_fix_picks_the_newest_recent_one() {
        val now = 1_000_000L
        assertEquals("b", freshestRecent(listOf(now - 60_000L to "a", now - 5_000L to "b"), now))
    }

    @Test fun last_known_fix_ignores_old_and_future_fixes() {
        val now = 1_000_000L
        assertEquals(null, freshestRecent(listOf(now - LAST_KNOWN_MAX_AGE_MS - 1 to "old", now + 1 to "future"), now))
        assertEquals(null, freshestRecent(emptyList<Pair<Long, String>>(), now))
    }
}
