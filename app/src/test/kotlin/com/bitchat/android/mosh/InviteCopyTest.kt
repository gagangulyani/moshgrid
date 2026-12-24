package com.bitchat.android.mosh

import com.bitchat.android.mosh.InviteCopy.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Boards InviteOpened and InviteExpired: "Ask Maya", and a link that has expired. */
class InviteCopyTest {
    @Test fun `an opened link asks once, with the friend's name on the button`() {
        val d = InviteCopy.dialog("Maya", expired = false, pasted = false, internetOn = true, keyStart = "ab12")
        assertEquals(InviteCopy.Dialog("Add Maya?", "Maya sent you this link. You'll see each other on Find and can call each other for help.",
            "Ask Maya", "Cancel"), d)
    }

    @Test fun `an expired link offers to scan a code instead`() {
        assertEquals(InviteCopy.Dialog("This link has expired", "Ask Maya for a new one, or scan Maya's code when you're together.",
            "Scan a code", "Close"), InviteCopy.dialog("Maya", expired = true, pasted = true, internetOn = true, keyStart = "ab12"))
    }

    @Test fun `with the internet off it says where to turn it on, and has no Ask`() {
        val d = InviteCopy.dialog("Maya", expired = false, pasted = false, internetOn = false, keyStart = "ab12")
        assertEquals("Invites travel over the internet. Turn on Use internet in Phone check, then open the link again.", d.text)
        assertNull(d.yes)
    }

    @Test fun `a link from the clipboard says whose key it is`() {
        val d = InviteCopy.dialog("Maya", expired = false, pasted = true, internetOn = true, keyStart = "ab12")
        assertEquals("Invite from your clipboard: add Maya?", d.title)
        assertTrue(d.text.endsWith("\n\nMaya's key starts ab12. If you weren't expecting an invite from Maya, check it with them first."))
    }

    @Test fun `what sending says`() {
        assertEquals("Asked Maya. They show as waiting until they accept.", InviteCopy.result(Result.SENT, "Maya"))
        assertEquals("This link has expired. Ask Maya for a new one.", InviteCopy.result(Result.EXPIRED, "Maya"))
        assertEquals("You're already friends.", InviteCopy.result(Result.ALREADY_FRIENDS, "Maya"))
        assertEquals("That's your own invite link.", InviteCopy.result(Result.MINE, "Maya"))
        assertEquals("Couldn't send yet. Check your connection and try again.", InviteCopy.result(Result.NOT_READY, "Maya"))
        assertFalse(InviteCopy.result(Result.SENT, "Maya").contains("alert", ignoreCase = true))
    }
}
