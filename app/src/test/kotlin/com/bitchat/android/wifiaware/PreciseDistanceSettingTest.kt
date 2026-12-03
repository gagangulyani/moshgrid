package com.bitchat.android.wifiaware

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Plan revision 6, rule S3: Wi-Fi distance is off until the person turns it on, and stays as they left it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class PreciseDistanceSettingTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Test fun `off on a fresh install`() = assertFalse(PreciseDistanceSetting.isOn(app))

    @Test fun `remembered once turned on, and off again`() {
        PreciseDistanceSetting.set(app, true)
        assertTrue(PreciseDistanceSetting.isOn(app))
        PreciseDistanceSetting.set(app, false)
        assertFalse(PreciseDistanceSetting.isOn(app))
    }
}
