package com.bitchat.android.mosh

import com.bitchat.android.ui.mosh.alertHeadline
import com.bitchat.android.ui.mosh.alertPeople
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
        assertEquals("No answer yet", alertHeadline(p, null, null, true).first)
    }

    @Test fun nobody_reachable_does_not_claim_success() {
        assertEquals("Not sent yet", alertHeadline(people(mapOf("Ben" to MoshRoute.NONE)), null, null, true).first)
        assertEquals("Nobody gets this yet", alertHeadline(emptyList(), null, null, true).first)
    }

    @Test fun whoever_is_coming_is_first_and_in_the_headline() {
        val p = people(mapOf("Ben" to MoshRoute.MESH, "Priya" to MoshRoute.MESH), mapOf("Ben" to AlertSaid(AlertAnswer.REACHED, 1), "Priya" to AlertSaid(AlertAnswer.COMING, 1)))
        assertEquals(listOf("Priya", "Ben"), p.map { it.name })
        assertEquals("Priya is on the way" to "210 m from you, said so 1 min ago. Friends see where you are.", alertHeadline(p, 61_000, "210 m", true))
        assertEquals("Said so just now. Your phone doesn't have your location yet.", alertHeadline(p, 0, null, false).second)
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

    @Test fun an_alert_silent_for_a_day_goes_and_comes_back_with_their_phone() {
        var now = 1_000L
        val s = FriendStateStore({ now })
        val alert = HelpAlert("a-1", 0.5, 0.25, 5f, "", now)
        s.apply("ben", alert)
        assertTrue(s.expireHelp().isEmpty())
        now += FriendStateStore.HELP_SILENT_MS + 1
        assertEquals(setOf("ben"), s.expireHelp())
        assertEquals(HelpChange.NEW, s.apply("ben", alert.copy(raisedAtMs = now)))
    }
}
