package com.bitchat.android.mosh

import com.bitchat.android.model.NoisePayloadType

/**
 * A friendship stuck one-way (their Accept or "added you back" note was lost, say with no signal) heals
 * itself: apps send locations, Alerts and meeting points only to mutual friends, so one of those from
 * someone I added proves they added me back. Only when it's provable: it came over a live Bluetooth or
 * Wi-Fi Aware session (the key is the session's), it is recent, and it was made after any "removed you"
 * from them. Group messages and rings never count (they can come from people who aren't my friends).
 */
class FriendHeal(private val store: Store, private val clock: () -> Long) {
    interface Store {
        fun removedAt(key: String): Long?
        fun setRemovedAt(key: String, atMs: Long)
        fun clear()
    }

    /** Erase everything. */
    fun wipe() = store.clear()

    fun onRemovedMe(noiseKeyHex: String, atMs: Long = clock()) = store.setRemovedAt(noiseKeyHex.lowercase(), atMs)

    fun shouldHeal(noiseKeyHex: String, status: FriendStatus, proven: Boolean, type: NoisePayloadType, madeAtMs: Long): Boolean {
        if (!proven || status != FriendStatus.WAITING_FOR_THEM || type !in HEALING) return false
        if (!RingBook.isFresh(madeAtMs, clock())) return false
        return isAfterRemoval(noiseKeyHex, madeAtMs)
    }

    /** False for a note made before this person last removed me (a late or replayed one). */
    fun isAfterRemoval(noiseKeyHex: String, madeAtMs: Long): Boolean =
        store.removedAt(noiseKeyHex.lowercase())?.let { madeAtMs > it } ?: true

    companion object {
        private val HEALING = setOf(NoisePayloadType.LOCATION, NoisePayloadType.HELP, NoisePayloadType.MEETING_POINT)

        /** A "[FAVORITED]"/"[UNFAVORITED]" note over the internet is about its signer only, whatever key it names. */
        fun trustedNpub(claimed: String?, signer: String?): String? = signer
    }
}
