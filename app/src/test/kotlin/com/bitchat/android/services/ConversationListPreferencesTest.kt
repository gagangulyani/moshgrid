package com.bitchat.android.services

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.bitchat.android.identity.SecureIdentityStateManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class ConversationListPreferencesTest {
    private lateinit var context: Context
    private lateinit var preferencesName: String

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        preferencesName = "conversation-list-${UUID.randomUUID()}"
        ContactDirectory.initialize(context) { null }
    }

    @After
    fun tearDown() {
        ContactDirectory.initialize(context) { null }
    }

    @Test
    fun `pin mute and draft persist while conversation removal clears all three`() {
        val first = preferences()
        first.togglePinned("CONTACT_ALICE")
        first.toggleMuted("contact_alice")
        first.setDraft("contact_alice", "unfinished reply")

        val restored = preferences()
        assertTrue(restored.isPinned("contact_alice"))
        assertTrue(restored.isMuted("CONTACT_ALICE"))
        assertTrue(restored.draftFor("contact_alice") == "unfinished reply")

        restored.removeConversation("contact_alice")
        val afterDelete = preferences()
        assertFalse(afterDelete.isPinned("contact_alice"))
        assertFalse(afterDelete.isMuted("contact_alice"))
        assertNull(afterDelete.draftFor("contact_alice"))
    }

    @Test
    fun `draft persistence is globally bounded and panic clear is durable`() {
        val preferences = preferences()
        repeat(60) { index ->
            preferences.setDraft("peer-$index", "x".repeat(3_000))
        }

        assertTrue(preferences.drafts.value.size <= 50)
        assertTrue(preferences.drafts.value.values.sumOf(String::length) <= 128_000)
        assertNull(preferences.draftFor("peer-0"))
        assertTrue(preferences.draftFor("peer-59")?.isNotEmpty() == true)

        preferences.togglePinned("peer-59")
        preferences.toggleMuted("peer-59")
        preferences.clearAll()

        val afterPanic = preferences()
        assertTrue(afterPanic.pinned.value.isEmpty())
        assertTrue(afterPanic.muted.value.isEmpty())
        assertTrue(afterPanic.drafts.value.isEmpty())
    }

    @Test
    fun `identity canonicalization preserves pin mute and draft state`() {
        val peerID = "1122334455667788"
        val contactID = "contact_alice"
        val beforeIdentityResolution = preferences(canonicalize = { it })
        beforeIdentityResolution.togglePinned(peerID)
        beforeIdentityResolution.toggleMuted(peerID)
        beforeIdentityResolution.setDraft(peerID, "unfinished reply")

        val afterIdentityResolution = preferences(
            canonicalize = { value ->
                if (value.equals(peerID, ignoreCase = true)) contactID else value
            }
        )
        afterIdentityResolution.canonicalizeAliases()

        assertEquals(setOf(contactID), afterIdentityResolution.pinned.value)
        assertEquals(setOf(contactID), afterIdentityResolution.muted.value)
        assertEquals(
            mapOf(contactID to "unfinished reply"),
            afterIdentityResolution.drafts.value
        )
    }

    @Test
    fun `deleted chats stay hidden across restarts and panic clear forgets them`() {
        val first = preferences()
        first.hideChat("p:AB12")
        first.hideChat("g:group-1")
        first.showChat("g:group-1")

        val restored = preferences()
        assertEquals(setOf("p:ab12"), restored.hidden.value)

        restored.clearAll()
        assertTrue(restored.hidden.value.isEmpty())
        assertTrue(preferences().hidden.value.isEmpty())
    }

    @Test
    fun `mute for 8 hours lasts until its end, across restarts`() {
        val now = System.currentTimeMillis()
        val until = now + ConversationListPreferences.MUTE_8H_MS
        preferences().muteUntil("contact_alice", until)

        val restored = preferences()
        assertTrue(restored.isMuted("contact_alice", now))
        assertTrue(restored.isMuted("CONTACT_ALICE", until - 1))
        assertFalse(restored.isMuted("contact_alice", until))
        assertEquals(until, restored.mutedUntil("contact_alice", now))
        assertNull(restored.mutedUntil("contact_alice", until))
        // Not in the "always" set: the old 1.7 key keeps meaning "always".
        assertTrue(restored.muted.value.isEmpty())
    }

    @Test
    fun `always and timed replace each other, unmute clears both`() {
        val now = 1_000_000L
        val p = preferences()
        p.muteUntil("contact_alice", now + 60_000)
        p.muteAlways("contact_alice")
        assertEquals(Long.MAX_VALUE, p.mutedUntil("contact_alice", now + 120_000))
        assertTrue(p.mutedUntilMap.value.isEmpty())

        p.muteUntil("contact_alice", now + 60_000)
        assertTrue(p.muted.value.isEmpty())
        assertEquals(now + 60_000, p.mutedUntil("contact_alice", now))

        p.unmute("contact_alice")
        assertFalse(p.isMuted("contact_alice", now))
        assertFalse(preferences().isMuted("contact_alice", now))
    }

    @Test
    fun `toggle on a timed mute unmutes`() {
        val now = System.currentTimeMillis()
        val p = preferences()
        p.muteUntil("contact_alice", now + 3_600_000)
        p.toggleMuted("contact_alice")
        assertFalse(p.isMuted("contact_alice"))
    }

    @Test
    fun `timed mutes are cleared by chat removal and panic clear`() {
        val now = System.currentTimeMillis()
        val p = preferences()
        p.muteUntil("contact_alice", now + 3_600_000)
        p.muteUntil("contact_bob", now + 3_600_000)
        p.removeConversation("contact_alice")
        assertFalse(preferences().isMuted("contact_alice"))
        assertTrue(preferences().isMuted("contact_bob"))

        p.clearAll()
        assertTrue(p.mutedUntilMap.value.isEmpty())
        assertFalse(preferences().isMuted("contact_bob"))
    }

    @Test
    fun `ended timed mutes are dropped when loading`() {
        preferences().muteUntil("contact_alice", 5L)
        assertTrue(preferences().mutedUntilMap.value.isEmpty())
    }

    @Test
    fun `a group's draft survives leaving the chat and a restart, apart from people's drafts`() {
        val key = com.bitchat.android.mosh.GroupDraft.key("Group-1A")
        // Never taken for a person's id (a 16-hex group id would look like a mesh peer id).
        assertEquals(key, ContactDirectory.canonicalConversationId(key))
        preferences().setDraft(key, "see you at the bar")
        preferences().setDraft("contact_alice", "for alice")

        val restored = preferences()
        assertEquals("see you at the bar", restored.draftFor(com.bitchat.android.mosh.GroupDraft.key("group-1a")))
        assertEquals("for alice", restored.draftFor("contact_alice"))

        restored.setDraft(key, "")
        assertNull(preferences().draftFor(key))
    }

    private fun preferences(
        canonicalize: (String) -> String = ContactDirectory::canonicalConversationId
    ): ConversationListPreferences {
        val sharedPreferences =
            context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
        return ConversationListPreferences(
            stateManager = SecureIdentityStateManager(sharedPreferences, testOnly = true),
            testOnly = true,
            canonicalize = canonicalize
        )
    }
}
