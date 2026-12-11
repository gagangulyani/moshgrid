package com.bitchat.android.services

import com.bitchat.android.model.BitchatMessage
import com.bitchat.android.model.BitchatMessageType
import com.bitchat.android.mosh.DeletedMessage
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Date

// Synthetic names and ids only (AGENTS.md privacy rules).
class DeleteRulesTest {
    private val jo = "contact_aa"
    // Jo's phone shows up under her mesh ID or her Nostr alias; both resolve to her chat.
    private val canonical: (String) -> String = { id -> when (id) { "meshjo", "nostr_jo", jo -> jo; else -> id } }
    private fun msg(from: String?, type: BitchatMessageType = BitchatMessageType.Message, content: String = "see you at the bar") =
        BitchatMessage(id = "t1", sender = "Jo", content = content, type = type, timestamp = Date(1_000L), isPrivate = true, senderPeerID = from)

    private fun decide(target: BitchatMessage?, seen: Boolean = false, friend: Boolean = true) =
        DeleteRules.decide(target, jo, canonical, seen, friend)

    @Test fun `the author's own text message is deleted`() {
        assertEquals(DeleteRules.Outcome.APPLY, decide(msg("meshjo")))
        assertEquals(DeleteRules.Outcome.APPLY, decide(msg("nostr_jo")))
    }

    @Test fun `a message someone else wrote is never touched`() {
        // My own message in Jo's chat (sender is my peer ID), and a message from Priya.
        assertEquals(DeleteRules.Outcome.REFUSE, decide(msg("mymeshid")))
        assertEquals(DeleteRules.Outcome.REFUSE, decide(msg("contact_bb")))
        assertEquals(DeleteRules.Outcome.REFUSE, decide(msg(null)))
    }

    @Test fun `only text messages in this version`() {
        assertEquals(DeleteRules.Outcome.REFUSE, decide(msg("meshjo", BitchatMessageType.Image)))
        assertEquals(DeleteRules.Outcome.REFUSE, decide(msg("meshjo", BitchatMessageType.Audio)))
    }

    @Test fun `a repeat changes nothing but is acked`() {
        assertEquals(DeleteRules.Outcome.ALREADY, decide(msg("meshjo", content = DeletedMessage.MARK)))
    }

    @Test fun `not here yet is remembered, gone already is just acked`() {
        assertEquals(DeleteRules.Outcome.EARLY, decide(null))
        assertEquals(DeleteRules.Outcome.ALREADY, decide(null, seen = true))
    }

    @Test fun `an early delete is kept only from a friend`() {
        assertEquals(DeleteRules.Outcome.REFUSE, decide(null, friend = false))
        // Gone already, or their own message here: fine from anyone.
        assertEquals(DeleteRules.Outcome.ALREADY, decide(null, seen = true, friend = false))
        assertEquals(DeleteRules.Outcome.APPLY, decide(msg("meshjo"), friend = false))
    }
}
