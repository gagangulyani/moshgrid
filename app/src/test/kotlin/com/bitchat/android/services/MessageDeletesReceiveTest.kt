package com.bitchat.android.services

import android.content.Context
import android.os.Build
import com.bitchat.android.identity.SecureIdentityStateManager
import com.bitchat.android.model.BitchatMessage
import com.bitchat.android.mosh.DeletedMessage
import com.bitchat.android.mosh.MessageDelete
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Date
import java.util.UUID

// Synthetic names and ids only (AGENTS.md privacy rules). Jo's chat is "contact_" + her fingerprint;
// here plain ids that ContactDirectory leaves as they are.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P], manifest = Config.NONE)
class MessageDeletesReceiveTest {
    private val jo = "nostr_jo00000000000"
    private val priya = "nostr_priya0000000"
    private val context get() = RuntimeEnvironment.getApplication()
    private val disk = MessageRouterDeleteTest.MemoryDeleteStore()
    private val applied = mutableListOf<Pair<String, String>>()

    @Before
    fun setup() {
        val prefs = context.getSharedPreferences("deletes-receive-${UUID.randomUUID()}", Context.MODE_PRIVATE)
        val identity = SecureIdentityStateManager(prefs, testOnly = true)
        ContactDirectory.identityManagerProvider = { identity }
        AppStateStore.resumePrivateConversationsAfterPanic()
        AppStateStore.clear()
        MessageDeletes.resetForTesting()
        MessageDeletes.storeFactory = { disk }
        MessageDeletes.onApplied = { _, conv, id -> applied += conv to id }
    }

    @After
    fun tearDown() {
        MessageDeletes.resetForTesting()
        MessageDeletes.onApplied = null
        MessageDeletes.storeFactory = { ctx -> SecureDeleteStore { SecureIdentityStateManager(ctx) } }
        AppStateStore.deletedBeforeArrival = null
        ContactDirectory.identityManagerProvider = { SecureIdentityStateManager(it) }
        AppStateStore.clear()
    }

    private fun fromJo(id: String, text: String = "see you at the bar") =
        BitchatMessage(id = id, sender = "Jo", content = text, timestamp = Date(1_000L), isPrivate = true, senderPeerID = jo)

    private fun delete(target: String) = MessageDelete("d-$target", target, 2_000L)
    private fun shown(id: String) = AppStateStore.privateMessages.value.values.flatten().firstOrNull { it.id == id }

    @Test fun `Jo's delete replaces her message with the deleted mark`() = runBlocking {
        AppStateStore.addPrivateMessage(jo, fromJo("t1"))
        assertTrue(MessageDeletes.onReceived(context, jo, fromFriend = true, d = delete("t1")))
        assertTrue(DeletedMessage.isDeleted(shown("t1")!!))
        assertEquals(listOf(jo to "t1"), applied)
        // A repeat is acked again and changes nothing.
        assertTrue(MessageDeletes.onReceived(context, jo, fromFriend = true, d = delete("t1")))
        assertEquals(1, applied.size)
    }

    @Test fun `Priya can't delete Jo's message`() = runBlocking {
        AppStateStore.addPrivateMessage(jo, fromJo("t1"))
        assertFalse(MessageDeletes.onReceived(context, priya, fromFriend = false, d = delete("t1")))
        assertEquals("see you at the bar", shown("t1")!!.content)
    }

    @Test fun `a late copy of a deleted message doesn't bring the text back`() = runBlocking {
        AppStateStore.addPrivateMessage(jo, fromJo("t1"))
        MessageDeletes.onReceived(context, jo, fromFriend = true, d = delete("t1"))
        assertFalse(AppStateStore.addPrivateMessageDurably(jo, fromJo("t1")))
        assertTrue(DeletedMessage.isDeleted(shown("t1")!!))
    }

    @Test fun `a delete that comes first drops the message when it arrives`() = runBlocking {
        assertTrue(MessageDeletes.onReceived(context, jo, fromFriend = true, d = delete("t1")))
        assertEquals("t1", disk.record.early!!.single().targetId)
        assertFalse(AppStateStore.addPrivateMessageDurably(jo, fromJo("t1")))
        assertEquals(null, shown("t1"))
        assertTrue(AppStateStore.hasSeenMessage("t1"))
    }

    @Test fun `an early delete from Priya doesn't drop Jo's message`() = runBlocking {
        MessageDeletes.onReceived(context, priya, fromFriend = false, d = delete("t1"))
        assertFalse(AppStateStore.deletedBeforeArrival!!("t1", jo))
    }

    @Test fun `the early list survives a restart`() = runBlocking {
        MessageDeletes.onReceived(context, jo, fromFriend = true, d = delete("t1"))
        MessageDeletes.resetForTesting()
        MessageDeletes.init(context)
        assertTrue(AppStateStore.deletedBeforeArrival!!("t1", jo))
    }

    @Test fun `wipe forgets everything`() = runBlocking {
        MessageDeletes.onReceived(context, jo, fromFriend = true, d = delete("t1"))
        MessageDeletes.queue("d9", "t9", jo)
        assertTrue(MessageDeletes.wipe(context))
        assertTrue(disk.record.early.isNullOrEmpty())
        assertTrue(MessageDeletes.states.value.isEmpty())
        assertFalse(AppStateStore.deletedBeforeArrival!!("t1", jo))
    }

    @Test fun `an early delete from someone who isn't a friend is not kept or acked`() = runBlocking {
        assertFalse(MessageDeletes.onReceived(context, priya, fromFriend = false, d = delete("t1")))
        assertTrue(disk.record.early.isNullOrEmpty())
        assertEquals(0, disk.saves)
    }

    @Test fun `a stranger can still delete their own message that is here`() = runBlocking {
        AppStateStore.addPrivateMessage(priya, fromJo("t1").copy(senderPeerID = priya))
        assertTrue(MessageDeletes.onReceived(context, priya, fromFriend = false, d = delete("t1")))
        assertTrue(DeletedMessage.isDeleted(shown("t1")!!))
    }

    @Test fun `a flood of early deletes is saved in batches, not once each`() = runBlocking {
        repeat(50) { assertTrue(MessageDeletes.onReceived(context, jo, fromFriend = true, d = delete("f$it"))) }
        assertTrue("saves=${disk.saves}", disk.saves <= 2)
        MessageDeletes.flushForTesting()
        assertEquals(50, disk.record.early!!.size)
    }

    @Test fun `one friend's flood can't push out another friend's early deletes`() = runBlocking {
        MessageDeletes.onReceived(context, priya, fromFriend = true, d = delete("p1"))
        repeat(EarlyDeletes.MAX) { MessageDeletes.onReceived(context, jo, fromFriend = true, d = delete("j$it")) }
        assertTrue(AppStateStore.deletedBeforeArrival!!("p1", priya))
    }
}
