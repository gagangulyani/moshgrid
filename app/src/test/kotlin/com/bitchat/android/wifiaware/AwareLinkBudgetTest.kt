package com.bitchat.android.wifiaware

import org.junit.Assert.assertEquals
import org.junit.Test

class AwareLinkBudgetTest {
    private val friends = setOf("f1", "f2", "f3")
    private fun decide(peer: String, linked: Set<String>, pending: Set<String> = emptySet()) =
        AwareLinkBudget.decide(peer, linked, pending) { it in friends }

    @Test fun `opens while fewer than two links are in use`() {
        assertEquals(AwareLinkBudget.Decision.Open, decide("s1", emptySet()))
        assertEquals(AwareLinkBudget.Decision.Open, decide("s2", setOf("s1")))
    }

    @Test fun `a pending open counts against the budget`() {
        assertEquals(AwareLinkBudget.Decision.Refuse, decide("s3", setOf("s1"), pending = setOf("s2")))
    }

    @Test fun `a stranger is refused when two links are in use`() {
        assertEquals(AwareLinkBudget.Decision.Refuse, decide("s3", setOf("s1", "s2")))
    }

    @Test fun `a friend takes a stranger's link when full`() {
        assertEquals(AwareLinkBudget.Decision.OpenEvicting("s1"), decide("f1", setOf("f2", "s1")))
    }

    @Test fun `a friend is refused when every link is a friend's`() {
        assertEquals(AwareLinkBudget.Decision.Refuse, decide("f3", setOf("f1", "f2")))
    }

    @Test fun `a peer already linked or pending is not counted against itself`() {
        assertEquals(AwareLinkBudget.Decision.Open, decide("s1", setOf("s1", "s2")))
        assertEquals(AwareLinkBudget.Decision.Open, decide("s2", setOf("s1"), pending = setOf("s2")))
    }

    @Test fun `a friend never evicts a stranger whose link is still opening`() {
        // Only established links can be given up; tearing down a half-open path wastes the setup.
        assertEquals(AwareLinkBudget.Decision.Refuse, decide("f1", setOf("f2"), pending = setOf("s1")))
    }
}
