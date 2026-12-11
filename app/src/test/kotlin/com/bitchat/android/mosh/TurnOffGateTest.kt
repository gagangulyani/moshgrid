package com.bitchat.android.mosh

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import com.bitchat.android.service.BootCompletedReceiver
import com.bitchat.android.service.MeshForegroundService
import com.bitchat.android.service.MeshServicePreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.verify
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** "Turn off MoshGrid" stays off: the saved switch and the start paths that read it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TurnOffGateTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        TurnOff.clear(app)
        MeshServicePreferences.init(app)
        MeshServicePreferences.setBackgroundEnabled(true)
        shadowOf(app).grantPermissions(
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN,
        )
        while (shadowOf(app).nextStartedService != null) { /* drain */ }
    }

    @After
    fun tearDown() = TurnOff.clear(app)

    @Test
    fun `the switch is saved and read back`() {
        assertFalse(TurnOff.isOff(app))
        assertTrue(TurnOff.markOff(app, nowMs = 1_000))
        assertTrue(TurnOff.isOff(app))
        assertEquals(1_000L, TurnOff.state(app).offSinceMs)
    }

    @Test
    fun `turning on gives the time it was off and clears the switch`() {
        TurnOff.markOff(app, nowMs = 1_000)
        assertEquals(60_000L, TurnOff.markOn(app, nowMs = 61_000))
        assertFalse(TurnOff.isOff(app))
        assertEquals(0L, TurnOff.markOn(app, nowMs = 90_000))
    }

    @Test
    fun `erase clears the switch`() {
        TurnOff.markOff(app, nowMs = 1_000)
        TurnOff.clear(app)
        assertFalse(TurnOff.isOff(app))
    }

    @Test
    fun `the mesh service is not started while off`() {
        TurnOff.markOff(app, nowMs = 1_000)
        val caller = spy<Context>(app)
        assertFalse(MeshForegroundService.start(caller))
        verify(caller, never()).startForegroundService(any())
        verify(caller, never()).startService(any())
    }

    @Test
    fun `the mesh service starts when on`() {
        assertTrue(MeshForegroundService.start(app))
        assertNotNull(shadowOf(app).nextStartedService)
    }

    @Test
    fun `boot and app update leave it off`() {
        TurnOff.markOff(app, nowMs = 1_000)
        BootCompletedReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        BootCompletedReceiver().onReceive(app, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test
    fun `boot starts it when on`() {
        BootCompletedReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertNotNull(shadowOf(app).nextStartedService)
    }
}
