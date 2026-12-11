package com.bitchat.android.mosh

import com.bitchat.android.model.BitchatMessage
import com.bitchat.android.model.BitchatMessageType
import com.bitchat.android.services.DeleteOutbox

/**
 * 1.8 "delete for everyone" (docs/MOSH_DELETE.md). A deleted 1:1 message keeps its row (id, place, time)
 * with its text replaced by [MARK], on both phones; the bubble then says who deleted it.
 */
object DeletedMessage {
    /** Stored instead of the text. Starts with a NUL, which the message box can't type. */
    const val MARK = "\u0000moshgrid:deleted"

    fun isDeleted(m: BitchatMessage): Boolean = m.isPrivate && m.content == MARK

    /**
     * A friend's incoming 1:1 text, before it is stored: leading NULs are dropped, so their text can never
     * equal [MARK] and show as a fake "deleted" bubble. Groups don't need it (deleted = kind 3, not text).
     */
    fun cleanIncoming(text: String): String = text.trimStart('\u0000')

    fun text(mine: Boolean): String = if (mine) "You deleted this message" else "This message was deleted"

    /** My own 1:1 message: by my peer id (stable, from my identity key), never by nickname (a friend can use mine). */
    fun isMine(m: BitchatMessage, myPeerID: String): Boolean = m.senderPeerID == myPeerID

    /** Only my own text messages, in 1:1 chats, not already deleted. */
    fun canDeleteForEveryone(m: BitchatMessage, mine: Boolean): Boolean =
        mine && m.isPrivate && m.type == BitchatMessageType.Message && m.sender != "system" && !isDeleted(m)

    const val CONFIRM_TITLE = "Delete for everyone?"
    fun confirmBody(name: String): String = "Deletes it on $name's phone too, if their MoshGrid gets it. They may have seen it already."
    fun groupConfirmBody(group: String): String = "Deletes it for everyone in $group whose MoshGrid gets it. They may have seen it already."

    /** The line under my deleted bubble. */
    fun statusLine(state: DeleteOutbox.State?, name: String): String? = when (state) {
        DeleteOutbox.State.WAITING -> "Waiting for $name"
        DeleteOutbox.State.DONE -> "Deleted for $name"
        DeleteOutbox.State.GAVE_UP -> "Couldn't reach $name"
        null -> null
    }

    /** Same for a group: by how many of the members it was for have acked the delete. */
    fun groupStatusLine(acked: Int, total: Int): String? = when {
        total <= 0 -> null
        acked >= total -> "Deleted for everyone"
        else -> "Waiting for ${total - acked} of $total"
    }
}
