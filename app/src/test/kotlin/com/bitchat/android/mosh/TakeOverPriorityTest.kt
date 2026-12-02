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
}
