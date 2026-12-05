package com.bitchat.android.mosh

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * 1.7.9 crashed on every open once a group had been saved. Release builds (R8) rename the saved classes' fields
 * to letters and strip their lists' element types, so Gson read the saved groups back as maps; reading them
 * threw during start-up, the group store stayed unset, and Chats crashed reading it. Debug builds never did.
 * Synthetic keys and names only (AGENTS.md privacy rules).
 */
@RunWith(RobolectricTestRunner::class)
class GroupStartupTest {
    private fun key(c: Char) = c.toString().repeat(64)
    private val a = key('a')
    private val b = key('b')

    private fun prefs() = RuntimeEnvironment.getApplication().getSharedPreferences("groups-test", Context.MODE_PRIVATE)
        .also { it.edit().clear().commit() }

    /** What a release build up to 1.7.10 wrote: every field under its letter, in declaration order. */
    private val savedByRelease = """
        {"a":[{"a":{"a":"g-1","b":"Camp crew","c":"$a","d":100,
                    "e":[{"a":"$a","b":"${key('1')}","c":"Ana"},{"a":"$b","b":"","c":"Priya"}]},
               "b":["${key('c')}"],"c":false,
               "d":[{"a":"m-1","b":"$a","c":0,"d":"main stage at 4?","e":1,"f":2,
                     "g":{"$b":{"a":"READ","b":3,"c":true}},"h":false},
                    {"a":"m-2","b":"$b","c":0,"d":"ok","e":4,"f":5,"g":{},"h":true}],
               "e":true}],
         "b":[{"a":"peer-1","b":{"a":"g-9","b":"m-9","c":0,"d":"wait for me","e":6}}]}
    """.trimIndent()

    private val whole: GroupSnapshot get() {
        val ana = GroupMember(a, key('1'), "Ana"); val priya = GroupMember(b, "", "Priya")
        val roster = GroupRoster("g-1", "Camp crew", a, 100, listOf(ana, priya))
        val m1 = StoredGroupMessage("m-1", a, GroupMessage.TEXT, "main stage at 4?", 1, 2, status = mapOf(b to MemberStatus(GroupDelivery.READ, 3, true)))
        val m2 = StoredGroupMessage("m-2", b, GroupMessage.TEXT, "ok", 4, 5, seen = true)
        return GroupSnapshot(
            listOf(Group(roster, left = setOf(key('c')), messages = listOf(m1, m2), muted = true)),
            listOf("peer-1" to GroupMessage("g-9", "m-9", GroupMessage.TEXT, "wait for me", 6)),
        )
    }

    @Test fun the_group_store_is_usable_before_start_up_sets_it_up() {
        // What Chats reads first. Before 1.7.11 this was an unset lateinit and threw.
        assertTrue(MoshGroups.store.groups.value.isEmpty())
    }

    @Test fun groups_saved_by_a_release_build_up_to_1_7_10_are_read_in_full() {
        assertEquals(whole, GroupSnapshotCodec.decode(savedByRelease))
    }

    @Test fun what_is_saved_now_reads_back_the_same_and_uses_fixed_names() {
        val json = GroupSnapshotCodec.encode(whole)
        assertEquals(whole, GroupSnapshotCodec.decode(json))
        // Names that don't depend on how a build renames fields.
        listOf("\"groups\"", "\"roster\"", "\"groupId\"", "\"members\"", "\"messages\"", "\"status\"", "\"state\":\"READ\"", "\"orphans\"")
            .forEach { assertTrue(it, json.contains(it)) }
    }

    @Test fun a_damaged_file_keeps_what_is_whole_and_drops_the_rest() {
        val json = """
            {"groups":[
              {"roster":{"groupId":"g-1","name":"Camp crew","creatorKeyHex":"$a","updatedAtMs":100,
                 "members":[{"noiseKeyHex":"$a","nostrPubHex":"","name":"Ana"},{"name":"no key"},7,null]},
               "left":[null,3,"$b"],
               "messages":[
                 {"id":"m-1","fromKeyHex":"$a","kind":0,"text":"main stage at 4?","sentAtMs":1,"receivedAtMs":2},
                 {"id":"m-2","fromKeyHex":"$a","kind":0,"sentAtMs":1,"receivedAtMs":2},
                 {"id":"m-3","fromKeyHex":"$a","kind":"zero","text":"x"},
                 {"id":"m-4","fromKeyHex":"$a","kind":0,"text":"ok","sentAtMs":1,"receivedAtMs":9,
                  "status":{"$b":{"atMs":5},"${key('c')}":{"state":"NOPE"},"${key('d')}":{"state":"SENT","atMs":7}}},
                 "text", null]},
              {"roster":{"groupId":"g-2"}},
              {"roster":"g-3"},
              {"messages":[]},
              [], null, 4
            ],
             "orphans":[{"first":"p","second":{"groupId":"g-9","messageId":"x","kind":0,"sentAtMs":1}}, {"first":1}, null]}
        """.trimIndent()

        val s = GroupSnapshotCodec.decode(json)!!

        assertEquals(listOf("g-1"), s.groups.map { it.id })
        val g = s.groups.single()
        assertEquals(listOf("Ana"), g.roster.members.map { it.name })
        assertEquals(setOf(b), g.left)
        assertEquals(listOf("m-1", "m-4"), g.messages.map { it.id })
        assertEquals(mapOf(key('d') to MemberStatus(GroupDelivery.SENT, 7)), g.messages.last().status)
        assertTrue(s.orphans.isEmpty())
        // What the app does next with it: nothing left to throw later.
        assertEquals(1, g.unread)
        assertEquals(9L, g.lastAtMs)
    }

    @Test fun what_is_not_a_saved_groups_file_reads_as_nothing_and_never_throws() {
        listOf(null, "", "   ", "{not json", "[]", "7", "\"text\"", "null").forEach { assertNull(it, GroupSnapshotCodec.decode(it)) }
        assertEquals(GroupSnapshot(), GroupSnapshotCodec.decode("{}"))
        assertEquals(GroupSnapshot(), GroupSnapshotCodec.decode("""{"a":7,"b":{"x":1}}"""))
    }

    // ---- on the phone: old saved groups are read once, then kept in the new form ----

    @Test fun a_store_starts_from_groups_saved_by_an_older_release_and_moves_them_to_the_new_form() {
        val p = prefs()
        p.edit().putString(MoshGroups.PrefsGroups.OLD_KEY, savedByRelease).commit()

        val store = GroupStore(myKeyHex = { a }, persistence = MoshGroups.PrefsGroups(p))
        assertEquals(whole.groups, store.groups.value)
        // Nothing is rewritten just by opening.
        assertNotNull(p.getString(MoshGroups.PrefsGroups.OLD_KEY, null))

        store.setMuted("g-1", false)
        assertNull(p.getString(MoshGroups.PrefsGroups.OLD_KEY, null))
        val again = GroupStore(myKeyHex = { a }, persistence = MoshGroups.PrefsGroups(p))
        assertEquals(listOf("g-1"), again.groups.value.map { it.id })
        assertFalse(again.groups.value.single().muted)
        assertEquals(2, again.groups.value.single().messages.size)
    }

    @Test fun old_saved_groups_that_cannot_be_read_are_left_alone_not_overwritten() {
        for (unreadable in listOf("{not json", """{"zz":[{"q":{"groupId":"g-1","name":"Camp crew"}}],"yy":[]}""")) {
            val p = prefs()
            p.edit().putString(MoshGroups.PrefsGroups.OLD_KEY, unreadable).commit()
            val saved = MoshGroups.PrefsGroups(p)
            val store = GroupStore(myKeyHex = { a }, persistence = saved)
            assertTrue(store.groups.value.isEmpty())
            saved.save(whole)
            assertEquals(unreadable, p.getString(MoshGroups.PrefsGroups.OLD_KEY, null))
            assertEquals(whole, GroupSnapshotCodec.decode(p.getString(MoshGroups.PrefsGroups.KEY, null)))
        }
    }

    @Test fun an_empty_old_file_is_just_no_groups() {
        val p = prefs()
        p.edit().putString(MoshGroups.PrefsGroups.OLD_KEY, """{"a":[],"b":[]}""").commit()
        val saved = MoshGroups.PrefsGroups(p)
        assertEquals(GroupSnapshot(), saved.load())
        saved.save(whole)
        assertNull(p.getString(MoshGroups.PrefsGroups.OLD_KEY, null))
    }

    @Test fun a_panic_wipe_leaves_nothing_of_the_groups() {
        val p = prefs()
        p.edit().putString(MoshGroups.PrefsGroups.OLD_KEY, "{not json").commit()
        val saved = MoshGroups.PrefsGroups(p)
        saved.load(); saved.save(whole)
        saved.wipe()
        assertNull(p.getString(MoshGroups.PrefsGroups.OLD_KEY, null))
        assertNull(p.getString(MoshGroups.PrefsGroups.KEY, null))
    }
}
