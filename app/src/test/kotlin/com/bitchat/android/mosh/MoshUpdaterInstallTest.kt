package com.bitchat.android.mosh

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest

/**
 * The self-updater must never install a file that isn't the exact download the site announced, signed
 * with MoshGrid's own key. A bug here would install a damaged or someone else's APK on every phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MoshUpdaterInstallTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun staged(vc: Int, bytes: ByteArray): File =
        File(app.cacheDir, "update/MoshGrid-$vc.apk").apply { parentFile?.mkdirs(); writeBytes(bytes) }

    @Test fun `a file with the right hash but not signed by MoshGrid is refused and deleted`() {
        val bytes = "not an apk".toByteArray()
        val file = staged(9001, bytes)
        val u = AvailableUpdate(9001, "9.0.1", "https://moshgrid.vercel.app/downloads/x.apk", sha(bytes))
        MoshUpdater.install(app, u)
        val s = MoshUpdater.state.value
        assertTrue(s.toString(), s is MoshUpdater.State.Failed)
        assertEquals("That file isn't signed by MoshGrid, so it wasn't installed.", (s as MoshUpdater.State.Failed).reason)
        assertFalse("the refused file is removed", file.exists())
        assertTrue("no install session was opened", app.packageManager.packageInstaller.allSessions.isEmpty())
    }

    @Test fun `a damaged download that can't be fetched again is never installed`() {
        val file = staged(9002, "damaged".toByteArray())
        // The announced hash doesn't match, and the url can't be reached in a test: the updater must give up.
        val u = AvailableUpdate(9002, "9.0.2", "http://127.0.0.1:9/none.apk", sha("the real one".toByteArray()))
        MoshUpdater.install(app, u)
        assertTrue(MoshUpdater.state.value is MoshUpdater.State.Failed)
        assertFalse(file.exists())
        assertTrue(app.packageManager.packageInstaller.allSessions.isEmpty())
    }
}
