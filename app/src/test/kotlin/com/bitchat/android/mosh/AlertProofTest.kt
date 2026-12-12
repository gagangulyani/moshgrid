package com.bitchat.android.mosh

import com.bitchat.android.ui.mosh.alertHeadline
import com.bitchat.android.ui.mosh.alertPeople
import com.bitchat.android.ui.mosh.alertPlaceNow
import com.bitchat.android.ui.mosh.withWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertProofTest {
    private fun ring(kind: Int, reply: Int) = Ring("a-1", kind, Ring.REASON_NONE, reply, "", 5L)

    @Test fun only_received_and_on_my_way_count_as_answers() {
        assertEquals(AlertAnswer.REACHED, AlertProof.answerOf(ring(Ring.RECEIVED, Ring.RECEIVED_LOUD)))
        assertEquals(AlertAnswer.REACHED_QUIET, AlertProof.answerOf(ring(Ring.RECEIVED, Ring.RECEIVED_QUIET)))
        assertEquals(AlertAnswer.COMING, AlertProof.answerOf(ring(Ring.ANSWERED, Ring.REPLY_ON_MY_WAY)))
        assertNull(AlertProof.answerOf(ring(Ring.ANSWERED, Ring.REPLY_OK)))
        assertNull(AlertProof.answerOf(ring(Ring.RING, Ring.REPLY_NONE)))
    }

    @Test fun on_the_way_is_never_taken_back_by_a_late_receipt() {
        val coming = AlertSaid(AlertAnswer.COMING, 10)
        assertEquals(coming, AlertProof.merge(coming, AlertSaid(AlertAnswer.REACHED, 20)))
        assertEquals(coming, AlertProof.merge(AlertSaid(AlertAnswer.REACHED, 5), coming))
        assertEquals(AlertAnswer.REACHED, AlertProof.merge(AlertSaid(AlertAnswer.REACHED_QUIET, 5), AlertSaid(AlertAnswer.REACHED, 6)).answer)
    }

    private fun people(routes: Map<String, MoshRoute>, said: Map<String, AlertSaid> = emptyMap()) = alertPeople(routes, said) { it }

    @Test fun sent_is_never_called_received() {
        val p = people(mapOf("Ben" to MoshRoute.MESH_AND_NOSTR, "Jo" to MoshRoute.QUEUED, "Sam" to MoshRoute.NONE))
        assertEquals(listOf("Sent, not confirmed", "Waiting for signal", "Can't reach them yet"), p.map { it.words })
        assertEquals("No answer yet", alertHeadline(p, null, null, HERE).first)
    }

    @Test fun nobody_reachable_does_not_claim_success() {
        assertEquals("Not sent yet", alertHeadline(people(mapOf("Ben" to MoshRoute.NONE)), null, null, HERE).first)
        assertEquals("Nobody gets this yet", alertHeadline(emptyList(), null, null, HERE).first)
    }

    @Test fun whoever_is_coming_is_first_and_in_the_headline() {
        val p = people(mapOf("Ben" to MoshRoute.MESH, "Priya" to MoshRoute.MESH), mapOf("Ben" to AlertSaid(AlertAnswer.REACHED, 1), "Priya" to AlertSaid(AlertAnswer.COMING, 1)))
        assertEquals(listOf("Priya", "Ben"), p.map { it.name })
        assertEquals("Priya is on the way" to "210 m from you, said so 1 min ago. Friends see where you are.", alertHeadline(p, 61_000, "210 m", HERE))
        assertEquals("Said so just now. Your phone doesn't have your location yet.", alertHeadline(p, 0, null, alertPlaceNow(null)).second)
    }

    @Test fun ready_made_words_join_what_is_written() {
        assertEquals("By the stage", withWords("", "By the stage"))
        assertEquals("Red cap, by the stage", withWords("Red cap, ", "By the stage"))
    }

    @Test fun a_timed_out_alert_goes_away_and_late_copies_do_not_bring_it_back() {
        var now = 1_000L
        val s = FriendStateStore({ now })
        val alert = HelpAlert("a-1", 0.5, 0.25, 5f, "", now)
        s.apply("ben", alert)
        assertFalse(s.endHelp("ben", "a-0")); assertTrue(s.endHelp("ben", "a-1"))
        now += 1_000
        assertEquals(HelpChange.NONE, s.apply("ben", alert.copy(raisedAtMs = now)))
        assertTrue(s.activeHelp.value.isEmpty())
    }

    @Test fun an_old_place_is_not_called_where_you_are() {
        assertEquals("Friends see where you are.", alertPlaceNow(60_000))
        assertEquals("Friends see where you were 2 h ago.", alertPlaceNow(125 * 60_000L))
    }

    @Test fun a_late_copy_of_an_old_alert_does_not_hide_the_one_that_is_on() {
        val now = 60 * 60_000L
        val s = FriendStateStore({ now })
        s.apply("ben", HelpAlert("b", 0.5, 0.25, 5f, "", now))
        assertEquals(HelpChange.NONE, s.apply("ben", HelpAlert("a", 0.5, 0.25, 5f, "", now - 30 * 60_000L)))
        assertEquals(HelpChange.NONE, s.apply("ben", HelpCancel("a", now - 20 * 60_000L)))
        assertEquals("b", s.activeHelp.value["ben"]?.alertId)
    }

    @Test fun an_end_that_arrives_before_its_alert_still_ends_it() {
        val s = FriendStateStore({ 1_000L })
        assertFalse(s.endHelp("ben", "a-1"))
        assertEquals(HelpChange.NONE, s.apply("ben", HelpAlert("a-1", 0.5, 0.25, 5f, "", 1_000L)))
    }

    private companion object { const val HERE = "Friends see where you are." }
}
