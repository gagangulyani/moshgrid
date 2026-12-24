package com.bitchat.android.mosh

import com.bitchat.android.mosh.GroupInfoActions.Act
import org.junit.Assert.assertEquals
import org.junit.Test

/** Only the creator sends a roster (MoshPayloads GroupRoster), so only the creator renames and adds people. */
class GroupInfoActionsTest {
    @Test fun `the creator sees Rename and Add people`() {
        assertEquals(listOf(Act.RENAME, Act.ADD_PEOPLE, Act.MUTE), GroupInfoActions.of(creator = true, closed = false, members = 4))
    }

    @Test fun `a member doesn't`() {
        assertEquals(listOf(Act.MUTE), GroupInfoActions.of(creator = false, closed = false, members = 4))
    }

    @Test fun `a full group has no Add people, a closed one nothing to change`() {
        assertEquals(listOf(Act.RENAME, Act.MUTE), GroupInfoActions.of(creator = true, closed = false, members = MoshCodec.MAX_GROUP_MEMBERS))
        assertEquals(emptyList<Act>(), GroupInfoActions.of(creator = true, closed = true, members = 4))
    }
}
