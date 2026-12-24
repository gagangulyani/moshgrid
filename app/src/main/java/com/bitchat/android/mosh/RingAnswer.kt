package com.bitchat.android.mosh

/**
 * The ring page's answers (board InRing, R8). "Send where I am" shows only when the ringer is a mutual friend I haven't
 * paused: rings also come from group members who aren't friends ([RingBook.accepts]), and they must never get my place.
 * On tap it answers OK, then sends one fresh location to the ringer only, checked again at send time. On a locked
 * phone it asks to unlock first and sends only once unlocked.
 */
object RingAnswer {
    fun placeButton(isMutualFriend: Boolean, isPaused: Boolean): Boolean = isMutualFriend && !isPaused

    /**
     * One location to [ringer], if they are still a mutual friend ([mutualFriends], peer IDs) I haven't paused, and I have
     * a fix. True when it went.
     */
    fun sendWhereIAm(ringer: String, mutualFriends: Set<String>, paused: Set<String>, here: LocationUpdate?,
                     send: (LocationUpdate, String) -> Unit): Boolean {
        if (!placeButton(ringer in mutualFriends, ringer in paused) || here == null) return false
        send(here, ringer)
        return true
    }

    /** Runs [go] now, or, while [locked], only after [unlock] reports success. A cancelled unlock runs nothing. */
    fun whenUnlocked(locked: Boolean, unlock: ((Boolean) -> Unit) -> Unit, go: () -> Unit) {
        if (!locked) { go(); return }
        unlock { ok -> if (ok) go() }
    }
}
