package com.bitchat.android.wifiaware

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import com.bitchat.android.onboarding.PermissionManager
import com.bitchat.android.ui.debug.DebugPreferenceManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** MoshGrid's Wi-Fi Aware: its own network (not BitChat's), on by default, permission never blocks setup. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class MoshWifiAwareTest {
    private lateinit var app: Application

    @Before fun setUp() {
        app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("bitchat_debug_settings", 0).edit().clear().commit()
        DebugPreferenceManager.init(app)
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_WIFI_AWARE, true)
    }

    @Test fun `MoshGrid has its own Wi-Fi Aware service name and passphrase`() {
        // Golden values: changing them splits MoshGrid phones from each other across versions.
        assertEquals("moshgrid-mesh", WifiAwareMeshService.SERVICE_NAME)
        assertEquals("moshgrid-aware-1", WifiAwareMeshService.PSK)
        assertFalse(WifiAwareMeshService.SERVICE_NAME.contains("bitchat", ignoreCase = true))
        assertFalse(WifiAwareMeshService.PSK.contains("bitchat", ignoreCase = true))
        assertTrue("Wi-Fi Aware passphrases are 8 to 63 characters", WifiAwareMeshService.PSK.length in 8..63)
    }

    @Test fun `on by default`() = assertTrue(DebugPreferenceManager.getWifiAwareEnabled())

    @Test fun `turning it off is remembered`() {
        DebugPreferenceManager.setWifiAwareEnabled(false)
        DebugPreferenceManager.init(app)
        assertFalse(DebugPreferenceManager.getWifiAwareEnabled())
    }

    @Test fun `nearby Wi-Fi permission is asked with Bluetooth`() {
        val pm = PermissionManager(app)
        assertTrue(Manifest.permission.NEARBY_WIFI_DEVICES in pm.getOptionalPermissions())
        assertTrue(Manifest.permission.NEARBY_WIFI_DEVICES in pm.nearbyWifi())
    }

    @Test fun `not asked when the user turned Wi-Fi Aware off`() {
        DebugPreferenceManager.setWifiAwareEnabled(false)
        assertFalse(Manifest.permission.NEARBY_WIFI_DEVICES in PermissionManager(app).getOptionalPermissions())
    }

    @Test fun `not asked on phones without Wi-Fi Aware`() {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_WIFI_AWARE, false)
        assertFalse(Manifest.permission.NEARBY_WIFI_DEVICES in PermissionManager(app).getOptionalPermissions())
    }

    @Test fun `status line`() {
        fun s(supported: Boolean = true, enabled: Boolean = true, permission: Boolean = true, available: Boolean = true) =
            WifiAwareStatusLine.of(supported, enabled, permission, available)
        assertEquals("Not available on this phone", s(supported = false))
        assertEquals("Off", s(enabled = false))
        assertEquals("Needs Nearby Wi-Fi permission", s(permission = false))
        assertEquals("Waiting for Wi-Fi to be on", s(available = false))
        assertEquals("Reaches a bit further", s())
        assertEquals("On, resting until a MoshGrid phone is near", WifiAwareStatusLine.of(true, true, true, true, resting = true))
    }
}
