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

// Synthetic ids and names only (AGENTS.md privacy rules).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P], manifest = Config.NONE)
class OutboxStoreTest {
    private val record = OutboxRecord("m1", "c1", "see you at the bar", "Jo", 1_000L, 2_000L, 1_500L, 2)

    // Golden vector: these stored names must never change (phones that update must read what they saved).
    private val golden = """[{"id":"m1","conversation":"c1","content":"see you at the bar","nickname":"Jo",""" +
        """"created_at":1000,"expires_at":2000,"first_sent_at":1500,"sends":2}]"""

    private fun store(): Pair<SecureOutboxStore, SecureIdentityStateManager> {
        val prefs = RuntimeEnvironment.getApplication()
            .getSharedPreferences("outbox-test-${UUID.randomUUID()}", Context.MODE_PRIVATE)
        val secure = SecureIdentityStateManager(prefs, testOnly = true)
        return SecureOutboxStore { secure } to secure
    }

    @Test fun `stored names match the golden vector`() {
        assertEquals(golden, Gson().toJson(listOf(record)))
    }

    @Test fun `golden vector loads`() {
        val (s, secure) = store()
        secure.storeSecureValue(SecureOutboxStore.KEY, golden)
        assertEquals(listOf(record), s.load())
    }

    @Test fun `save then load round-trips`() {
        val (s, _) = store()
        s.save(listOf(record, record.copy(id = "m2", firstSentAt = null, sends = 0)))
        assertEquals(listOf("m1", "m2"), s.load().map { it.id })
    }

    @Test fun `damaged data loads as empty`() {
        val (s, secure) = store()
        secure.storeSecureValue(SecureOutboxStore.KEY, "{not json")
        assertTrue(s.load().isEmpty())
    }

    @Test fun `clear and an empty save leave nothing on disk`() {
        val (s, secure) = store()
        s.save(listOf(record))
        assertTrue(s.clear())
        assertEquals(null, secure.getSecureValue(SecureOutboxStore.KEY))
        s.save(listOf(record)); s.save(emptyList())
        assertEquals(null, secure.getSecureValue(SecureOutboxStore.KEY))
    }
}
