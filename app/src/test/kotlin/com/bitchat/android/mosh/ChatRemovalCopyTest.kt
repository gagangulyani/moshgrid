package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Test

/** 1.8 (W5.2): the Clear / Delete chat questions say plainly that only this phone is affected. */
class ChatRemovalCopyTest {
    @Test fun `clear keeps the chat`() {
        assertEquals(Triple("Clear chat with Jo?", "Messages are removed from this phone only.", "Clear chat"),
            ChatRemovalCopy.of(ChatRemoval.CLEAR, "Jo", ChatRemovalCopy.Kind.PERSON))
    }

    @Test fun `delete says the chat comes back with a new message`() {
        assertEquals(Triple("Delete chat with Jo?",
            "Messages are removed from this phone only. The chat comes back when there's a new message.", "Delete chat"),
            ChatRemovalCopy.of(ChatRemoval.DELETE, "Jo", ChatRemovalCopy.Kind.PERSON))
    }

    @Test fun `deleting a group chat does not leave the group`() {
        assertEquals("Messages are removed from this phone only. You stay in the group. The chat comes back when there's a new message.",
            ChatRemovalCopy.of(ChatRemoval.DELETE, "Band", ChatRemovalCopy.Kind.GROUP).second)
        assertEquals("Messages are removed from this phone only. You're already out of the group.",
            ChatRemovalCopy.of(ChatRemoval.DELETE, "Band", ChatRemovalCopy.Kind.LEFT_GROUP).second)
    }
}
