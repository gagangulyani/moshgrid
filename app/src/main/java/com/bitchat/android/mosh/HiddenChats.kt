package com.bitchat.android.mosh

/**
 * 1.8 (W5.2) "Delete chat": the chat's messages go (like "Clear chat") and its row leaves Chats until it has a
 * message again. Keys are saved in the encrypted list preferences (wiped by panic and Erase everything).
 */
object HiddenChats {
    fun personKey(noiseKeyHex: String): String = "p:" + noiseKeyHex.lowercase()
    fun groupKey(groupId: String): String = "g:" + groupId.lowercase()

    /**
     * On Chats: not deleted, or it has messages again; a search finds deleted chats too, to write to them again.
     * The key stays until Clear chat or adding them again (un-hiding as soon as messages show would race the
     * deletion: the chat list updates a moment after the delete).
     */
    fun shown(key: String, hasMessages: Boolean, hidden: Set<String>, searching: Boolean): Boolean =
        searching || hasMessages || key !in hidden
}

enum class ChatRemoval { CLEAR, DELETE }

/** The question before Clear chat / Delete chat: (title, body, button). Only this phone is touched. */
object ChatRemovalCopy {
    enum class Kind { PERSON, GROUP, LEFT_GROUP }

    private const val ONLY_HERE = "Messages are removed from this phone only."
    private const val COMES_BACK = "The chat comes back when there's a new message."

    fun of(action: ChatRemoval, name: String, kind: Kind): Triple<String, String, String> = when (action) {
        ChatRemoval.CLEAR -> Triple("Clear chat with $name?", ONLY_HERE, "Clear chat")
        ChatRemoval.DELETE -> Triple("Delete chat with $name?", when (kind) {
            Kind.PERSON -> "$ONLY_HERE $COMES_BACK"
            Kind.GROUP -> "$ONLY_HERE You stay in the group. $COMES_BACK"
            Kind.LEFT_GROUP -> "$ONLY_HERE You're already out of the group."
        }, "Delete chat")
    }
}
