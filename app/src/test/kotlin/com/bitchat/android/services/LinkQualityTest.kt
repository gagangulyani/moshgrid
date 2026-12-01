package com.bitchat.android.services

import com.bitchat.android.mesh.MeshLink
import com.bitchat.android.mesh.MeshService
import com.bitchat.android.mosh.MoshNetworkGate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

class LinkQualityTest {

    @After
    fun reset() {
        InternetHealth.setForTest(relayUp = false, validated = true)
        MoshNetworkGate.internetAllowed = true
    }

    @Test
    fun `snapshot turns wall-clock last seen into ago and reads internet health`() {
        InternetHealth.setForTest(relayUp = true, validated = true)
        val mesh = mock<MeshService> {
            on { linkFor("aaaa1111aaaa1111") } doReturn MeshLink(true, 9_000L, true, 4_000L)
        }
        val s = LinkQuality.snapshot(mesh, "aaaa1111aaaa1111", "npub-synthetic", { it == "npub-synthetic" }, nowMs = { 10_000L })
        assertEquals(LinkSnapshot(true, 1_000L, true, 6_000L, internetAllowed = true, internetUp = true, nostrReachable = true), s)
    }

    @Test
    fun `no mesh peer gives no nearby links`() {
        MoshNetworkGate.internetAllowed = false
        val s = LinkQuality.snapshot(mock(), null, "npub-synthetic", { false }, nowMs = { 10_000L })
        assertEquals(LinkSnapshot(false, null, false, null, internetAllowed = false, internetUp = false, nostrReachable = false), s)
    }
}
