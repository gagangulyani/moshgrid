package com.bitchat.android.mosh

import com.bitchat.android.model.BitchatMessage
import com.bitchat.android.model.BitchatMessageType
import com.bitchat.android.services.DeleteOutbox
import com.bitchat.android.ui.quotedText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

// Synthetic names only (AGENTS.md privacy rules).
class DeletedMessageTest {
    private fun m(type: BitchatMessageType = BitchatMessageType.Message, content: String = "on my way", private: Boolean = true, sender: String = "Ana") =
        BitchatMessage(id = "t1", sender = sender, content = content, type = type, timestamp = Date(1L), isPrivate = private)

    @Test fun `only my own 1-1 text messages offer delete for everyone`() {
        assertTrue(DeletedMessage.canDeleteForEveryone(m(), mine = true))
        assertFalse(DeletedMessage.canDeleteForEveryone(m(), mine = false))
        assertFalse(DeletedMessage.canDeleteForEveryone(m(type = BitchatMessageType.Image), mine = true))
        assertFalse(DeletedMessage.canDeleteForEveryone(m(private = false), mine = true))
        assertFalse(DeletedMessage.canDeleteForEveryone(m(sender = "system"), mine = true))
        assertFalse(DeletedMessage.canDeleteForEveryone(m(content = DeletedMessage.MARK), mine = true))
    }

    @Test fun `copy`() {
        assertEquals("You deleted this message", DeletedMessage.text(mine = true))
        assertEquals("This message was deleted", DeletedMessage.text(mine = false))
        assertEquals("Jo may have read it already.", DeletedMessage.confirmBody("Jo"))   // board MessageDelete
        assertEquals("They may have read it already.", DeletedMessage.groupConfirmBody("Camp crew"))
        assertEquals("Waiting for Jo", DeletedMessage.statusLine(DeleteOutbox.State.WAITING, "Jo"))
        assertEquals("Deleted for Jo", DeletedMessage.statusLine(DeleteOutbox.State.DONE, "Jo"))
        assertEquals("Couldn't reach Jo", DeletedMessage.statusLine(DeleteOutbox.State.GAVE_UP, "Jo"))
        assertNull(DeletedMessage.statusLine(null, "Jo"))
        assertEquals("Waiting for 2 of 3", DeletedMessage.groupStatusLine(1, 3))
        assertEquals("Deleted for everyone", DeletedMessage.groupStatusLine(3, 3))
    }

    @Test fun `a deleted message never shows its old text when quoted`() {
        assertEquals("Deleted message", quotedText(m(content = DeletedMessage.MARK)))
    }

    @Test fun `the mark can't be typed`() {
        assertTrue(DeletedMessage.MARK.startsWith("\u0000"))
    }

    @Test fun `incoming text can't carry the deleted mark`() {
        assertEquals("moshgrid:deleted", DeletedMessage.cleanIncoming(DeletedMessage.MARK))
        assertEquals("hi", DeletedMessage.cleanIncoming("\u0000\u0000hi"))
        assertEquals("on my way", DeletedMessage.cleanIncoming("on my way"))
    }

    @Test fun `only a private message can read as deleted`() {
        assertFalse(DeletedMessage.isDeleted(m(content = DeletedMessage.MARK, private = false)))
    }

    @Test fun `mine is decided by peer id, not nickname`() {
        val me = "1111222233334444"
        // A friend who calls themselves "Ana" too: not mine, so no Delete for everyone.
        val theirs = m(sender = "Ana").copy(senderPeerID = "contact_jo")
        assertFalse(DeletedMessage.isMine(theirs, me))
        assertFalse(DeletedMessage.canDeleteForEveryone(theirs, DeletedMessage.isMine(theirs, me)))
        assertTrue(DeletedMessage.isMine(m(sender = "someone else").copy(senderPeerID = me), me))
    }
}
