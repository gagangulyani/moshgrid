package com.bitchat.android.services

import android.content.Context
import android.os.Build
import com.bitchat.android.identity.SecureIdentityStateManager
import com.bitchat.android.mesh.MeshService
import com.bitchat.android.model.DeliveryStatus
import com.bitchat.android.model.NoisePayloadType
import com.bitchat.android.mosh.MessageDelete
import com.bitchat.android.mosh.MessageStatusTimes
import com.bitchat.android.mosh.MoshCodec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Date
import java.util.UUID

// Synthetic ids only (AGENTS.md privacy rules).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P], manifest = Config.NONE)
class MessageRouterDeleteTest {
    private val peerID = "aaaabbbbccccdddd"
    private var fakeTime = 1_000_000L
    private lateinit var mesh: MeshService
    private lateinit var router: MessageRouter
    private val sent = mutableListOf<MessageDelete>()
    private var pathOpen = true
    private val disk = MemoryDeleteStore()

    class MemoryDeleteStore : DeleteStore {
        var record = DeleteBookRecord()
        var saves = 0
        override fun load() = record
        override fun save(record: DeleteBookRecord) { this.record = record; saves++ }
        override fun clear(): Boolean { record = DeleteBookRecord(); return true }
    }

    @Before
    fun setup() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("router-delete-test-${UUID.randomUUID()}", Context.MODE_PRIVATE)
        val identity = SecureIdentityStateManager(prefs, testOnly = true)
        ContactDirectory.identityManagerProvider = { identity }
        mesh = mock()
        whenever(mesh.myPeerID).thenReturn("1111222233334444")
        whenever(mesh.sendPrivateMessageVia(any(), any(), any(), any(), any())).thenReturn(false)
        ContactDirectory.initialize(context) { mesh }
        MessageRouter.disableSchedulerForTesting = true
        MessageRouter.resetForTesting()
        MessageRouter.storeFactory = { MessageRouterTest.MemoryOutboxStore() }
        MessageDeletes.resetForTesting()
        MessageDeletes.clock = { fakeTime }
        MessageDeletes.storeFactory = { disk }
        AppStateStore.clear()
        router = MessageRouter.getInstance(context, mesh)
        router.clock = { fakeTime }
        router.nostrSend = { _, _, _, _ -> }
        router.deleteSend = { payload, _, _ ->
            assertEquals(NoisePayloadType.MESSAGE_DELETE, payload.type)
            if (pathOpen) sent += MoshCodec.decode(payload) as MessageDelete
            pathOpen
        }
    }

    @After
    fun tearDown() {
        MessageRouter.resetForTesting()
        MessageRouter.disableSchedulerForTesting = false
        MessageRouter.storeFactory = { ctx -> SecureOutboxStore { SecureIdentityStateManager(ctx) } }
        MessageDeletes.resetForTesting()
        MessageDeletes.clock = System::currentTimeMillis
        MessageDeletes.storeFactory = { ctx -> SecureDeleteStore { SecureIdentityStateManager(ctx) } }
        ContactDirectory.identityManagerProvider = { SecureIdentityStateManager(it) }
        MessageStatusTimes.clear()
        AppStateStore.clear()
    }

    @Test fun `the delete goes at once under its own id and the waiting message stops`() {
        router.sendPrivate("see you at the bar", peerID, "Jo", "t1")
        assertEquals(1, router.outbox.size)
        assertTrue(router.deleteForEveryone("t1", peerID))
        assertEquals(0, router.outbox.size)
        val d = sent.single()
        assertEquals("t1", d.targetId)
        assertTrue(d.deleteId != "t1")
        assertEquals(DeleteOutbox.State.WAITING, MessageDeletes.states.value["t1"])
        assertEquals(1, disk.record.outgoing!!.single().sends)
    }

    @Test fun `with no path it waits, then goes on a later tick`() {
        pathOpen = false
        router.deleteForEveryone("t1", peerID)
        assertTrue(sent.isEmpty())
        pathOpen = true
        router.tickOutbox()
        assertEquals(1, sent.size)
    }

    @Test fun `retries back off and stop once the friend acks the delete`() {
        router.deleteForEveryone("t1", peerID)
        fakeTime += DeleteOutbox.BACKOFF_MS[0]
        router.tickOutbox()
        assertEquals(2, sent.size)
        // Their DELIVERED for the delete's own id, as every transport records it.
        AppStateStore.updatePrivateMessageStatus(sent.first().deleteId, DeliveryStatus.Delivered("Jo", Date(fakeTime)))
        assertEquals(DeleteOutbox.State.DONE, MessageDeletes.states.value["t1"])
        fakeTime += DeleteOutbox.BACKOFF_MS.last()
        router.tickOutbox()
        assertEquals(2, sent.size)
        assertEquals("done", disk.record.outgoing!!.single().state)
    }

    @Test fun `a second delete for the same message is refused`() {
        router.deleteForEveryone("t1", peerID)
        assertFalse(router.deleteForEveryone("t1", peerID))
        assertEquals(1, sent.size)
    }

    @Test fun `out of tries it says couldn't reach`() {
        router.deleteForEveryone("t1", peerID)
        repeat(DeleteOutbox.MAX_SENDS) { fakeTime += DeleteOutbox.BACKOFF_MS.last(); router.tickOutbox() }
        assertEquals(DeleteOutbox.MAX_SENDS, sent.size)
        assertEquals(DeleteOutbox.State.GAVE_UP, MessageDeletes.states.value["t1"])
    }

    @Test fun `turning MoshGrid back on moves my waiting deletes' 24 h too`() {
        router.deleteForEveryone("t1", peerID)
        val before = disk.record.outgoing!!.single().expiresAt!!
        MessageDeletes.extendSavedDeadlines(RuntimeEnvironment.getApplication(), 60_000L)
        assertEquals(before + 60_000L, disk.record.outgoing!!.single().expiresAt)
    }

    @Test fun `turning back on before deletes were loaded moves the saved ones`() {
        disk.record = DeleteBookRecord(outgoing = listOf(DeleteRecord("d1", "t1", peerID, 1_000L, 5_000L, 2, "waiting")))
        MessageDeletes.resetForTesting()
        MessageDeletes.extendSavedDeadlines(RuntimeEnvironment.getApplication(), 60_000L)
        assertEquals(65_000L, disk.record.outgoing!!.single().expiresAt)
        assertEquals(2, disk.record.outgoing!!.single().sends)
        // Nothing saved: nothing written.
        disk.record = DeleteBookRecord()
        val saves = disk.saves
        MessageDeletes.resetForTesting()
        MessageDeletes.extendSavedDeadlines(RuntimeEnvironment.getApplication(), 60_000L)
        assertEquals(saves, disk.saves)
    }
}
