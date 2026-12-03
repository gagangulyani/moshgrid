package com.bitchat.android.wifiaware

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Whether this phone can range to a friend over Wi-Fi RTT right now. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class RttSupportTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val available: (Context) -> Boolean = { true }

    @Before fun allGood() {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_WIFI_RTT, true)
        shadowOf(app.getSystemService(LocationManager::class.java)).setLocationEnabled(true)
        shadowOf(app).grantPermissions(Manifest.permission.NEARBY_WIFI_DEVICES)
    }

    @Test fun `everything in place means usable`() {
        val status = RttSupport.evaluate(app, available)
        assertEquals(RttSupport.Status(feature = true, available = true, locationOn = true, permitted = true), status)
        assertTrue(status.usable)
        assertNull(status.reason)
    }

    @Test fun `no Wi-Fi RTT feature means unusable`() {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_WIFI_RTT, false)
        val status = RttSupport.evaluate(app, available)
        assertFalse(status.feature)
        assertFalse(status.usable)
        assertFalse(RttSupport.hasFeature(app))
        assertEquals(RttSupport.Reason.NoFeature, status.reason)
    }

    @Test fun `RTT switched off by the system means unusable`() {
        val status = RttSupport.evaluate(app) { false }
        assertFalse(status.available)
        assertFalse(status.usable)
        assertEquals(RttSupport.Reason.WifiOrRttOff, status.reason)
    }

    @Test fun `location off means unusable`() {
        shadowOf(app.getSystemService(LocationManager::class.java)).setLocationEnabled(false)
        val status = RttSupport.evaluate(app, available)
        assertFalse(status.locationOn)
        assertFalse(status.usable)
        assertEquals(RttSupport.Reason.LocationOff, status.reason)
    }

    @Test fun `Android 13 and up needs nearby Wi-Fi devices`() {
        shadowOf(app).denyPermissions(Manifest.permission.NEARBY_WIFI_DEVICES)
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertFalse(RttSupport.evaluate(app, available).permitted)
        assertEquals(RttSupport.Reason.NoPermission, RttSupport.evaluate(app, available).reason)
        assertEquals(Manifest.permission.NEARBY_WIFI_DEVICES, RttSupport.rangingPermission(33))
    }

    @Test fun `below Android 13 needs fine location`() =
        assertEquals(Manifest.permission.ACCESS_FINE_LOCATION, RttSupport.rangingPermission(32))

    @Test @Config(sdk = [32])
    fun `below Android 13 fine location alone is enough`() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertTrue(RttSupport.evaluate(app, available).permitted)
    }
}
