package com.bitchat.android.mosh

/**
 * Is the user looking at this chat right now? Only while MoshGrid is on screen: a chat left open
 * when the phone was locked or another app opened is not "being read" (before 1.7.1 its messages
 * counted as read, so Chats showed no unread number for them).
 */
object ChatFocus {
    fun isViewing(selected: String?, conversationID: String, appOnScreen: Boolean = appOnScreen()): Boolean =
        appOnScreen && selected != null && selected == conversationID

    private fun appOnScreen(): Boolean = runCatching {
        androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.currentState
            .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
    }.getOrDefault(true)
}
