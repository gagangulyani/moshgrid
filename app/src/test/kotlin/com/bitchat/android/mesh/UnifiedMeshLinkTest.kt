package com.bitchat.android.mesh

import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Build
import com.bitchat.android.model.NoisePayload
import com.bitchat.android.model.NoisePayloadType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P], manifest = Config.NONE)
class UnifiedMeshLinkTest {

    private val peerID = "aaaa1111aaaa1111"

    private fun unified(direct: Boolean = true): UnifiedMeshService {
        val peer = PeerInfo(
            id = peerID, nickname = "synthetic", isConnected = true, isDirectConnection = direct,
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
        assertEquals(MeshLink(false, null, true, 1_234L, bleDirect = true), unified().linkFor(peerID))
    }

    @Test
    fun `a friend heard only through other phones is ready but not direct`() {
        setRadio(true)
        assertEquals(MeshLink(false, null, true, 1_234L, bleDirect = false), unified(direct = false).linkFor(peerID))
    }

    @Test
    fun `bluetooth radio off reports not ready`() {
        setRadio(false)
        assertFalse(unified().linkFor(peerID).bleReady)
    }

    private fun wifiPeer(lastSeen: Long) = PeerInfo(
        id = peerID, nickname = "synthetic", isConnected = true, isDirectConnection = true,
        noisePublicKey = null, signingPublicKey = null, isVerifiedNickname = false, lastSeen = lastSeen
    )

    private fun fakeWifi(lastSeen: Long, accepts: Boolean = true): MeshService = mock {
        on { getPeerInfo(peerID) } doReturn wifiPeer(lastSeen)
        on { hasEstablishedSession(peerID) } doReturn true
        on { sendMoshPayload(any(), any()) } doReturn accepts
    }

    private val payload = NoisePayload(NoisePayloadType.PRIVATE_MESSAGE, byteArrayOf(1))

    private fun bluetoothMock(): BluetoothMeshService = mock {
        on { getPeerInfo(peerID) } doReturn wifiPeer(System.currentTimeMillis())
        on { hasEstablishedSession(peerID) } doReturn true
        on { sendMoshPayload(any(), any()) } doReturn true
    }

    @Test
    fun `fresh wifi is preferred for mosh payloads`() {
        setRadio(true)
        val bt = bluetoothMock()
        val wifi = fakeWifi(System.currentTimeMillis() - 1_000L)
        val u = UnifiedMeshService(RuntimeEnvironment.getApplication(), bt)
        u.wifiServiceOverride = wifi
        u.sendMoshPayload(payload, peerID)
        verify(wifi).sendMoshPayload(payload, peerID)
        verify(bt, never()).sendMoshPayload(any(), any())
    }

    @Test
    fun `stale wifi is not preferred`() {
        setRadio(true)
        val bt = bluetoothMock()
        val wifi = fakeWifi(System.currentTimeMillis() - 10 * 60_000L)
        val u = UnifiedMeshService(RuntimeEnvironment.getApplication(), bt)
        u.wifiServiceOverride = wifi
        u.sendMoshPayload(payload, peerID)
        verify(bt).sendMoshPayload(payload, peerID)
        verify(wifi, never()).sendMoshPayload(any(), any())
    }

    @Test
    fun `future-dated wifi is not preferred`() {
        setRadio(true)
        val bt = bluetoothMock()
        val wifi = fakeWifi(System.currentTimeMillis() + 10 * 60_000L)
        val u = UnifiedMeshService(RuntimeEnvironment.getApplication(), bt)
        u.wifiServiceOverride = wifi
        u.sendMoshPayload(payload, peerID)
        verify(bt).sendMoshPayload(payload, peerID)
        verify(wifi, never()).sendMoshPayload(any(), any())
    }

    @Test
    fun `no wifi service keeps bluetooth`() {
        setRadio(true)
        val bt = bluetoothMock()
        val u = UnifiedMeshService(RuntimeEnvironment.getApplication(), bt)
        u.sendMoshPayload(payload, peerID)
        verify(bt).sendMoshPayload(payload, peerID)
    }

    @Test
    fun `wifi refuses mosh payload, bluetooth is used`() {
        setRadio(true)
        val bt = bluetoothMock()
        val wifi = fakeWifi(System.currentTimeMillis() - 1_000L, accepts = false)
        val u = UnifiedMeshService(RuntimeEnvironment.getApplication(), bt)
        u.wifiServiceOverride = wifi
        assertTrue(u.sendMoshPayload(payload, peerID))
        verify(wifi).sendMoshPayload(payload, peerID)
        verify(bt).sendMoshPayload(payload, peerID)
    }
}
