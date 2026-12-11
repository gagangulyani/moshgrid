package com.bitchat.android.mosh

/**
 * A group chat's unsent text (1.8, W5.4) lives with the 1:1 drafts (encrypted ConversationListPreferences, wiped by
 * panic and Erase everything) under its own key, so it survives leaving the chat and restarts like a 1:1 draft.
 * The prefix keeps it apart from people's ids: a bare 16-hex group id would look like a mesh peer id.
 */
object GroupDraft {
    fun key(groupId: String): String = "group:${groupId.lowercase()}"
}
