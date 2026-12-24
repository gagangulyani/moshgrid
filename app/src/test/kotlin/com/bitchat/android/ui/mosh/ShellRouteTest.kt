package com.bitchat.android.ui.mosh

import org.junit.Assert.assertEquals
import org.junit.Test

/** 1.9: Friends and Socials are no longer tabs. Every way that opened them lands on a page over Chats. */
class ShellRouteTest {
    @Test fun `a friend request, from the phone notification or the bell, opens the Requests page`() {
        assertEquals(ShellRoute.Route(Page.REQUESTS), ShellRoute.of(ShellRoute.Entry.REQUESTS_NOTIFICATION))
        assertEquals(ShellRoute.Route(Page.REQUESTS), ShellRoute.of(ShellRoute.Entry.REQUESTS_NOTICE))
    }

    @Test fun `a request notification opens Requests, but "Jo added you" opens the new friend's chat`() {
        assertEquals(ShellRoute.NoteOpen.Requests, ShellRoute.ofInviteNote(newFriendPeerID = null))
        assertEquals(ShellRoute.NoteOpen.Chat("0011223344556677"), ShellRoute.ofInviteNote(newFriendPeerID = "0011223344556677"))
    }

    @Test fun `setup's add a friend opens the code page, on Scan when asked`() {
        assertEquals(ShellRoute.Route(Page.FRIEND_CODE, scan = false), ShellRoute.of(ShellRoute.Entry.ADD_FRIEND))
        assertEquals(ShellRoute.Route(Page.FRIEND_CODE, scan = true), ShellRoute.of(ShellRoute.Entry.SCAN_CODE))
    }

    @Test fun `the socials shortcut and a socials link open the Swap socials page`() {
        assertEquals(ShellRoute.Route(Page.SOCIALS), ShellRoute.of(ShellRoute.Entry.SOCIALS_SHORTCUT))
        assertEquals(ShellRoute.Route(Page.SOCIALS), ShellRoute.of(ShellRoute.Entry.SOCIALS_LINK))
    }

    @Test fun `every way in leaves Chats underneath, so Back lands there`() {
        ShellRoute.Entry.entries.forEach { assertEquals(HomeTab.CHATS, ShellRoute.of(it).tab) }
    }

    @Test fun `there are three tabs`() {
        assertEquals(listOf(HomeTab.CHATS, HomeTab.FIND, HomeTab.YOU), HomeTab.entries)
    }

    @Test fun `a tab saved by 1_8 that no longer exists restores as Chats`() {
        assertEquals(HomeTab.CHATS, ShellRoute.tab("FRIENDS"))
        assertEquals(HomeTab.CHATS, ShellRoute.tab("SOCIALS"))
        assertEquals(HomeTab.CHATS, ShellRoute.tab(null))
        assertEquals(HomeTab.FIND, ShellRoute.tab("FIND"))
        assertEquals(HomeTab.YOU, ShellRoute.tab("YOU"))
    }

    @Test fun `a socials card opening over Swap socials keeps Back going to where Swap socials came from`() {
        assertEquals(Page.FRIEND_CODE, ShellRoute.socialsBack(open = Page.SOCIALS, from = Page.FRIEND_CODE))
        // Opened from anywhere else, Back from Swap socials lands on Chats.
        assertEquals(null, ShellRoute.socialsBack(open = null, from = Page.FRIEND_CODE))
        assertEquals(null, ShellRoute.socialsBack(open = Page.REQUESTS, from = Page.FRIEND_CODE))
    }
}
