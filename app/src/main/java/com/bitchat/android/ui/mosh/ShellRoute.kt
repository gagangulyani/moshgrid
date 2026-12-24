package com.bitchat.android.ui.mosh

/** Pages opened from home (New, the bell, You), shown full screen with a back arrow. */
internal enum class Page { ME, FRIEND_CODE, REQUESTS, WHAT_SHARED, NETWORK, LOCATION, MAPS, PROBLEMS, PREFERENCES, ANNOUNCEMENTS, REPORT, ABOUT, LINKS, MET, BROADCAST, NOTICES, UPDATE, NEED_HELP, FIX, SOCIALS,
    // 1.9 Phase 5. NETWORK, FIX, PROBLEMS and PREFERENCES stay so a saved page restores (they open Phone check and Settings).
    PHONE_CHECK, BATTERY_STEPS, SETTINGS, BLOCKED, MAP_ADD, MAP_AREA }

/**
 * 1.9: Friends and Socials are no longer tabs. Every way in that opened them (a request notification, the bell,
 * set-up's "add a friend", the socials shortcut and links) lands on a page over Chats, so Back lands on Chats.
 */
internal object ShellRoute {
    enum class Entry { REQUESTS_NOTIFICATION, REQUESTS_NOTICE, ADD_FRIEND, SCAN_CODE, SOCIALS_SHORTCUT, SOCIALS_LINK }

    data class Route(val page: Page, val scan: Boolean = false, val tab: HomeTab = HomeTab.CHATS)

    fun of(entry: Entry): Route = when (entry) {
        Entry.REQUESTS_NOTIFICATION, Entry.REQUESTS_NOTICE -> Route(Page.REQUESTS)
        Entry.ADD_FRIEND -> Route(Page.FRIEND_CODE, scan = false)
        Entry.SCAN_CODE -> Route(Page.FRIEND_CODE, scan = true)
        Entry.SOCIALS_SHORTCUT, Entry.SOCIALS_LINK -> Route(Page.SOCIALS)
    }

    /** What a friend notification opens: someone waiting to be accepted opens Requests; "Jo added you" opens Jo's chat. */
    sealed interface NoteOpen { data object Requests : NoteOpen; data class Chat(val peerID: String) : NoteOpen }

    /** [newFriendPeerID]: the friend we just became friends with, null for a request still waiting. */
    fun ofInviteNote(newFriendPeerID: String?): NoteOpen = newFriendPeerID?.let { NoteOpen.Chat(it) } ?: NoteOpen.Requests

    /** Where Back from Swap socials goes after a card or link opens it again: kept while it is already [open]. */
    fun socialsBack(open: Page?, from: Page?): Page? = if (open == Page.SOCIALS) from else null

    /** The open tab is saved by name: one saved by 1.8 that no longer exists (Friends, Socials) restores as Chats. */
    fun tab(saved: String?): HomeTab = HomeTab.entries.firstOrNull { it.name == saved } ?: HomeTab.CHATS
}
