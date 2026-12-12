package com.bitchat.android.mesh

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeAdvertiser
import android.bluetooth.le.BluetoothLeScanner
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner

/**
 * 1.8: Android has no scanner or advertiser while Bluetooth is off. They were looked up once, when the app started,
 * so opening the app with Bluetooth off and turning it on later left the mesh dead until the app was restarted.
 */
@RunWith(RobolectricTestRunner::class)
class BluetoothOffAtStartTest {
    private val scope = CoroutineScope(StandardTestDispatcher())
    private val adapter = mock<BluetoothAdapter> { on { isEnabled } doReturn false }
    private val bluetoothManager = mock<BluetoothManager> { on { this.adapter } doReturn adapter }
    private val context = mock<Context> { on { getSystemService(Context.BLUETOOTH_SERVICE) } doReturn bluetoothManager }
    private val permissions = mock<BluetoothPermissionManager> { on { hasBluetoothPermissions() } doReturn true }

    @After
    fun tearDown() = scope.cancel()

    private fun turnBluetoothOn() {
        val scanner = mock<BluetoothLeScanner>()
        val advertiser = mock<BluetoothLeAdvertiser>()
        whenever(adapter.isEnabled).thenReturn(true)
        whenever(adapter.bluetoothLeScanner).thenReturn(scanner)
        whenever(adapter.bluetoothLeAdvertiser).thenReturn(advertiser)
    }

    @Test
    fun `scanning starts once Bluetooth is turned on`() {
        val client = BluetoothGattClientManager(context, scope, mock(), permissions, mock(), null)
        assertFalse(client.start())
        turnBluetoothOn()
        assertTrue(client.start())
    }

    @Test
    fun `advertising starts once Bluetooth is turned on`() {
        val server = BluetoothGattServerManager(context, scope, mock(), permissions, mock(), null, "0011223344556677")
        assertFalse(server.start())
        turnBluetoothOn()
        assertTrue(server.start())
    }
}
