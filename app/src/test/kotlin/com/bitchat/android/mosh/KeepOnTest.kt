package com.bitchat.android.mosh

import com.bitchat.android.mosh.KeepOn.Facts
import com.bitchat.android.mosh.KeepOn.Row
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepOnTest {
    private val ok = Facts(unrestricted = true, backgroundRestricted = false, losesPermissions = false, maker = "Google")

    @Test fun `a phone with everything set has nothing left`() = assertEquals(0, KeepOn.left(ok))

    @Test fun `makers that stop apps get their own row, others don't`() {
        for (m in listOf("Xiaomi", "POCO", "Redmi", "OPPO", "realme", "vivo", "iQOO", "OnePlus")) assertEquals(m, Row.AUTOSTART, KeepOn.makerRow(m))
        assertEquals(Row.SLEEPING, KeepOn.makerRow("samsung"))
        assertEquals(null, KeepOn.makerRow("Google"))
        assertEquals(listOf(Row.BATTERY, Row.UNUSED_APPS), KeepOn.rows(ok))
        assertEquals(listOf(Row.BATTERY, Row.AUTOSTART, Row.UNUSED_APPS), KeepOn.rows(ok.copy(maker = "Xiaomi")))
    }

    @Test fun `battery counts as done only when unrestricted and not restricted`() {
        assertFalse(KeepOn.done(Row.BATTERY, ok.copy(unrestricted = false)))
        assertFalse(KeepOn.done(Row.BATTERY, ok.copy(backgroundRestricted = true)))
        assertTrue(KeepOn.done(Row.BATTERY, ok))
    }

    @Test fun `a maker switch Android can't read waits for the person`() {
        val x = ok.copy(maker = "Xiaomi")
        assertEquals(1, KeepOn.left(x))
        assertEquals(0, KeepOn.left(x.copy(confirmed = setOf(Row.AUTOSTART))))
    }

    @Test fun `a row the phone doesn't allow can be passed, so nobody is stuck`() {
        val stuck = ok.copy(unrestricted = false, losesPermissions = true)
        assertEquals(2, KeepOn.left(stuck))
        assertEquals(0, KeepOn.left(stuck.copy(confirmed = setOf(Row.BATTERY, Row.UNUSED_APPS))))
    }

    @Test fun `left counts in words for the button`() {
        assertEquals("1 left before you can go on", KeepOn.leftLine(1))
        assertEquals("3 left before you can go on", KeepOn.leftLine(3))
    }
}
