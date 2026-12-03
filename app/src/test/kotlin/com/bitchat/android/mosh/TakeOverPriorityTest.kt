package com.bitchat.android.mosh

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TakeOverPriorityTest {
    @Test fun `a ring never replaces an Alert on screen`() {
        assertFalse(TakeOver.replaces(showing = TakeOver.KIND_HELP, incoming = TakeOver.KIND_RING))
    }

    @Test fun `an Alert replaces a ring`() {
        assertTrue(TakeOver.replaces(showing = TakeOver.KIND_RING, incoming = TakeOver.KIND_HELP))
    }

    @Test fun `a second Alert doesn't hide the first (its notification still rings)`() {
        assertFalse(TakeOver.replaces(showing = TakeOver.KIND_HELP, incoming = TakeOver.KIND_HELP))
    }

    @Test fun `nothing showing, anything opens`() {
        assertTrue(TakeOver.replaces(showing = null, incoming = TakeOver.KIND_RING))
    }

    // 1.7.5: a friend asking me to light up rings like a call; an Alert still outranks it.
    @Test fun `a light-up ask never covers an Alert, and an Alert covers it`() {
        assertFalse(TakeOver.replaces(showing = TakeOver.KIND_HELP, incoming = TakeOver.KIND_FLASH))
        assertTrue(TakeOver.replaces(showing = TakeOver.KIND_FLASH, incoming = TakeOver.KIND_HELP))
    }

    @Test fun `a ring and a light-up ask take turns, newest on top`() {
        assertTrue(TakeOver.replaces(showing = TakeOver.KIND_RING, incoming = TakeOver.KIND_FLASH))
        assertTrue(TakeOver.replaces(showing = TakeOver.KIND_FLASH, incoming = TakeOver.KIND_RING))
        assertTrue(TakeOver.replaces(showing = null, incoming = TakeOver.KIND_FLASH))
    }
}
