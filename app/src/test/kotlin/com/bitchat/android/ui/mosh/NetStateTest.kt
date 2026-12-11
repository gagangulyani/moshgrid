package com.bitchat.android.ui.mosh

import org.junit.Assert.assertEquals
import org.junit.Test

class NetStateTest {
    @Test
    fun `own relay up but not answering shows slow internet`() {
        assertEquals(NetState.NOT_ANSWERING, netStateFor(true, true, ownRelayUp = true, anyRelayUp = true, ownRelayAnswering = false))
    }

    @Test
    fun `own relay up and answering is connected`() {
        assertEquals(NetState.CONNECTED, netStateFor(true, true, ownRelayUp = true, anyRelayUp = true, ownRelayAnswering = true))
    }

    @Test
    fun `switch off and offline win over relay state`() {
        assertEquals(NetState.OFF, netStateFor(false, true, true, true, false))
        assertEquals(NetState.OFFLINE, netStateFor(true, false, true, true, false))
    }

    @Test
    fun `backup and connecting unchanged`() {
        assertEquals(NetState.BACKUP, netStateFor(true, true, ownRelayUp = false, anyRelayUp = true, ownRelayAnswering = true))
        assertEquals(NetState.CONNECTING, netStateFor(true, true, ownRelayUp = false, anyRelayUp = false, ownRelayAnswering = true))
    }
}
