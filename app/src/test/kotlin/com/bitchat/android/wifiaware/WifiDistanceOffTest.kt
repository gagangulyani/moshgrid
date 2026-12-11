package com.bitchat.android.wifiaware

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 1.8 (plan W6.2): the "Precise distance (test)" switch is gone and Wi-Fi distance stays off until a two-phone test
 * works. A 1.7.x phone that had the switch on keeps its saved choice on disk, but it no longer turns ranging on.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class WifiDistanceOffTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @After fun clear() = WifiAwareController.setRangingEnabled(false)

    @Test fun `a saved Precise distance on from 1_7 no longer turns ranging on`() {
        app.getSharedPreferences("mosh_find", android.content.Context.MODE_PRIVATE).edit()
            .putBoolean("precise_distance", true).commit()
        WifiAwareController.initialize(app, false)
        assertFalse(WifiAwareController.rangingEnabled)
    }
}
