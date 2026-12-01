package com.bitchat.android.model

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** MoshGrid's Wi-Fi Aware / RTT hint bits in announcement TLV 0x05 (docs/ANNOUNCEMENT_GOSSIP.md). */
class MoshCapabilityHintsTest {
    @After fun clear() { PeerCapabilities.setRuntimeHints(aware = false, rtt = false) }

    @Test fun `golden bits`() {
        assertEquals(1L shl 48, PeerCapabilities.MOSH_WIFI_AWARE.rawValue)
        assertEquals(1L shl 49, PeerCapabilities.MOSH_WIFI_RTT.rawValue)
    }

    @Test fun `golden encoding with private media, aware and rtt`() {
        val all = PeerCapabilities(PeerCapabilities.PRIVATE_MEDIA.rawValue or (1L shl 48) or (1L shl 49))
        assertArrayEquals(byteArrayOf(0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x03), all.encoded())
        assertEquals(all, PeerCapabilities.decode(all.encoded()))
    }

    @Test fun `the announcement carries only the hints this phone has now`() {
        fun announced() = IdentityAnnouncement.forLocalPeer("", ByteArray(32), ByteArray(32)).capabilities!!
        assertEquals(PeerCapabilities.LOCAL_SUPPORTED, announced())
        PeerCapabilities.setRuntimeHints(aware = true, rtt = false)
        assertTrue(announced().contains(PeerCapabilities.MOSH_WIFI_AWARE))
        assertFalse(announced().contains(PeerCapabilities.MOSH_WIFI_RTT))
        assertTrue(announced().contains(PeerCapabilities.PRIVATE_MEDIA))
    }

    @Test fun `rtt is never advertised without aware`() {
        PeerCapabilities.setRuntimeHints(aware = false, rtt = true)
        assertEquals(PeerCapabilities.LOCAL_SUPPORTED, PeerCapabilities.localAnnounced())
    }
}
