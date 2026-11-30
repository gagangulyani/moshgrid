package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Added back before their name arrived: the late name fills the blank, and nothing else changes.
class FriendNameFillTest {
    @Test fun blank_name_of_a_friend_is_filled() = assertEquals("Tablet", nameToFill(true, "", " Tablet "))

    @Test fun a_saved_name_is_never_replaced() = assertNull(nameToFill(true, "Asha", "Someone else"))

    @Test fun not_a_friend_is_left_to_the_request_flow() = assertNull(nameToFill(false, "", "Tablet"))

    @Test fun placeholder_or_blank_incoming_name_is_ignored() {
        assertNull(nameToFill(true, "", InviteBook.UNKNOWN_NAME))
        assertNull(nameToFill(true, "  ", "  "))
    }

    @Test fun long_names_are_cut_to_32() = assertEquals(32, nameToFill(true, "", "x".repeat(40))!!.length)
}
