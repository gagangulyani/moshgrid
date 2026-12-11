package com.bitchat.android.mosh

import android.app.Application
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A failed install must say why. Reports keep only fixed event texts ("update_failed 3"), so
 * Android's status code has to travel in the event itself, not in an exception message.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UpdateFailedStatusTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test fun `a refused install records Android's status code with the event`() {
        MoshMonitor.wipe(app)
        val status = Intent().putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_ABORTED)
        MoshUpdater.onStatus(app, status)
        assertEquals("update_failed ${PackageInstaller.STATUS_FAILURE_ABORTED}", MoshMonitor.recent(app))
    }
}
