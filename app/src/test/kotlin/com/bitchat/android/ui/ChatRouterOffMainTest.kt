package com.bitchat.android.ui

import android.app.Application
import android.os.Build
import com.bitchat.android.identity.SecureIdentityStateManager
import com.bitchat.android.mesh.BluetoothMeshService
import com.bitchat.android.mesh.MeshService
import com.bitchat.android.model.BitchatMessage
import com.bitchat.android.model.DeliveryStatus
import com.bitchat.android.services.AppStateStore
import com.bitchat.android.services.MessageDeletes
import com.bitchat.android.services.MessageRouter
import com.bitchat.android.services.MessageRouterDeleteTest
import com.bitchat.android.services.MessageRouterTest
import com.bitchat.android.services.SecureDeleteStore
import com.bitchat.android.services.SecureOutboxStore
import com.bitchat.android.services.SeenMessageStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedConstruction
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Date

/** Router work (encrypted prefs writes, sends under the router lock) from chat actions runs off the main thread. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P], manifest = Config.NONE)
@OptIn(ExperimentalCoroutinesApi::class)
class ChatRouterOffMainTest {
    private val main = StandardTestDispatcher()
    private val io = StandardTestDispatcher()
    private val application: Application = RuntimeEnvironment.getApplication()
    private val me = "aaaaaaaaaaaaaaaa"
    private val jo = "bbbbbbbbbbbbbbbb"
    private lateinit var mesh: MeshService
    private lateinit var viewModel: ChatViewModel
    private lateinit var router: MessageRouter
    private lateinit var identityConstruction: MockedConstruction<SecureIdentityStateManager>
    private lateinit var notificationConstruction: MockedConstruction<NotificationManager>

    @Before
    fun setUp() {
        Dispatchers.setMain(main)
        AppStateStore.clear()
        mesh = mock()
        whenever(mesh.myPeerID).thenReturn(me)
        whenever(mesh.getPeerNicknames()).thenReturn(emptyMap())
        whenever(mesh.sendPrivateMessageVia(any(), any(), any(), any(), any())).thenReturn(false)
        identityConstruction = Mockito.mockConstruction(SecureIdentityStateManager::class.java)
        notificationConstruction = Mockito.mockConstruction(NotificationManager::class.java)
        SeenMessageStore.getInstance(application)
        MessageRouter.disableSchedulerForTesting = true
        MessageRouter.resetForTesting()
        MessageRouter.storeFactory = { MessageRouterTest.MemoryOutboxStore() }
        MessageDeletes.resetForTesting()
        MessageDeletes.storeFactory = { MessageRouterDeleteTest.MemoryDeleteStore() }
        router = MessageRouter.getInstance(application, mesh)
        router.nostrSend = { _, _, _, _ -> }
        router.deleteSend = { _, _, _ -> false }
        viewModel = ChatViewModel(application, mock<BluetoothMeshService>(), mesh)
        viewModel.routerDispatcher = io
    }

    @After
    fun tearDown() {
        MessageRouter.resetForTesting()
        MessageRouter.disableSchedulerForTesting = false
        MessageRouter.storeFactory = { ctx -> SecureOutboxStore { SecureIdentityStateManager(ctx) } }
        MessageDeletes.resetForTesting()
        MessageDeletes.storeFactory = { ctx -> SecureDeleteStore { SecureIdentityStateManager(ctx) } }
        notificationConstruction.close()
        identityConstruction.close()
        AppStateStore.clear()
        Dispatchers.resetMain()
    }

    private fun mine(id: String) = BitchatMessage(id = id, sender = "Ana", content = "see you at the bar", timestamp = Date(1_000L),
        isPrivate = true, recipientNickname = "Jo", senderPeerID = me, deliveryStatus = DeliveryStatus.Failed("x"))

    @Test fun `delete for me forgets the outbox entry on the background dispatcher`() {
        router.sendPrivate("see you at the bar", jo, "Jo", "m1")
        viewModel.deleteMessageForMe("m1")
        assertEquals(1, router.outbox.size)
        io.scheduler.advanceUntilIdle()
        assertEquals(0, router.outbox.size)
    }

    @Test fun `clear chat forgets the chat's outbox on the background dispatcher`() {
        router.sendPrivate("see you at the bar", jo, "Jo", "m1")
        viewModel.clearChat(jo, null)
        assertEquals(1, router.outbox.size)
        io.scheduler.advanceUntilIdle()
        assertEquals(0, router.outbox.size)
    }

    @Test fun `send again goes through the router on the background dispatcher`() {
        viewModel.sendAgain(jo, mine("m2"))
        assertNull(router.waitingSince("m2"))
        io.scheduler.advanceUntilIdle()
        assertEquals(true, router.waitingSince("m2") != null)
    }

    @Test fun `delete for everyone queues the delete on the background dispatcher`() {
        viewModel.deleteForEveryone(jo, mine("m3"))
        assertNull(MessageDeletes.outbox.stateOf("m3"))
        io.scheduler.advanceUntilIdle()
        assertEquals(com.bitchat.android.services.DeleteOutbox.State.WAITING, MessageDeletes.outbox.stateOf("m3"))
    }
}
