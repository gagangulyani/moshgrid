package com.bitchat.android.services

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.bitchat.android.identity.SecureIdentityStateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class BlockedNamesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefsName = "blocked-${UUID.randomUUID()}"
    private fun store() = BlockedNames(SecureIdentityStateManager(context.getSharedPreferences(prefsName, Context.MODE_PRIVATE), testOnly = true))

    @Test fun `names are kept across restarts and forgotten on unblock`() {
        store().put("ab12", "Priya")
        store().put("cd34", "Jo")
        assertEquals(mapOf("ab12" to "Priya", "cd34" to "Jo"), store().all())
        store().remove("ab12")
        assertEquals(mapOf("cd34" to "Jo"), store().all())
    }

    @Test fun `panic clear forgets every name`() {
        store().put("ab12", "Priya")
        assertTrue(store().clear())
        assertTrue(store().all().isEmpty())
    }

    @Test fun `the list shows every blocked key, named when known, by name`() {
        val rows = BlockedNames.rows(setOf("ab12", "cd34", "ef56"), mapOf("ab12" to "Priya", "cd34" to "Jo", "zz99" to "Not blocked"))
        assertEquals(listOf("cd34" to "Jo", "ab12" to "Priya", "ef56" to "Someone you blocked"), rows)
    }
}
