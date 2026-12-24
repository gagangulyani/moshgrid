package com.bitchat.android.mosh

/**
 * 1.8 (W5.2) "Delete chat" took a chat's row off Chats until it had a message again. 1.9 (Ruling R1) has no Delete
 * chat for people and shows every chat again; the saved keys stay untouched so a later version can still read them.
 * Keys are saved in the encrypted list preferences (wiped by panic and Erase everything).
 */
object HiddenChats {
    fun personKey(noiseKeyHex: String): String = "p:" + noiseKeyHex.lowercase()
    fun groupKey(groupId: String): String = "g:" + groupId.lowercase()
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
