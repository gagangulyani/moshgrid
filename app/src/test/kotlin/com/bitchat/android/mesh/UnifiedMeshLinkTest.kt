package com.bitchat.android.mesh

import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P], manifest = Config.NONE)
class UnifiedMeshLinkTest {

    private val peerID = "aaaa1111aaaa1111"

    private fun unified(): UnifiedMeshService {
        val peer = PeerInfo(
            id = peerID, nickname = "synthetic", isConnected = true, isDirectConnection = true,
            noisePublicKey = null, signingPublicKey = null, isVerifiedNickname = false, lastSeen = 1_234L
        )
        val bluetooth = mock<BluetoothMeshService> {
            on { getPeerInfo(peerID) } doReturn peer
            on { hasEstablishedSession(peerID) } doReturn true
        }
        return UnifiedMeshService(RuntimeEnvironment.getApplication(), bluetooth)
    }

    private fun setRadio(on: Boolean) {
        val manager = RuntimeEnvironment.getApplication().getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        shadowOf(manager.adapter).setEnabled(on)
    }

    @Test
    fun `linkFor reports bluetooth ready and lastSeen`() {
        setRadio(true)
        assertEquals(MeshLink(false, null, true, 1_234L), unified().linkFor(peerID))
    }

    @Test
    fun `bluetooth radio off reports not ready`() {
        setRadio(false)
        assertFalse(unified().linkFor(peerID).bleReady)
    }
}
