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
    private val expired = mutableListOf<String>()
    private val nostrSends = mutableListOf<List<String>>()
    private val disk = MemoryOutboxStore()
    private var healthy = false
    private var networkChanges = 0

    /** The saved outbox, in memory: survives [MessageRouter.resetForTesting] like the real file survives a restart. */
    class MemoryOutboxStore : OutboxStore {
        var records: List<OutboxRecord> = emptyList()
        override fun load() = records
        override fun save(records: List<OutboxRecord>) { this.records = records }
        override fun clear(): Boolean { records = emptyList(); return true }
    }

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
        MessageRouter.storeFactory = { disk }
        disk.records = emptyList()
        AppStateStore.resumePrivateConversationsAfterPanic()
        AppStateStore.clear()
        fakeTime = 1_000_000L
        expired.clear()
        healthy = false
        networkChanges = 0
        whenever(mesh.sendPrivateMessageVia(any(), any(), any(), any(), any())).thenReturn(true)
        nostrSends.clear()
        router = newRouter()
    }

    private fun newRouter(): MessageRouter {
        val r = MessageRouter.getInstance(RuntimeEnvironment.getApplication(), mesh)
        r.clock = { fakeTime }
        r.onMessageExpired = { expired.add(it) }
        // Default links mirror the mock: Bluetooth is ready when connected with a session.
        r.linkSnapshot = { peer, _ -> snapshot(bleReady = peer != null && mockReady(peer)) }
        r.nostrSend = { content, to, nickname, id -> nostrSends += listOf(content, to, nickname, id) }
        r.internetHealthy = { healthy }
        r.networkChanges = { networkChanges }
        return r
    }

    @After
    fun tearDown() {
        MessageRouter.resetForTesting()
        MessageRouter.disableSchedulerForTesting = false
        MessageRouter.storeFactory = { ctx -> SecureOutboxStore { SecureIdentityStateManager(ctx) } }
        ContactDirectory.identityManagerProvider = { SecureIdentityStateManager(it) }
        MessageStatusTimes.clear()
        AppStateStore.clear()
    }

    @Test
    fun `a message left sending by an older version goes back in the outbox on a tick, same id`() {
        peerOffline()
        val old = com.bitchat.android.model.BitchatMessage(id = "legacy-1", sender = "me", content = "see you at the bar",
            timestamp = Date(fakeTime - 5 * 60_000), isPrivate = true, recipientNickname = "peer",
            senderPeerID = myPeerID, deliveryStatus = DeliveryStatus.Sending)
        AppStateStore.addPrivateMessage(peerID, old)
        router.tickOutbox()
        assertEquals(1, router.outbox.size)
        assertTrue(router.waitingSince("legacy-1") != null)
        assertEquals("legacy-1", disk.records.single().id)

        // A day-old one that never got an outbox entry shows Not sent (Tap to try again) instead.
        val stale = old.copy(id = "legacy-2", timestamp = Date(fakeTime - Outbox.TTL_MS - 1))
        AppStateStore.addPrivateMessage(peerID, stale)
        fakeTime += 61_000
        router.tickOutbox()
        assertTrue(AppStateStore.privateMessageStatuses(setOf("legacy-2"))["legacy-2"] is DeliveryStatus.Failed)
        assertEquals(1, router.outbox.size)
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
        assertEquals(1, router.outbox.size)
        assertTrue(nostrSends.isEmpty())
    }

    @Test
    fun `direct fresh Bluetooth goes alone, the internet copy follows after 4 s without a receipt`() {
        router.linkSnapshot = { _, _ -> snapshot(bleReady = true, internet = true) }
        assertEquals(MessageRouter.RouteResult.MESH, router.sendPrivate("hi", peerID, "peer", "msg-race"))
        verify(mesh, times(1)).sendPrivateMessageVia(RoutePath.BLUETOOTH, "hi", peerID, "peer", "msg-race")
        assertTrue(nostrSends.isEmpty())

        assertEquals(4_000L, Outbox.NEARBY_CONFIRM_MS)
        fakeTime += Outbox.NEARBY_CONFIRM_MS - 1
        router.tickOutbox()
        assertTrue(nostrSends.isEmpty())

        fakeTime += 1
        router.tickOutbox()
        assertEquals(1, nostrSends.size)
        assertEquals("hi", nostrSends[0][0])
        assertEquals("peer", nostrSends[0][2])
        assertEquals("msg-race", nostrSends[0][3])
        verify(mesh, times(1)).sendPrivateMessageVia(any(), any(), any(), any(), any())
    }

    @Test
    fun `a friend heard only through other phones gets the mesh and the internet copy at once, same id`() {
        val before = com.bitchat.android.mosh.monitor.Counters.shared.snapshot()
        router.linkSnapshot = { _, _ -> snapshot(bleReady = true, bleDirect = false, internet = true) }
        assertEquals(MessageRouter.RouteResult.MESH, router.sendPrivate("hi", peerID, "peer", "msg-both"))

        verify(mesh, times(1)).sendPrivateMessageVia(RoutePath.BLUETOOTH, "hi", peerID, "peer", "msg-both")
        val copy = nostrSends.single()
        assertEquals(listOf("hi", "peer", "msg-both"), listOf(copy[0], copy[2], copy[3]))
        val after = com.bitchat.android.mosh.monitor.Counters.shared.snapshot()
        fun grew(name: String) = (after[name] ?: 0) - (before[name] ?: 0)
        assertEquals(1, grew("dm_sent_both"))
        assertEquals(1, grew("dm_sent_bluetooth"))
        assertEquals(1, grew("dm_sent_internet"))
        // One try: the next one waits the internet's confirm window.
        fakeTime += Outbox.INTERNET_CONFIRM_MS - 1
        router.tickOutbox()
        assertEquals(1, nostrSends.size)
        fakeTime += 1
        router.tickOutbox()
        assertEquals(2, nostrSends.size)
        verify(mesh, times(2)).sendPrivateMessageVia(RoutePath.BLUETOOTH, "hi", peerID, "peer", "msg-both")
    }

    @Test
    fun `a direct friend quiet past 75 s (phone in a pocket) gets both copies at once`() {
        router.linkSnapshot = { _, _ -> snapshot(bleReady = true, bleSeenAgoMs = 200_000L, internet = true) }
        router.sendPrivate("hi", peerID, "peer", "msg-pocket")
        verify(mesh, times(1)).sendPrivateMessageVia(RoutePath.BLUETOOTH, "hi", peerID, "peer", "msg-pocket")
        assertEquals(1, nostrSends.size)
    }

    @Test
    fun `both at once but Bluetooth refuses on the spot - the internet copy still goes`() {
        router.linkSnapshot = { _, _ -> snapshot(bleReady = true, bleDirect = false, internet = true) }
        whenever(mesh.sendPrivateMessageVia(any(), any(), any(), any(), any())).thenReturn(false)
        assertEquals(MessageRouter.RouteResult.NOSTR, router.sendPrivate("hi", peerID, "peer", "msg-refused"))
        assertEquals(1, nostrSends.size)
    }

    @Test
    fun `relay not answering and no Bluetooth route - the internet still gets a try`() {
        router.linkSnapshot = { _, _ -> snapshot(bleReady = false, internet = true, internetAnswering = false) }
        assertEquals(MessageRouter.RouteResult.NOSTR, router.sendPrivate("hi", peerID, "peer", "msg-last"))
        assertEquals("msg-last", nostrSends.single()[3])
    }

    @Test
    fun `relay not answering - a relayed mesh route goes first, the internet on the next try`() {
        router.linkSnapshot = { _, _ -> snapshot(bleReady = true, bleDirect = false, internet = true, internetAnswering = false) }
        assertEquals(MessageRouter.RouteResult.MESH, router.sendPrivate("hi", peerID, "peer", "msg-slow"))
        assertTrue(nostrSends.isEmpty())
        fakeTime += Outbox.NEARBY_CONFIRM_MS
        router.tickOutbox()
        assertEquals(1, nostrSends.size)
    }

    @Test
    fun `retries never give up before 24 h, same id, backing off`() {
        var links = snapshot(bleReady = true)
        router.linkSnapshot = { _, _ -> links }
        val start = fakeTime
        router.sendPrivate("hi", peerID, "peer", "msg-retry")

        links = snapshot(bleReady = false, internet = true)
        val sendTimes = mutableListOf<Long>()
        var at = start
        while (at < start + 20 * 60_000L) {
            at += 1_000L
            fakeTime = at
            val before = nostrSends.size
            router.tickOutbox()
            if (nostrSends.size > before) sendTimes += (at - start) / 1_000
        }
        // 4 s confirm window, then 15 s, 30 s, 60 s, 120 s, 240 s, then every 5 min.
        assertEquals(listOf(4L, 19L, 49L, 109L, 229L, 469L, 769L, 1069L), sendTimes)
        assertTrue(nostrSends.all { it[3] == "msg-retry" })
        assertEquals(1, router.outbox.size)

        fakeTime = start + Outbox.TTL_MS
        router.tickOutbox()
        assertEquals(0, router.outbox.size)
        assertEquals(listOf("msg-retry"), expired)
        assertTrue(disk.records.isEmpty())
    }

    @Test
    fun `confirmation stops the race`() {
        var links = snapshot(bleReady = true)
        router.linkSnapshot = { _, _ -> links }
        router.sendPrivate("hi", peerID, "peer", "msg-confirmed")

        fakeTime += 3_000
        MessageStatusTimes.record("msg-confirmed", DeliveryStatus.Delivered("peer", Date(fakeTime)), fakeTime)
        links = snapshot(bleReady = false, internet = true)
        fakeTime += 3_000
        router.tickOutbox()

        assertTrue(nostrSends.isEmpty())
        assertEquals(0, router.outbox.size)

        MessageRouter.resetForTesting()
        assertNull(MessageStatusTimes.onConfirmed)
    }

    @Test
    fun `internet off never falls back, and the message expires after 24 h`() {
        var links = snapshot(bleReady = true)
        router.linkSnapshot = { _, _ -> links }
        val start = fakeTime
        router.sendPrivate("hi", peerID, "peer", "msg-offline")

        links = snapshot(bleReady = false, internet = true).copy(internetAllowed = false)
        for (at in listOf(6_000L, 12_000L, 30_000L, 3_600_000L)) {
            fakeTime = start + at
            router.tickOutbox()
        }
        assertTrue(nostrSends.isEmpty())
        assertEquals(1, router.outbox.size)

        fakeTime = start + Outbox.TTL_MS
        router.tickOutbox()
        assertTrue(nostrSends.isEmpty())
        assertEquals(0, router.outbox.size)
        assertEquals(listOf("msg-offline"), expired)
    }

    @Test
    fun `wifi refused falls through to bluetooth in the same call`() {
        router.linkSnapshot = { _, _ -> snapshot(bleReady = true, wifiReady = true) }
        whenever(mesh.sendPrivateMessageVia(eq(RoutePath.WIFI_AWARE), any(), any(), any(), any())).thenReturn(false)

        val result = router.sendPrivate("hi", peerID, "peer", "msg-wifi")

        assertEquals(MessageRouter.RouteResult.MESH, result)
        verify(mesh, times(1)).sendPrivateMessageVia(RoutePath.WIFI_AWARE, "hi", peerID, "peer", "msg-wifi")
        verify(mesh, times(1)).sendPrivateMessageVia(RoutePath.BLUETOOTH, "hi", peerID, "peer", "msg-wifi")
        // Bluetooth carried it, so the next try starts with what is left: Wi-Fi Aware.
        assertEquals(listOf(RoutePath.WIFI_AWARE), router.outbox.candidates("msg-wifi", listOf(RoutePath.WIFI_AWARE, RoutePath.BLUETOOTH)))
    }

    @Test
    fun `queued message waits in the same outbox and is sent when flushed`() {
        peerOffline()
        var links = snapshot(bleReady = false)
        router.linkSnapshot = { _, _ -> links }
        assertEquals(MessageRouter.RouteResult.QUEUED, router.sendPrivate("hi", peerID, "peer", "msg-queued"))
        assertEquals(1, router.outbox.size)

        peerReady()
        links = snapshot(bleReady = true)
        router.flushOutboxFor(peerID)

        verify(mesh, times(1)).sendPrivateMessageVia(RoutePath.BLUETOOTH, "hi", peerID, "peer", "msg-queued")
        // Still kept until the friend's phone confirms it.
        assertEquals(1, router.outbox.size)
        assertTrue(router.outbox.due().isEmpty())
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
        val start = fakeTime
        router.sendPrivate("hi", peerID, "peer", "msg-wait")

        links = snapshot(bleReady = false).copy(internetAllowed = true, nostrReachable = true)
        for (at in listOf(6_000L, 8_000L, 10_000L)) {
            fakeTime = start + at
            router.tickOutbox()
        }
        assertTrue(nostrSends.isEmpty())
        assertEquals(1, router.outbox.size)

        links = snapshot(bleReady = false, internet = true)
        fakeTime = start + 12_000
        router.tickOutbox()
        fakeTime = start + 14_000
        router.tickOutbox()

        assertEquals(1, nostrSends.size)
        assertEquals("msg-wait", nostrSends[0][3])
        verify(mesh, times(1)).sendPrivateMessageVia(any(), any(), any(), any(), any())
    }

    @Test
    fun `after every path was tried, a later retry starts again with the best path`() {
        router.linkSnapshot = { _, _ -> snapshot(bleReady = true, wifiReady = true, internet = true) }
        val start = fakeTime
        router.sendPrivate("hi", peerID, "peer", "msg-all")

        fakeTime = start + 6_000
        router.tickOutbox() // Bluetooth copy
        fakeTime = start + 21_000
        router.tickOutbox() // internet copy
        fakeTime = start + 51_000
        router.tickOutbox() // new round: Wi-Fi Aware again

        verify(mesh, times(2)).sendPrivateMessageVia(RoutePath.WIFI_AWARE, "hi", peerID, "peer", "msg-all")
        verify(mesh, times(1)).sendPrivateMessageVia(RoutePath.BLUETOOTH, "hi", peerID, "peer", "msg-all")
        assertEquals(1, nostrSends.size)
        assertEquals(1, router.outbox.size)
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
    fun `a Bluetooth send marks the message sent, one grey tick`() {
        AppStateStore.addPrivateMessage(peerID, storedMessage("msg-ble", DeliveryStatus.Sending))
        router.linkSnapshot = { _, _ -> snapshot(bleReady = true) }
        assertEquals(MessageRouter.RouteResult.MESH, router.sendPrivate("hi", peerID, "peer", "msg-ble"))
        assertEquals(DeliveryStatus.Sent, statusOf("msg-ble"))
    }

    @Test
    fun `send again on a red message clears it and restarts the 90 s wait`() {
        AppStateStore.addPrivateMessage(peerID, storedMessage("msg-red", DeliveryStatus.Failed("synthetic")))
        router.linkSnapshot = { _, _ -> snapshot(bleReady = true) }
        fakeTime += 3_600_000
        router.sendAgain("msg-red", peerID, "hi", "peer")
        assertEquals(DeliveryStatus.Sent, statusOf("msg-red"))
        assertEquals(fakeTime, router.waitingSince("msg-red"))
    }

    @Test
    fun `a message already delivered is not sent again`() {
        AppStateStore.addPrivateMessage(peerID, storedMessage("msg-delivered", DeliveryStatus.Sending))
        var links = snapshot(bleReady = true)
        router.linkSnapshot = { _, _ -> links }
        router.sendPrivate("hi", peerID, "peer", "msg-delivered")

        // The receipt was stored without reaching the router (say, before a restart).
        MessageStatusTimes.onConfirmed = null
        AppStateStore.updatePrivateMessageStatus("msg-delivered", DeliveryStatus.Delivered("peer", Date(1)))
        links = snapshot(bleReady = false, internet = true)
        fakeTime += Outbox.NEARBY_CONFIRM_MS
        router.tickOutbox()

        assertTrue(nostrSends.isEmpty())
        assertEquals(0, router.outbox.size)
    }

    @Test
    fun `a friend heard again pulls the next try forward`() {
        router.linkSnapshot = { _, _ -> snapshot(bleReady = true) }
        val start = fakeTime
        router.sendPrivate("hi", peerID, "peer", "msg-heard")
        fakeTime = start + 6_000
        router.tickOutbox() // second copy; the next waits 15 s
        verify(mesh, times(2)).sendPrivateMessageVia(RoutePath.BLUETOOTH, "hi", peerID, "peer", "msg-heard")

        fakeTime = start + 12_000
        router.onPeersUpdated(listOf(peerID))
        verify(mesh, times(3)).sendPrivateMessageVia(RoutePath.BLUETOOTH, "hi", peerID, "peer", "msg-heard")

        // Already in the list: a peer-list change alone does not resend.
        fakeTime = start + 18_000
        router.onPeersUpdated(listOf(peerID))
        verify(mesh, times(3)).sendPrivateMessageVia(RoutePath.BLUETOOTH, "hi", peerID, "peer", "msg-heard")
    }

    @Test
    fun `the internet coming back pulls the next try forward`() {
        var links = snapshot(bleReady = false, internet = true)
        router.linkSnapshot = { _, _ -> links }
        val start = fakeTime
        router.sendPrivate("hi", peerID, "peer", "msg-relay")
        fakeTime = start + 12_000
        router.tickOutbox() // second copy; the next waits 15 s
        assertEquals(2, nostrSends.size)

        healthy = true
        fakeTime = start + 18_000
        router.tickOutbox()
        assertEquals(3, nostrSends.size)
    }

    @Test
    fun `a network change pulls the next try forward`() {
        router.linkSnapshot = { _, _ -> snapshot(bleReady = false, internet = true) }
        val start = fakeTime
        router.sendPrivate("hi", peerID, "peer", "msg-net")
        fakeTime = start + 12_000
        router.tickOutbox()
        assertEquals(2, nostrSends.size)

        networkChanges++
        fakeTime = start + 18_000
        router.tickOutbox()
        assertEquals(3, nostrSends.size)
    }

    @Test
    fun `send again re-sends the same message, never a new one`() {
        AppStateStore.addPrivateMessage(peerID, storedMessage("msg-again", DeliveryStatus.Failed("synthetic")))
        peerOffline()
        router.linkSnapshot = { _, _ -> snapshot(bleReady = false) }
        router.sendPrivate("hi", peerID, "peer", "msg-again")
        fakeTime += Outbox.TTL_MS
        router.tickOutbox()
        assertEquals(listOf("msg-again"), expired)

        peerReady()
        router.linkSnapshot = { _, _ -> snapshot(bleReady = true) }
        assertEquals(MessageRouter.RouteResult.MESH, router.sendAgain("msg-again", peerID, "hi", "peer"))
        assertEquals(MessageRouter.RouteResult.MESH, router.sendAgain("msg-again", peerID, "hi", "peer"))

        verify(mesh, times(2)).sendPrivateMessageVia(RoutePath.BLUETOOTH, "hi", peerID, "peer", "msg-again")
        verify(mesh, never()).sendPrivateMessageVia(any(), any(), any(), any(), org.mockito.kotlin.argThat<String> { this != "msg-again" })
        assertEquals(listOf("msg-again"), AppStateStore.privateMessages.value.values.flatten().map { it.id })
        assertEquals(1, router.outbox.size)

        // Confirmed: Send again does nothing.
        MessageStatusTimes.record("msg-again", DeliveryStatus.Delivered("peer", Date(fakeTime)), fakeTime)
        assertEquals(MessageRouter.RouteResult.DROPPED, router.sendAgain("msg-again", peerID, "hi", "peer"))
        verify(mesh, times(2)).sendPrivateMessageVia(RoutePath.BLUETOOTH, "hi", peerID, "peer", "msg-again")
    }

    @Test
    fun `send again on a failed message shows it as sending`() {
        AppStateStore.addPrivateMessage(peerID, storedMessage("msg-failed", DeliveryStatus.Failed("synthetic")))
        router.linkSnapshot = { _, _ -> snapshot(bleReady = false) }
        assertEquals(MessageRouter.RouteResult.QUEUED, router.sendAgain("msg-failed", peerID, "hi", "peer"))
        assertEquals(DeliveryStatus.Sending, statusOf("msg-failed"))
    }

    @Test
    fun `the outbox survives a restart`() {
        peerOffline()
        router.linkSnapshot = { _, _ -> snapshot(bleReady = false) }
        router.sendPrivate("see you at the bar", peerID, "Jo", "msg-restart")
        assertEquals(listOf("msg-restart"), disk.records.map { it.id })

        MessageRouter.resetForTesting()
        router = newRouter()
        assertEquals(1, router.outbox.size)
        peerReady()
        router.onSessionEstablished(peerID)
        verify(mesh, times(1)).sendPrivateMessageVia(RoutePath.BLUETOOTH, "see you at the bar", peerID, "Jo", "msg-restart")
    }

    @Test
    fun `panic wipe empties the saved outbox`() {
        peerOffline()
        router.linkSnapshot = { _, _ -> snapshot(bleReady = false) }
        router.sendPrivate("hi", peerID, "peer", "msg-wipe")
        assertTrue(router.clearAll())
        assertEquals(0, router.outbox.size)
        assertTrue(disk.records.isEmpty())
    }

    @Test
    fun `deleting the chat stops its retries`() {
        router.linkSnapshot = { _, _ -> snapshot(bleReady = true) }
        router.sendPrivate("hi", peerID, "peer", "msg-del")
        router.forgetConversation(peerID)
        fakeTime += 60_000
        router.tickOutbox()
        verify(mesh, times(1)).sendPrivateMessageVia(any(), any(), any(), any(), any())
        assertTrue(disk.records.isEmpty())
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
        internet: Boolean = false,
        bleDirect: Boolean = true,
        internetAnswering: Boolean = true
    ) = LinkSnapshot(
        wifiReady = wifiReady,
        wifiSeenAgoMs = if (wifiReady) 1_000L else null,
        bleReady = bleReady,
        bleSeenAgoMs = if (bleReady) bleSeenAgoMs else null,
        internetAllowed = internet,
        internetUp = internet,
        nostrReachable = internet,
        wifiDirect = wifiReady,
        bleDirect = bleReady && bleDirect,
        internetAnswering = internetAnswering
    )

    @Test
    fun `turning MoshGrid back on moves saved deadlines by the time it was off, with no router yet`() {
        MessageRouter.resetForTesting()
        disk.records = listOf(OutboxRecord("M1", peerID, "hi", "Jo", 1_000L, 5_000L, null, 0))
        MessageRouter.extendSavedDeadlines(RuntimeEnvironment.getApplication(), 60_000L)
        assertEquals(65_000L, disk.records.single().expiresAt)
        assertEquals("hi", disk.records.single().content)
    }

    @Test
    fun `turning back on with a running router moves its deadlines and saves them`() {
        disk.records = listOf(OutboxRecord("M1", peerID, "hi", "Jo", 1_000L, 5_000L, null, 0))
        MessageRouter.resetForTesting()
        router = newRouter()
        MessageRouter.extendSavedDeadlines(RuntimeEnvironment.getApplication(), 60_000L)
        assertEquals(65_000L, router.outbox.records().single().expiresAt)
        assertEquals(65_000L, disk.records.single().expiresAt)
    }

    @Test
    fun `turning back on after no time off or with nothing saved changes nothing`() {
        MessageRouter.resetForTesting()
        val saved = listOf(OutboxRecord("M1", peerID, "hi", "Jo", 1_000L, 5_000L, null, 0))
        disk.records = saved
        MessageRouter.extendSavedDeadlines(RuntimeEnvironment.getApplication(), 0L)
        assertEquals(saved, disk.records)
        disk.records = emptyList()
        MessageRouter.extendSavedDeadlines(RuntimeEnvironment.getApplication(), 60_000L)
        assertEquals(emptyList<OutboxRecord>(), disk.records)
    }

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
