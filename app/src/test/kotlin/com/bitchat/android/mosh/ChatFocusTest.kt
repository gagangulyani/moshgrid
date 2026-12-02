package com.bitchat.android.mosh

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatFocusTest {
    @Test fun `the open chat on screen is being read`() {
        assertTrue(ChatFocus.isViewing("contact_ben", "contact_ben", appOnScreen = true))
    }

    @Test fun `a chat left open behind the lock screen or another app is not being read`() {
        assertFalse(ChatFocus.isViewing("contact_ben", "contact_ben", appOnScreen = false))
    }

    @Test fun `another chat is not being read`() {
        assertFalse(ChatFocus.isViewing("contact_ben", "contact_jo", appOnScreen = true))
        assertFalse(ChatFocus.isViewing(null, "contact_jo", appOnScreen = true))
    }
}
