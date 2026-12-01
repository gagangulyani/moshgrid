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
}
