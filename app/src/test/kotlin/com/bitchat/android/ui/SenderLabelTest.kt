package com.bitchat.android.ui

import com.bitchat.android.model.BitchatMessage
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Date

class SenderLabelTest {
    private fun msg(sender: String, peer: String?) = BitchatMessage(
        id = "m1", sender = sender, content = "hi", timestamp = Date(1), isPrivate = true, senderPeerID = peer
    )

    @Test
    fun friend_message_shows_the_saved_name_instead_of_anon() {
        val names = mapOf("contact_aa11" to "Sam")
        assertEquals("Sam", senderLabel(msg("anon", "contact_aa11"), names::get))
        assertEquals("Sam", senderLabel(msg("", "contact_aa11"), names::get))
    }

    @Test
    fun non_friend_keeps_the_name_it_came_with() {
        assertEquals("anon#beef", senderLabel(msg("anon#beef", "nostr_1234")) { null })
        assertEquals("anon", senderLabel(msg("anon", null)) { "unused" })
    }
}
