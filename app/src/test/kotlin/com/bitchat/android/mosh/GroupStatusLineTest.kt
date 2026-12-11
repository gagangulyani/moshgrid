package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Synthetic keys and names only (AGENTS.md privacy rules).
class GroupStatusLineTest {
    private val jo = "c".repeat(64)
    private val priya = "b".repeat(64)
    private fun st(vararg s: Pair<String, GroupDelivery>) = s.associate { (k, d) -> k to MemberStatus(d, 0L) }
    private fun line(status: Map<String, MemberStatus>, ageMs: Long, left: Set<String> = emptySet()) =
        groupStatusLine(status, left, triedFromMs = 1_000_000L, nowMs = 1_000_000L + ageMs)

    @Test fun `nothing for 90 s, then grey while someone still hasn't it`() {
        val s = st(jo to GroupDelivery.SENT, priya to GroupDelivery.DELIVERED)
        assertEquals(StatusLine.NONE, line(s, STILL_TRYING_AFTER_MS - 1))
        assertEquals(StatusLine.STILL_TRYING, line(s, STILL_TRYING_AFTER_MS))
        assertEquals(StatusLine.STILL_TRYING, line(s, GROUP_RETRY_FOR_MS - 1))
    }

    @Test fun `everyone has it, or only people who left don't, no line`() {
        assertEquals(StatusLine.NONE, line(st(jo to GroupDelivery.DELIVERED, priya to GroupDelivery.READ), GROUP_RETRY_FOR_MS))
        assertEquals(StatusLine.NONE, line(st(jo to GroupDelivery.WAITING, priya to GroupDelivery.DELIVERED), STILL_TRYING_AFTER_MS, left = setOf(jo)))
    }

    @Test fun `retries over and nobody has it, red Not sent`() {
        assertEquals(StatusLine.NOT_SENT, line(st(jo to GroupDelivery.WAITING, priya to GroupDelivery.SENT), GROUP_RETRY_FOR_MS))
        // Someone has it: no red line (Message info says who doesn't).
        assertEquals(StatusLine.NONE, line(st(jo to GroupDelivery.WAITING, priya to GroupDelivery.DELIVERED), GROUP_RETRY_FOR_MS))
    }

    @Test fun `try again puts an old message back in the retries`() {
        val s = GroupStore({ "a".repeat(64) })
        val me = GroupMember("a".repeat(64), "", "Ana")
        s.create("g-1", "Camp crew", me, listOf(GroupMember(jo, "", "Jo")), 100)
        s.addOutgoing("g-1", "m-1", GroupMessage.TEXT, "main stage at 4?", 1_000L)
        val since = 1_000L + GROUP_RETRY_FOR_MS
        assertTrue(s.undelivered(since).isEmpty())
        assertEquals(listOf("m-1"), s.undelivered(since, retried = { _, id -> id == "m-1" }).map { it.second.id })
    }
}
