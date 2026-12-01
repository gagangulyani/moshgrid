package com.bitchat.android.wifiaware

import android.app.Application
import com.bitchat.android.ui.NotificationManager
import androidx.test.core.app.ApplicationProvider
import com.bitchat.android.crypto.EncryptionService
import com.bitchat.android.mesh.BluetoothMeshService
import com.bitchat.android.mesh.FragmentingPacketSender
import com.bitchat.android.mesh.MeshCore
import com.bitchat.android.model.NoisePayload
import com.bitchat.android.model.NoisePayloadType
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedConstruction
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Help, location, meeting points, Ring and invites must be able to travel over Wi-Fi Aware, not only
 * chat. Before this, WifiAwareMeshService kept MeshService's default sendMoshPayload, which returns
 * false, so every MoshGrid payload silently skipped Wi-Fi Aware.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WifiAwareMoshPayloadTest {
    private val stubs = mutableListOf<MockedConstruction<*>>()
    private lateinit var core: MockedConstruction<MeshCore>
    private val friend = "0011223344556677"

    @Before fun setUp() {
        // Robolectric has no AndroidKeyStore, and these collaborators are not under test.
        stubs += Mockito.mockConstruction(EncryptionService::class.java) { mock, _ ->
            whenever(mock.getIdentityFingerprint()).thenReturn("00112233445566778899aabbccddeeff")
        }
        stubs += Mockito.mockConstruction(BluetoothMeshService::class.java)
        stubs += Mockito.mockConstruction(NotificationManager::class.java)
        core = Mockito.mockConstruction(MeshCore::class.java).also { stubs += it }
        stubs += Mockito.mockConstruction(FragmentingPacketSender::class.java)
    }

    @After fun tearDown() = stubs.forEach { it.close() }

    private fun service() = WifiAwareMeshService(ApplicationProvider.getApplicationContext<Application>())

    @Test fun `Wi-Fi Aware sends MoshGrid payloads, encrypted by the shared core`() {
        val s = service()
        val help = NoisePayload(NoisePayloadType.HELP, byteArrayOf(1))
        assertTrue(s.sendMoshPayload(help, friend))
        verify(core.constructed().single()).sendNoisePayload(eq(help), eq(friend))
    }

    @Test fun `other Noise types do not go through this door`() {
        val s = service()
        assertFalse(s.sendMoshPayload(NoisePayload(NoisePayloadType.PRIVATE_MESSAGE, byteArrayOf(1)), friend))
        verify(core.constructed().single(), never()).sendNoisePayload(any(), any())
    }
}
