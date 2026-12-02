package com.bitchat.android.mosh

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TakeOverTest {
    @Test fun `never opened directly over the lock screen (the full-screen intent does that)`() {
        assertFalse(TakeOver.openDirectly(locked = true, appInFront = true, canDrawOverApps = true))
    }

    @Test fun `unlocked, it opens when MoshGrid is in front or may draw over other apps`() {
        assertTrue(TakeOver.openDirectly(locked = false, appInFront = true, canDrawOverApps = false))
        assertTrue(TakeOver.openDirectly(locked = false, appInFront = false, canDrawOverApps = true))
    }

    @Test fun `unlocked in another app without permission, the heads-up notification is all`() {
        assertFalse(TakeOver.openDirectly(locked = false, appInFront = false, canDrawOverApps = false))
    }
}
