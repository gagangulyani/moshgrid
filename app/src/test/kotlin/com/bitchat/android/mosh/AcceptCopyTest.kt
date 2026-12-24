package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Board AcceptMaya: Accept asks once, because friends see where you are. */
class AcceptCopyTest {
    @Test fun `scanned my code`() {
        val c = AcceptCopy.of("Maya", AcceptCopy.How.CODE, sameNameFriend = false)
        assertEquals(AcceptCopy.Ask("Add Maya?", "Maya scanned your code. Friends see where you are and get your calls for help.", null, "Add Maya", "Not now"), c)
        assertEquals("Scanned your code", AcceptCopy.line(AcceptCopy.How.CODE))
    }

    @Test fun `used my link`() {
        val c = AcceptCopy.of("Maya", AcceptCopy.How.LINK, sameNameFriend = false)
        assertEquals("Maya used your link. Friends see where you are and get your calls for help.", c.text)
        assertEquals("Used your link", AcceptCopy.line(AcceptCopy.How.LINK))
    }

    @Test fun `over Bluetooth nothing proves they saw my code, so it says only if I just showed it`() {
        val c = AcceptCopy.of("Maya", AcceptCopy.How.NEARBY, sameNameFriend = false)
        assertTrue(c.text, c.text.startsWith("Only if you just showed Maya your code."))
        assertEquals("Scanned your code", AcceptCopy.line(AcceptCopy.How.NEARBY))
    }

    @Test fun `a friend with the same name gets the warning`() {
        assertEquals("Already have a friend called Maya? Check it's really them.", AcceptCopy.of("Maya", AcceptCopy.How.CODE, true).warning)
        assertNull(AcceptCopy.of("Maya", AcceptCopy.How.CODE, false).warning)
    }

    @Test fun `how a request came`() {
        assertEquals(AcceptCopy.How.LINK, AcceptCopy.how(inPerson = false, viaBluetooth = false))
        assertEquals(AcceptCopy.How.CODE, AcceptCopy.how(inPerson = true, viaBluetooth = false))
        assertEquals(AcceptCopy.How.NEARBY, AcceptCopy.how(inPerson = true, viaBluetooth = true))
    }

    @Test fun `the same name check ignores case and spaces`() {
        assertTrue(AcceptCopy.sameName("maya ", listOf("Jo", "Maya")))
        assertTrue(!AcceptCopy.sameName("Maya", listOf("Jo", "Mayank")))
    }

    @Test fun `a small second line says whose key it is, to check with them`() {
        assertEquals("Their key starts ab12 cd34.", AcceptCopy.of("Maya", AcceptCopy.How.LINK, false, keyStart = "ab12 cd34").key)
        assertEquals(null, AcceptCopy.of("Maya", AcceptCopy.How.LINK, false).key)
    }
}
