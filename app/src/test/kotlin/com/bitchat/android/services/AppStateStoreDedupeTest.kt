package com.bitchat.android.services

import com.bitchat.android.model.BitchatMessage
import com.bitchat.android.model.DeliveryStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Date

// The fallback race can deliver one message twice (mesh, then internet) with the same id.
class AppStateStoreDedupeTest {
    @Before
    fun setUp() {
        AppStateStore.resumePrivateConversationsAfterPanic()
        AppStateStore.clear()
    }

    @After
    fun tearDown() {
        AppStateStore.resumePrivateConversationsAfterPanic()
        AppStateStore.clear()
    }

    @Test
    fun `same id over mesh and nostr is stored once`() {
        val overMesh = BitchatMessage(
            id = "dedupe-message",
            sender = "friend",
            content = "hello",
            timestamp = Date(1),
            isPrivate = true,
            deliveryStatus = DeliveryStatus.Sent
        )
        val overNostr = overMesh.copy(deliveryStatus = DeliveryStatus.Delivered("me", Date(2)))

        assertTrue(AppStateStore.addPrivateMessage("peer-a", overMesh))
        assertFalse(AppStateStore.addPrivateMessage("peer-a", overNostr))

        assertEquals(1, AppStateStore.privateMessages.value.values.flatten().count { it.id == "dedupe-message" })
    }

    @Test
    fun `same id under the mesh peer ID and then the internet (Noise key) ID is stored once`() {
        // Both-at-once sends: the Bluetooth copy is filed under the friend's mesh peer ID, the internet copy
        // under their Noise key. Synthetic IDs only.
        val meshPeer = "aaaa1111aaaa1111"
        val noiseKeyHex = "0b".repeat(32)
        val overMesh = BitchatMessage(
            id = "both-paths-message",
            sender = "Jo",
            content = "hello",
            timestamp = Date(1),
            isPrivate = true,
            senderPeerID = meshPeer
        )
        val overNostr = overMesh.copy(senderPeerID = noiseKeyHex)

        assertTrue(AppStateStore.addPrivateMessage(meshPeer, overMesh))
        assertFalse(AppStateStore.addPrivateMessage(noiseKeyHex, overNostr))
        assertTrue(AppStateStore.hasSeenMessage("both-paths-message"))

        assertEquals(1, AppStateStore.privateMessages.value.values.flatten().count { it.id == "both-paths-message" })
    }
}
