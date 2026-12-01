package com.bitchat.android.services

import android.content.Context
import android.os.Build
import com.bitchat.android.identity.SecureIdentityStateManager
import com.bitchat.android.mesh.MeshService
import com.bitchat.android.mesh.PeerInfo
import com.bitchat.android.model.BitchatMessage
import com.bitchat.android.model.DeliveryStatus
import com.bitchat.android.mosh.MessageStatusTimes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Date
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P], manifest = Config.NONE)
class MessageRouterTest {

    private val myPeerID = "1111222233334444"
    private val peerID = "aaaabbbbccccdddd"
    private val noiseKey = ByteArray(32) { 0x0B }

    private lateinit var mesh: MeshService
    private lateinit var router: MessageRouter
    private var fakeTime = 1_000_000L
    private var monoTime = 50_000L
    private val expired = mutableListOf<String>()
    private val nostrSends = mutableListOf<List<String>>()

    @Before
    fun setup() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences(
            "message-router-test-${UUID.randomUUID()}",
            Context.MODE_PRIVATE
        )
        val identityManager = SecureIdentityStateManager(prefs, testOnly = true)
        ContactDirectory.identityManagerProvider = { identityManager }

        mesh = mock()
        whenever(mesh.myPeerID).thenReturn(myPeerID)
        whenever(mesh.getPeerNicknames()).thenReturn(mapOf(peerID to "peer"))

        ContactDirectory.initialize(context) { mesh }

        MessageRouter.disableSchedulerForTesting = true
        MessageRouter.resetForTesting()
        AppStateStore.resumePrivateConversationsAfterPanic()
        AppStateStore.clear()
        fakeTime = 1_000_000L
        expired.clear()

        router = MessageRouter.getInstance(context, mesh)
        router.clock = { fakeTime }
        router.onMessageExpired = { expired.add(it) }
        // Default links mirror the mock: Bluetooth is ready when connected with a session.
        router.linkSnapshot = { peer, _ -> snapshot(bleReady = peer != null && mockReady(peer)) }
        whenever(mesh.sendPrivateMessageVia(any(), any(), any(), any(), any())).thenReturn(true)
        monoTime = 50_000L
        router.watchClock = { monoTime }
        nostrSends.clear()
        router.nostrSend = { content, to, nickname, id -> nostrSends += listOf(content, to, nickname, id) }
    }

    @After
    fun tearDown() {
        MessageRouter.resetForTesting()
        MessageRouter.disableSchedulerForTesting = false
        ContactDirectory.identityManagerProvider = { SecureIdentityStateManager(it) }
        MessageStatusTimes.clear()
        AppStateStore.clear()
    }

    @Test
    fun `queued message flushes after peer returns and session establishes`() {
        peerOffline()
        val result = router.sendPrivate("hello", peerID, "peer", "msg-1")

        assertEquals(MessageRouter.RouteResult.QUEUED, result)
        verify(mesh, never()).sendPrivateMessageVia(any(), any(), any(), any(), any())
        verify(mesh, never()).initiateNoiseHandshake(any())

        // Peer reappears without a session: handshake kicked immediately
        peerConnectedNoSession()
        router.onPeersUpdated(listOf(peerID))
        verify(mesh, times(1)).initiateNoiseHandshake(peerID)
        verify(mesh, never()).sendPrivateMessageVia(any(), any(), any(), any(), any())

        // Session established: queued message is sent
        peerReady()
        router.onSessionEstablished(peerID)
        verify(mesh, times(1)).sendPrivateMessageVia(RoutePath.BLUETOOTH, "hello", peerID, "peer", "msg-1")
    }

    @Test
    fun `scheduler retries handshake with capped backoff`() {
        peerConnectedNoSession()
        val result = router.sendPrivate("hello", peerID, "peer", "msg-1")
        assertEquals(MessageRouter.RouteResult.QUEUED, result)
        verify(mesh, times(1)).initiateNoiseHandshake(peerID) // immediate kick at enqueue
        clearInvocations(mesh)

        router.tickOutbox() // backoff (5s) not yet elapsed
        verify(mesh, never()).initiateNoiseHandshake(any())

        fakeTime += 6_000
        router.tickOutbox() // attempt 2, next in 15s
        verify(mesh, times(1)).initiateNoiseHandshake(peerID)

        fakeTime += 7_000
        router.tickOutbox() // too early
        verify(mesh, times(1)).initiateNoiseHandshake(peerID)

        fakeTime += 9_000
        router.tickOutbox() // attempt 3, next in 30s
        verify(mesh, times(2)).initiateNoiseHandshake(peerID)

        fakeTime += 31_000
        router.tickOutbox() // attempt 4, next in 60s
        verify(mesh, times(3)).initiateNoiseHandshake(peerID)

        fakeTime += 61_000
        router.tickOutbox() // attempt 5, capped at 60s
        verify(mesh, times(4)).initiateNoiseHandshake(peerID)
    }

    @Test
    fun `expired entries are dropped and reported`() {
        peerOffline()
        router.sendPrivate("old message", peerID, "peer", "msg-old")

        fakeTime += 86_400_001L
        router.tickOutbox()

        assertEquals(listOf("msg-old"), expired)

        // Nothing left to flush even when the peer becomes reachable
        peerReady()
        router.tickOutbox()
        verify(mesh, never()).sendPrivateMessageVia(any(), any(), any(), any(), any())
    }

    @Test
    fun `outbox cap evicts oldest and preserves order`() {
        peerOffline()
        repeat(101) { i ->
            router.sendPrivate("content-$i", peerID, "peer", "msg-$i")
        }

        assertEquals(listOf("msg-0"), expired)

        peerReady()
        router.onSessionEstablished(peerID)
        verify(mesh, times(100)).sendPrivateMessageVia(eq(RoutePath.BLUETOOTH), any(), eq(peerID), any(), any())
        verify(mesh, times(1)).sendPrivateMessageVia(RoutePath.BLUETOOTH, "content-1", peerID, "peer", "msg-1")
        verify(mesh, times(1)).sendPrivateMessageVia(RoutePath.BLUETOOTH, "content-100", peerID, "peer", "msg-100")
        verify(mesh, never()).sendPrivateMessageVia(any(), eq("content-0"), any(), any(), any())
    }

    @Test
    fun `peer reappearance without pending messages does not kick handshake`() {
        peerConnectedNoSession()
        router.onPeersUpdated(listOf(peerID))
        verify(mesh, never()).initiateNoiseHandshake(any())
    }

    @Test
    fun `established session flushes directly without handshake retry state`() {
        peerReady()
        val result = router.sendPrivate("direct", peerID, "peer", "msg-direct")
        assertEquals(MessageRouter.RouteResult.MESH, result)
        verify(mesh, times(1)).sendPrivateMessageVia(RoutePath.BLUETOOTH, "direct", peerID, "peer", "msg-direct")
        verify(mesh, never()).initiateNoiseHandshake(any())
    }

    @Test
    fun `scheduler stops with the mesh service and restarts on rebind`() {
        MessageRouter.disableSchedulerForTesting = false
        MessageRouter.resetForTesting()
        val context = RuntimeEnvironment.getApplication()
        val running = MessageRouter.getInstance(context, mesh)
        assertTrue(running.isSchedulerRunning)

        running.stopOutboxScheduler()
        assertFalse(running.isSchedulerRunning)

        val rebound = MessageRouter.getInstance(context, mesh)
        assertTrue(rebound.isSchedulerRunning)
    }

    @Test
    fun `fresh bluetooth sends via mesh and registers in watch`() {
        router.linkSnapshot = { _, _ -> snapshot(bleReady = true) }
        val result = router.sendPrivate("hi", peerID, "peer", "msg-ble")

        assertEquals(MessageRouter.RouteResult.MESH, result)
        verify(mesh, times(1)).sendPrivateMessageVia(RoutePath.BLUETOOTH, "hi", peerID, "peer", "msg-ble")
        assertEquals(1, router.watch.size)
        assertTrue(nostrSends.isEmpty())
    }

    @Test
    fun `stale mesh send falls back to internet after NEARBY_CONFIRM_MS`() {
        var links = snapshot(bleReady = true)
        router.linkSnapshot = { _, _ -> links }
        router.sendPrivate("hi", peerID, "peer", "msg-race")

        links = snapshot(bleReady = true, bleSeenAgoMs = 200_000L, internet = true)
        monoTime += DeliveryWatch.NEARBY_CONFIRM_MS - 1
        router.tickOutbox()
        assertTrue(nostrSends.isEmpty())

        monoTime += 1
        router.tickOutbox()
        assertEquals(1, nostrSends.size)
        assertEquals("hi", nostrSends[0][0])
        assertEquals("peer", nostrSends[0][2])
        assertEquals("msg-race", nostrSends[0][3])
        verify(mesh, times(1)).sendPrivateMessageVia(any(), any(), any(), any(), any())
    }

    @Test
    fun `no second internet copy`() {
        var links = snapshot(bleReady = true)
        router.linkSnapshot = { _, _ -> links }
        val start = monoTime
        router.sendPrivate("hi", peerID, "peer", "msg-once")

        links = snapshot(bleReady = false, internet = true)
        monoTime = start + 6_000
        router.tickOutbox()
        assertEquals(1, nostrSends.size)

        monoTime = start + 12_000
        router.tickOutbox()
        monoTime = start + 30_000
        router.tickOutbox()

        assertEquals(1, nostrSends.size)
        verify(mesh, times(1)).sendPrivateMessageVia(any(), any(), any(), any(), any())

        // Wi-Fi was never tried, so the entry waits; WATCH_TTL_MS after the last copy ends it.
        monoTime = start + 6_000 + DeliveryWatch.WATCH_TTL_MS + 1
        router.tickOutbox()
        assertEquals(1, nostrSends.size)
        assertEquals(0, router.watch.size)
    }

    @Test
    fun `confirmation stops the race`() {
        var links = snapshot(bleReady = true)
        router.linkSnapshot = { _, _ -> links }
        router.sendPrivate("hi", peerID, "peer", "msg-confirmed")

        monoTime += 3_000
        MessageStatusTimes.record("msg-confirmed", DeliveryStatus.Delivered("peer", Date(fakeTime)), fakeTime)
        links = snapshot(bleReady = false, internet = true)
        monoTime += 3_000
        router.tickOutbox()

        assertTrue(nostrSends.isEmpty())
        assertEquals(0, router.watch.size)

        MessageRouter.resetForTesting()
        assertNull(MessageStatusTimes.onConfirmed)
    }

    @Test
    fun `internet off never falls back`() {
        var links = snapshot(bleReady = true)
        router.linkSnapshot = { _, _ -> links }
        val start = monoTime
        router.sendPrivate("hi", peerID, "peer", "msg-offline")

        links = snapshot(bleReady = false, internet = true).copy(internetAllowed = false)
        for (at in listOf(6_000L, 12_000L, 30_000L)) {
            monoTime = start + at
            router.tickOutbox()
        }

        assertTrue(nostrSends.isEmpty())
        monoTime = start + DeliveryWatch.WATCH_TTL_MS + 1
        router.tickOutbox()
        assertTrue(nostrSends.isEmpty())
        assertEquals(0, router.watch.size)
    }

    @Test
    fun `wifi refused falls through to bluetooth in the same call`() {
        router.linkSnapshot = { _, _ -> snapshot(bleReady = true, wifiReady = true) }
        whenever(mesh.sendPrivateMessageVia(eq(RoutePath.WIFI_AWARE), any(), any(), any(), any())).thenReturn(false)

        val result = router.sendPrivate("hi", peerID, "peer", "msg-wifi")

        assertEquals(MessageRouter.RouteResult.MESH, result)
        verify(mesh, times(1)).sendPrivateMessageVia(RoutePath.WIFI_AWARE, "hi", peerID, "peer", "msg-wifi")
        verify(mesh, times(1)).sendPrivateMessageVia(RoutePath.BLUETOOTH, "hi", peerID, "peer", "msg-wifi")
        monoTime += DeliveryWatch.NEARBY_CONFIRM_MS
        assertEquals(setOf(RoutePath.BLUETOOTH), router.watch.overdue().single().tried)
    }

    @Test
    fun `queued message enters the watch when flushed`() {
        peerOffline()
        var links = snapshot(bleReady = false)
        router.linkSnapshot = { _, _ -> links }
        assertEquals(MessageRouter.RouteResult.QUEUED, router.sendPrivate("hi", peerID, "peer", "msg-queued"))
        assertEquals(0, router.watch.size)

        peerReady()
        links = snapshot(bleReady = true)
        router.flushOutboxFor(peerID)

        verify(mesh, times(1)).sendPrivateMessageVia(RoutePath.BLUETOOTH, "hi", peerID, "peer", "msg-queued")
        assertEquals(1, router.watch.size)
    }

    @Test
    fun `handshake keeps retrying while a mutual friend's internet is down`() {
        peerConnectedNoSession()
        router.linkSnapshot = { _, _ -> snapshot(bleReady = false).copy(internetAllowed = true, nostrReachable = true) }
        assertEquals(MessageRouter.RouteResult.QUEUED, router.sendPrivate("hi", peerID, "peer", "msg-hs-net"))
        verify(mesh, times(1)).initiateNoiseHandshake(peerID)

        fakeTime += 6_000
        router.tickOutbox()
        verify(mesh, times(2)).initiateNoiseHandshake(peerID)
    }

    @Test
    fun `handshake keeps retrying when the flush could not send`() {
        peerConnectedNoSession()
        router.linkSnapshot = { _, _ -> snapshot(bleReady = true) }
        whenever(mesh.sendPrivateMessageVia(any(), any(), any(), any(), any())).thenReturn(false)
        assertEquals(MessageRouter.RouteResult.QUEUED, router.sendPrivate("hi", peerID, "peer", "msg-hs-refused"))
        verify(mesh, times(1)).initiateNoiseHandshake(peerID)

        fakeTime += 6_000
        router.tickOutbox()
        verify(mesh, times(2)).initiateNoiseHandshake(peerID)
    }

    @Test
    fun `overdue copy waits for the internet instead of giving up`() {
        var links = snapshot(bleReady = true)
        router.linkSnapshot = { _, _ -> links }
        val start = monoTime
        router.sendPrivate("hi", peerID, "peer", "msg-wait")

        links = snapshot(bleReady = false).copy(internetAllowed = true, nostrReachable = true)
        for (at in listOf(6_000L, 8_000L, 10_000L)) {
            monoTime = start + at
            router.tickOutbox()
        }
        assertTrue(nostrSends.isEmpty())
        assertEquals(1, router.watch.size)

        links = snapshot(bleReady = false, internet = true)
        monoTime = start + 12_000
        router.tickOutbox()
        monoTime = start + 14_000
        router.tickOutbox()

        assertEquals(1, nostrSends.size)
        assertEquals("msg-wait", nostrSends[0][3])
        verify(mesh, times(1)).sendPrivateMessageVia(any(), any(), any(), any(), any())
    }

    @Test
    fun `gives up once every path was tried`() {
        router.linkSnapshot = { _, _ -> snapshot(bleReady = true, wifiReady = true, internet = true) }
        val start = monoTime
        router.sendPrivate("hi", peerID, "peer", "msg-all")

        monoTime = start + 6_000
        router.tickOutbox() // Bluetooth copy
        monoTime = start + 12_000
        router.tickOutbox() // internet copy
        monoTime = start + 24_000
        router.tickOutbox() // nothing left

        verify(mesh, times(1)).sendPrivateMessageVia(RoutePath.WIFI_AWARE, "hi", peerID, "peer", "msg-all")
        verify(mesh, times(1)).sendPrivateMessageVia(RoutePath.BLUETOOTH, "hi", peerID, "peer", "msg-all")
        assertEquals(1, nostrSends.size)
        assertEquals(0, router.watch.size)
    }

    @Test
    fun `internet send from a flush marks the message sent`() {
        AppStateStore.addPrivateMessage(peerID, storedMessage("msg-flush-net", DeliveryStatus.Sending))
        var links = snapshot(bleReady = false)
        router.linkSnapshot = { _, _ -> links }
        assertEquals(MessageRouter.RouteResult.QUEUED, router.sendPrivate("hi", peerID, "peer", "msg-flush-net"))

        links = snapshot(bleReady = false, internet = true)
        router.tickOutbox()

        assertEquals(1, nostrSends.size)
        assertEquals(DeliveryStatus.Sent, statusOf("msg-flush-net"))
    }

    @Test
    fun `internet re-send does not downgrade a delivered message`() {
        val delivered = DeliveryStatus.Delivered("peer", Date(1))
        AppStateStore.addPrivateMessage(peerID, storedMessage("msg-delivered", delivered))
        var links = snapshot(bleReady = true)
        router.linkSnapshot = { _, _ -> links }
        router.sendPrivate("hi", peerID, "peer", "msg-delivered")

        links = snapshot(bleReady = false, internet = true)
        monoTime += DeliveryWatch.NEARBY_CONFIRM_MS
        router.tickOutbox()

        assertEquals(1, nostrSends.size)
        assertEquals(delivered, statusOf("msg-delivered"))
    }

    private fun storedMessage(id: String, status: DeliveryStatus) = BitchatMessage(
        id = id,
        sender = "me",
        content = "hi",
        timestamp = Date(1),
        isPrivate = true,
        deliveryStatus = status
    )

    private fun statusOf(id: String): DeliveryStatus? =
        AppStateStore.privateMessages.value.values.flatten().single { it.id == id }.deliveryStatus

    private fun snapshot(
        bleReady: Boolean,
        bleSeenAgoMs: Long = 1_000L,
        wifiReady: Boolean = false,
        internet: Boolean = false
    ) = LinkSnapshot(
        wifiReady = wifiReady,
        wifiSeenAgoMs = if (wifiReady) 1_000L else null,
        bleReady = bleReady,
        bleSeenAgoMs = if (bleReady) bleSeenAgoMs else null,
        internetAllowed = internet,
        internetUp = internet,
        nostrReachable = internet
    )

    private fun mockReady(peer: String): Boolean =
        mesh.getPeerInfo(peer)?.isConnected == true && mesh.hasEstablishedSession(peer)

    private fun peerOffline() {
        whenever(mesh.getPeerInfo(peerID)).thenReturn(peerInfo(isConnected = false))
        whenever(mesh.hasEstablishedSession(peerID)).thenReturn(false)
    }

    private fun peerConnectedNoSession() {
        whenever(mesh.getPeerInfo(peerID)).thenReturn(peerInfo(isConnected = true))
        whenever(mesh.hasEstablishedSession(peerID)).thenReturn(false)
    }

    private fun peerReady() {
        whenever(mesh.getPeerInfo(peerID)).thenReturn(peerInfo(isConnected = true))
        whenever(mesh.hasEstablishedSession(peerID)).thenReturn(true)
    }

    private fun peerInfo(isConnected: Boolean) = PeerInfo(
        id = peerID,
        nickname = "peer",
        isConnected = isConnected,
        isDirectConnection = true,
        noisePublicKey = noiseKey,
        signingPublicKey = ByteArray(32) { 0x0A },
        isVerifiedNickname = false,
        lastSeen = System.currentTimeMillis()
    )
}
