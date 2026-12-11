package com.bitchat.android.nostr

import android.os.Build
import com.bitchat.android.services.AppStateStore
import com.bitchat.android.services.ConversationRepository
import com.bitchat.android.services.InMemoryConversationStorageCipher
import com.bitchat.android.services.SeenMessageStore
import com.bitchat.android.ui.ChatState
import com.bitchat.android.ui.DataManager
import com.bitchat.android.ui.MessageManager
import com.bitchat.android.ui.NoiseSessionDelegate
import com.bitchat.android.ui.PrivateChatManager
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P], manifest = Config.NONE)
@OptIn(ExperimentalCoroutinesApi::class)
class NostrDirectMessageHandlerTest {
    private val gson = Gson()
    private lateinit var scope: CoroutineScope
    private lateinit var conversationRepository: ConversationRepository
    private lateinit var conversationDatabaseName: String

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        AppStateStore.clear()
        conversationDatabaseName = "nostr-dm-${UUID.randomUUID()}.db"
        conversationRepository = ConversationRepository(
            context = RuntimeEnvironment.getApplication(),
            dispatcher = Dispatchers.Unconfined,
            databaseName = conversationDatabaseName,
            storageCipher = InMemoryConversationStorageCipher()
        )
        AppStateStore.setConversationRepositoryForTest(conversationRepository)
    }

    @After
    fun tearDown() {
        AppStateStore.clear()
        AppStateStore.setConversationRepositoryForTest(null)
        conversationRepository.closeForTest()
        RuntimeEnvironment.getApplication()
            .deleteDatabase(conversationDatabaseName)
        scope.cancel()
        Dispatchers.resetMain()
    }

    @Test
    fun `private messages use authenticated rumor time instead of randomized gift wrap time`() {
        val application = RuntimeEnvironment.getApplication()
        val state = ChatState(scope).apply { setNickname("recipient") }
        val dataManager = DataManager(application)
        val messageManager = MessageManager(state)
        val privateChatManager = PrivateChatManager(
            state = state,
            messageManager = messageManager,
            dataManager = dataManager,
            noiseSessionDelegate = mock<NoiseSessionDelegate>()
        )
        val seenStore = mock<SeenMessageStore>()
        whenever(seenStore.hasDelivered(any())).thenReturn(true)
        whenever(seenStore.hasBeenReadLocally(any())).thenReturn(false)
        val handler = NostrDirectMessageHandler(
            application = application,
            state = state,
            privateChatManager = privateChatManager,
            updateDeliveryStatus = { _, _ -> },
            scope = scope,
            repo = GeohashRepository(application, state, dataManager, scope),
            dataManager = dataManager,
            seenStoreProvider = { seenStore }
        )
        val sender = NostrIdentity.generate()
        val recipient = NostrIdentity.generate()
        val now = (System.currentTimeMillis() / 1000).toInt()
        val firstRumorTime = now - 120
        val secondRumorTime = now - 60
        val firstId = "first-real-time"
        val secondId = "second-real-time"

        val first = privateMessageGiftWrap(
            content = requireNotNull(
                NostrEmbeddedBitChat.encodePMForNostrNoRecipient(
                    content = "first",
                    messageID = firstId
                )
            ),
            sender = sender,
            recipient = recipient,
            rumorCreatedAt = firstRumorTime,
            giftWrapCreatedAt = now - 5
        )
        val second = privateMessageGiftWrap(
            content = requireNotNull(
                NostrEmbeddedBitChat.encodePMForNostrNoRecipient(
                    content = "second",
                    messageID = secondId
                )
            ),
            sender = sender,
            recipient = recipient,
            rumorCreatedAt = secondRumorTime,
            giftWrapCreatedAt = now - 86_400
        )

        handler.onGiftWrap(first, "", recipient)
        waitForMessage(state, firstId)
        handler.onGiftWrap(second, "", recipient)
        waitForMessage(state, secondId)

        val messages = state.getPrivateChatsValue().values.single()
        assertEquals(listOf(firstId, secondId), messages.map { it.id })
        assertEquals(firstRumorTime * 1000L, messages[0].timestamp.time)
        assertEquals(secondRumorTime * 1000L, messages[1].timestamp.time)
    }

    @Test
    fun `blocked geohash sender gets no delivery ack`() {
        val application = RuntimeEnvironment.getApplication()
        val state = ChatState(scope).apply { setNickname("recipient") }
        val dataManager = DataManager(application)
        val privateChatManager = PrivateChatManager(
            state = state,
            messageManager = MessageManager(state),
            dataManager = dataManager,
            noiseSessionDelegate = mock<NoiseSessionDelegate>()
        )
        val seenStore = mock<SeenMessageStore>()
        val handler = NostrDirectMessageHandler(
            application = application,
            state = state,
            privateChatManager = privateChatManager,
            updateDeliveryStatus = { _, _ -> },
            scope = scope,
            repo = GeohashRepository(application, state, dataManager, scope),
            dataManager = dataManager,
            seenStoreProvider = { seenStore }
        )
        val sender = NostrIdentity.generate()
        val recipient = NostrIdentity.generate()
        dataManager.addGeohashBlockedUser(sender.publicKeyHex.lowercase())
        val now = (System.currentTimeMillis() / 1000).toInt()

        val giftWrap = privateMessageGiftWrap(
            content = requireNotNull(
                NostrEmbeddedBitChat.encodePMForNostrNoRecipient(
                    content = "hello",
                    messageID = "blocked-message"
                )
            ),
            sender = sender,
            recipient = recipient,
            rumorCreatedAt = now - 60,
            giftWrapCreatedAt = now - 5
        )

        try {
            handler.onGiftWrap(giftWrap, "zzzzzz", recipient)

            // The handler runs on an unconfined scope and drops a blocked sender before
            // its first suspension, so nothing can still be in flight here.
            assertEquals(emptyList<String>(), state.getPrivateChatsValue().values.flatten().map { it.id })
            verify(seenStore, never()).hasDelivered(any())
            verify(seenStore, never()).markDelivered(any())
        } finally {
            dataManager.removeGeohashBlockedUser(sender.publicKeyHex.lowercase())
        }
    }

    @Test
    fun `duplicate internet copy inside a minute of the last ack is not acked again`() {
        val seenStore = mock<SeenMessageStore>()
        whenever(seenStore.hasBeenReadLocally(any())).thenReturn(false)
        val id = deliverTwice(seenStore, gapMs = 10_000)
        verify(seenStore, times(1)).markDelivered(id)
    }

    @Test
    fun `duplicate internet copy is acked again after a minute even if an ack was saved`() {
        // The first ack was lost: the sender's outbox sends the same id again. Ack every such copy.
        val seenStore = mock<SeenMessageStore>()
        whenever(seenStore.hasDelivered(any())).thenReturn(true)
        whenever(seenStore.hasBeenReadLocally(any())).thenReturn(false)
        val id = deliverTwice(seenStore, gapMs = 61_000)
        verify(seenStore, times(2)).markDelivered(id)
    }

    @Test
    fun `a late copy after the chat was deleted does not bring it back and is acked`() {
        val seenStore = mock<SeenMessageStore>()
        whenever(seenStore.hasDelivered(any())).thenReturn(false)
        whenever(seenStore.hasBeenReadLocally(any())).thenReturn(false)
        val h = harness(seenStore)
        val id = "deleted-chat-message"
        h.deliver(id)
        waitForMessage(h.state, id)
        val conversation = h.state.getPrivateChatsValue().keys.single()
        h.messageManager.clearPrivateMessages(conversation)

        // The sender's outbox sends the same id again.
        h.deliver(id)
        kotlinx.coroutines.runBlocking {
            withTimeout(5_000) {
                while (org.mockito.Mockito.mockingDetails(seenStore).invocations.count { it.method.name == "markDelivered" } < 2) delay(10)
            }
        }
        assertEquals(emptyList<String>(), h.state.getPrivateChatsValue().values.flatten().map { it.id })
        assertEquals(emptyList<String>(), AppStateStore.privateMessages.value.values.flatten().map { it.id })
    }

    @Test
    fun `a late copy after the chat was deleted stays out after a restart`() {
        val seenStore = mock<SeenMessageStore>()
        whenever(seenStore.hasDelivered(any())).thenReturn(false)
        whenever(seenStore.hasBeenReadLocally(any())).thenReturn(false)
        val first = harness(seenStore)
        val id = "deleted-chat-restart"
        first.deliver(id)
        waitForMessage(first.state, id)
        first.messageManager.clearPrivateMessages(first.state.getPrivateChatsValue().keys.single())

        // A restart forgets the in-memory seen ids; the stored tombstone still refuses the id.
        AppStateStore.clear()
        val again = harness(seenStore, sender = first.sender, recipient = first.recipient)
        again.deliver(id)
        kotlinx.coroutines.runBlocking {
            withTimeout(5_000) {
                while (org.mockito.Mockito.mockingDetails(seenStore).invocations.count { it.method.name == "hasBeenReadLocally" } < 2) delay(10)
            }
            AppStateStore.awaitConversationPersistence()
        }
        assertEquals(emptyList<String>(), again.state.getPrivateChatsValue().values.flatten().map { it.id })
        assertEquals(emptyList<String>(), AppStateStore.privateMessages.value.values.flatten().map { it.id })
    }

    @Test
    fun `an internet message whose text is the deleted mark arrives as plain text`() {
        val seenStore = mock<SeenMessageStore>()
        whenever(seenStore.hasBeenReadLocally(any())).thenReturn(false)
        val h = harness(seenStore, content = com.bitchat.android.mosh.DeletedMessage.MARK)
        h.deliver("forged-mark")
        waitForMessage(h.state, "forged-mark")
        val m = h.state.getPrivateChatsValue().values.flatten().single { it.id == "forged-mark" }
        org.junit.Assert.assertFalse(com.bitchat.android.mosh.DeletedMessage.isDeleted(m))
        org.junit.Assert.assertFalse(m.content.startsWith("\u0000"))
    }

    private class Harness(
        val state: ChatState,
        val messageManager: MessageManager,
        val sender: NostrIdentity,
        val recipient: NostrIdentity,
        val deliver: (String) -> Unit
    )

    private fun harness(
        seenStore: SeenMessageStore,
        sender: NostrIdentity = NostrIdentity.generate(),
        recipient: NostrIdentity = NostrIdentity.generate(),
        content: String = "synthetic"
    ): Harness {
        val application = RuntimeEnvironment.getApplication()
        val state = ChatState(scope).apply { setNickname("recipient") }
        val dataManager = DataManager(application)
        val messageManager = MessageManager(state)
        var clock = 0L
        val handler = NostrDirectMessageHandler(
            ackClock = { clock += 61_000; clock },
            application = application,
            state = state,
            privateChatManager = PrivateChatManager(
                state = state,
                messageManager = messageManager,
                dataManager = dataManager,
                noiseSessionDelegate = mock<NoiseSessionDelegate>()
            ),
            updateDeliveryStatus = { _, _ -> },
            scope = scope,
            repo = GeohashRepository(application, state, dataManager, scope),
            dataManager = dataManager,
            seenStoreProvider = { seenStore }
        )
        val now = (System.currentTimeMillis() / 1000).toInt()
        return Harness(state, messageManager, sender, recipient) { id ->
            handler.onGiftWrap(
                privateMessageGiftWrap(
                    content = requireNotNull(NostrEmbeddedBitChat.encodePMForNostrNoRecipient(content = content, messageID = id)),
                    sender = sender,
                    recipient = recipient,
                    rumorCreatedAt = now - 60,
                    giftWrapCreatedAt = now - 5
                ),
                "",
                recipient
            )
        }
    }

    /** Delivers two gift wraps carrying the same private message ID; returns that ID. */
    private fun deliverTwice(seenStore: SeenMessageStore, gapMs: Long): String {
        var now = 1_000_000L
        val application = RuntimeEnvironment.getApplication()
        val state = ChatState(scope).apply { setNickname("recipient") }
        val dataManager = DataManager(application)
        val privateChatManager = PrivateChatManager(
            state = state,
            messageManager = MessageManager(state),
            dataManager = dataManager,
            noiseSessionDelegate = mock<NoiseSessionDelegate>()
        )
        val handler = NostrDirectMessageHandler(
            application = application,
            state = state,
            privateChatManager = privateChatManager,
            updateDeliveryStatus = { _, _ -> },
            scope = scope,
            repo = GeohashRepository(application, state, dataManager, scope),
            dataManager = dataManager,
            seenStoreProvider = { seenStore },
            ackClock = { now }
        )
        val sender = NostrIdentity.generate()
        val recipient = NostrIdentity.generate()
        val nowSec = (System.currentTimeMillis() / 1000).toInt()
        val id = "dup-message"
        fun wrap() = privateMessageGiftWrap(
            content = requireNotNull(NostrEmbeddedBitChat.encodePMForNostrNoRecipient(content = "synthetic", messageID = id)),
            sender = sender,
            recipient = recipient,
            rumorCreatedAt = nowSec - 60,
            giftWrapCreatedAt = nowSec - 5
        )
        handler.onGiftWrap(wrap(), "", recipient)
        waitForMessage(state, id)
        kotlinx.coroutines.runBlocking {
            withTimeout(5_000) {
                while (org.mockito.Mockito.mockingDetails(seenStore).invocations.none { it.method.name == "markDelivered" }) delay(10)
            }
        }
        now += gapMs
        handler.onGiftWrap(wrap(), "", recipient)
        // Unconfined scope: a duplicate is handled before onGiftWrap returns (no suspension on that path).
        kotlinx.coroutines.runBlocking { delay(200) }
        return id
    }

    private fun waitForMessage(state: ChatState, messageId: String) {
        kotlinx.coroutines.runBlocking {
            withTimeout(5_000) {
                while (state.getPrivateChatsValue().values.flatten().none { it.id == messageId }) {
                    delay(10)
                }
            }
        }
    }

    private fun privateMessageGiftWrap(
        content: String,
        sender: NostrIdentity,
        recipient: NostrIdentity,
        rumorCreatedAt: Int,
        giftWrapCreatedAt: Int
    ): NostrEvent {
        val rumorBase = NostrEvent(
            pubkey = sender.publicKeyHex,
            createdAt = rumorCreatedAt,
            kind = NostrKind.DIRECT_MESSAGE,
            tags = listOf(listOf("p", recipient.publicKeyHex)),
            content = content
        )
        val rumor = rumorBase.copy(id = rumorBase.computeEventIdHex())
        val sealContent = NostrCrypto.encryptNIP44(
            plaintext = gson.toJson(rumor),
            recipientPublicKeyHex = recipient.publicKeyHex,
            senderPrivateKeyHex = sender.privateKeyHex
        )
        val seal = NostrEvent(
            pubkey = sender.publicKeyHex,
            createdAt = giftWrapCreatedAt,
            kind = NostrKind.SEAL,
            tags = emptyList(),
            content = sealContent
        ).sign(sender.privateKeyHex)

        val (wrapPrivateKey, wrapPublicKey) = NostrCrypto.generateKeyPair()
        val giftWrapContent = NostrCrypto.encryptNIP44(
            plaintext = gson.toJson(seal),
            recipientPublicKeyHex = recipient.publicKeyHex,
            senderPrivateKeyHex = wrapPrivateKey
        )
        return NostrEvent(
            pubkey = wrapPublicKey,
            createdAt = giftWrapCreatedAt,
            kind = NostrKind.GIFT_WRAP,
            tags = listOf(listOf("p", recipient.publicKeyHex)),
            content = giftWrapContent
        ).sign(wrapPrivateKey)
    }
}
