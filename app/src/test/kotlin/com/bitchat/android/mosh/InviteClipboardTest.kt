package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InviteClipboardTest {
    private class Flag : InviteClipboard.Store { var done = false; override fun checked() = done; override fun markChecked() { done = true } }

    @Test fun `the clipboard is read once per install, then never again`() {
        val flag = Flag()
        var reads = 0
        val gate = InviteClipboard(flag, freshInstall = true) { reads++; "hello" }
        assertEquals("hello", gate.takeOnce())
        assertEquals(null, gate.takeOnce())
        assertEquals(1, reads)
        assertTrue(flag.done)
    }

    @Test fun `an unreadable clipboard still uses up the one check`() {
        val flag = Flag()
        val gate = InviteClipboard(flag, freshInstall = true) { null }
        assertEquals(null, gate.takeOnce())
        assertTrue(flag.done)
    }

    @Test fun `nothing is read when the check already happened`() {
        val flag = Flag().apply { done = true }
        var read = false
        assertEquals(null, InviteClipboard(flag, freshInstall = true) { read = true; "x" }.takeOnce())
        assertFalse(read)
    }

    @Test fun `an update never reads the clipboard (only a fresh install can have a copied invite)`() {
        val flag = Flag()
        var read = false
        assertEquals(null, InviteClipboard(flag, freshInstall = false) { read = true; "x" }.takeOnce())
        assertFalse(read)
        assertTrue(flag.done)
    }
}
