package com.bitchat.android.mesh

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AtAGigTest {
    @Test
    fun `it can only run above 15 percent`() {
        assertTrue(AtAGig.canStart(16))
        assertFalse(AtAGig.canStart(15))
    }
}
