package com.bitchat.android.mesh

import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Build
import org.junit.Assert.assertEquals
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
class UnifiedMeshNearbyTest {

    private fun peer(id: String, connected: Boolean) = PeerInfo(
        id = id, nickname = id, isConnected = connected, isDirectConnection = connected,
        noisePublicKey = null, signingPublicKey = null, isVerifiedNickname = false, lastSeen = 1L
    )

    private fun unified(peers: List<PeerInfo>): UnifiedMeshService {
        val bluetooth = mock<BluetoothMeshService> {
            on { getPeerNicknames() } doReturn peers.associate { it.id to it.nickname }
            peers.forEach { p -> on { getPeerInfo(p.id) } doReturn p }
        }
        return UnifiedMeshService(RuntimeEnvironment.getApplication(), bluetooth)
    }

    private fun setRadio(on: Boolean) {
        val manager = RuntimeEnvironment.getApplication().getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        shadowOf(manager.adapter).setEnabled(on)
    }

    @Test
    fun `counts connected Bluetooth phones when the peer list changes`() {
        setRadio(true)
        val u = unified(listOf(peer("aaaa1111aaaa1111", true), peer("bbbb2222bbbb2222", true), peer("cccc3333cccc3333", false)))
        assertEquals(0, u.nearbyMoshPhones.value)
        u.didUpdatePeerList(emptyList())
        assertEquals(2, u.nearbyMoshPhones.value)
    }

    @Test
    fun `Bluetooth radio off counts nobody`() {
        setRadio(false)
        val u = unified(listOf(peer("aaaa1111aaaa1111", true)))
        u.didUpdatePeerList(emptyList())
        assertEquals(0, u.nearbyMoshPhones.value)
    }
}
