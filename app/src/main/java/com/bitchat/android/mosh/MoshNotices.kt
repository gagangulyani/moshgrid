package com.bitchat.android.mosh

/** In-chat notices shown in MoshGrid's words (upstream's mention favorites, Nostr and mesh). */
object MoshNotices {
    /**
     * Someone added or removed me as a friend. [mutual]: I have them as a friend too. A phone that hasn't said its name
     * yet is "They". Null when they removed me: leaving someone can be a safety step, so MoshGrid doesn't announce it.
     */
    fun friendChange(name: String, added: Boolean, mutual: Boolean): String? = when {
        !added -> null
        mutual -> "${name.ifBlank { "They" }} added you back. You're friends now."
        else -> "${name.ifBlank { "They" }} added you. Add them back to be friends."
    }
}
