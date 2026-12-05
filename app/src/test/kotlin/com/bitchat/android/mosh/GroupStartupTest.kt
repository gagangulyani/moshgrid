package com.bitchat.android.mosh

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.7.9 crashed on every open: start-up stopped before groups were set up, and Chats then read the unset
 * group store. Synthetic keys and names only (AGENTS.md privacy rules).
 */
class GroupStartupTest {
    private fun key(c: Char) = c.toString().repeat(64)

    @Test fun the_group_store_is_usable_before_start_up_sets_it_up() {
        // What Chats reads first. Before 1.7.11 this was an unset lateinit and threw.
        assertTrue(MoshGroups.store.groups.value.isEmpty())
    }

    /** A saved file with parts missing, as Gson reads it: nulls where Kotlin says there can't be any. */
    @Test fun a_damaged_groups_file_keeps_what_is_whole_and_drops_the_rest() {
        val a = key('a'); val b = key('b')
        val json = """
            {"groups":[
              {"roster":{"groupId":"g-1","name":"Camp crew","creatorKeyHex":"$a","updatedAtMs":100,
                 "members":[{"noiseKeyHex":"$a","nostrPubHex":"","name":"Ana"},{"noiseKeyHex":"$b"}]},
               "messages":[
                 {"id":"m-1","fromKeyHex":"$a","kind":0,"text":"main stage at 4?","sentAtMs":1,"receivedAtMs":2},
                 {"id":"m-2","fromKeyHex":"$a","kind":0,"sentAtMs":1,"receivedAtMs":2},
                 {"id":"m-3","fromKeyHex":"$a","kind":0,"text":"ok","sentAtMs":1,"receivedAtMs":2,
                  "status":{"$b":{"atMs":5}}}
               ]},
              {"roster":{"groupId":"g-2"}},
              {"messages":[]}
            ],
             "orphans":[{"first":"p","second":{"groupId":"g-9","messageId":"x","kind":0,"sentAtMs":1}}]}
        """.trimIndent()
        val read = Gson().fromJson(json, GroupSnapshot::class.java)

        val s = MoshGroups.sanitise(read)!!

        assertEquals(listOf("g-1"), s.groups.map { it.id })
        val g = s.groups.single()
        assertEquals(listOf("Ana"), g.roster.members.map { it.name })
        assertEquals(listOf("m-1", "m-3"), g.messages.map { it.id })
        assertTrue(g.messages.all { it.status.isEmpty() })
        assertTrue(g.left.isEmpty())
        assertTrue(s.orphans.isEmpty())
        // What the app does next with it: no hidden nulls left to throw later.
        assertEquals(2, g.unread)
        assertEquals(2L, g.lastAtMs)
    }

    @Test fun no_saved_file_is_no_groups() {
        assertNull(MoshGroups.sanitise(null))
    }

    @Test fun a_whole_file_is_kept_as_it_was() {
        val me = GroupMember(key('a'), key('1'), "Ana")
        val roster = GroupRoster("g-1", "Camp crew", me.noiseKeyHex, 100, listOf(me))
        val msg = StoredGroupMessage("m-1", me.noiseKeyHex, GroupMessage.TEXT, "hi", 1, 2,
            status = mapOf(key('b') to MemberStatus(GroupDelivery.READ, 3)), seen = true)
        val snap = GroupSnapshot(listOf(Group(roster, left = setOf(key('c')), messages = listOf(msg), muted = true)))
        val gson = Gson()
        assertEquals(snap, MoshGroups.sanitise(gson.fromJson(gson.toJson(snap), GroupSnapshot::class.java)))
    }
}
