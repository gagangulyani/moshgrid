package com.bitchat.android.services

import android.content.Context
import android.os.Build
import com.bitchat.android.identity.SecureIdentityStateManager
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

// Synthetic ids only (AGENTS.md privacy rules).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P], manifest = Config.NONE)
class DeleteStoreTest {
    private val saved = DeleteBookRecord(
        outgoing = listOf(DeleteRecord("d1", "t1", "c1", 1_000L, 2_000L, 3, "waiting")),
        early = listOf(EarlyDeleteRecord("t2", "c2", 1_500L)),
    )

    // Golden vector: these stored names must never change (phones that update must read what they saved).
    private val golden = """{"outgoing":[{"delete_id":"d1","target_id":"t1","conversation":"c1","created_at":1000,""" +
        """"expires_at":2000,"sends":3,"state":"waiting"}],"early":[{"target_id":"t2","conversation":"c2","at":1500}]}"""

    private fun store(): Pair<SecureDeleteStore, SecureIdentityStateManager> {
        val prefs = RuntimeEnvironment.getApplication()
            .getSharedPreferences("deletes-test-${UUID.randomUUID()}", Context.MODE_PRIVATE)
        val secure = SecureIdentityStateManager(prefs, testOnly = true)
        return SecureDeleteStore { secure } to secure
    }

    @Test fun `stored names match the golden vector`() {
        assertEquals(golden, Gson().toJson(saved))
    }

    @Test fun `golden vector loads`() {
        val (s, secure) = store()
        secure.storeSecureValue(SecureDeleteStore.KEY, golden)
        assertEquals(saved, s.load())
    }

    @Test fun `damaged data loads as empty`() {
        val (s, secure) = store()
        secure.storeSecureValue(SecureDeleteStore.KEY, "{not json")
        assertTrue(s.load().outgoing.isNullOrEmpty())
    }

    @Test fun `clear and an empty save leave nothing on disk`() {
        val (s, secure) = store()
        s.save(saved)
        assertTrue(s.clear())
        assertEquals(null, secure.getSecureValue(SecureDeleteStore.KEY))
        s.save(saved); s.save(DeleteBookRecord(emptyList(), emptyList()))
        assertEquals(null, secure.getSecureValue(SecureDeleteStore.KEY))
    }
}
