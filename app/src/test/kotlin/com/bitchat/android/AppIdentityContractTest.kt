package com.bitchat.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * MoshGrid shows and declares only its own names. The force-finish permission was named after bitchat
 * (com.bitchat.android.permission...): Android showed that name, and a phone with another app declaring the
 * same permission under a different key would refuse to install MoshGrid (INSTALL_FAILED_DUPLICATE_PERMISSION).
 */
class AppIdentityContractTest {
    private val manifest = File("src/main/AndroidManifest.xml").readText()

    @Test fun `the app's own permission is named after its application id`() {
        assertTrue(BuildConfig.FORCE_FINISH_PERMISSION, BuildConfig.FORCE_FINISH_PERMISSION.startsWith(BuildConfig.APPLICATION_ID + "."))
    }

    @Test fun `no screen is labelled BitChat`() {
        assertFalse(Regex("""android:label="[^"]*bitchat""", RegexOption.IGNORE_CASE).containsMatchIn(manifest))
    }
}
