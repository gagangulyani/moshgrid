package com.bitchat.android.mosh

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The person I just added (1.7.5): the app goes to Chats and shows them highlighted at the top, with
 * "Say hi", for [SHOW_MS] or until dismissed. A new friend has no chat yet, so the card is the highlight.
 */
object JustAdded {
    const val SHOW_MS = 120_000L

    data class Added(val noiseKeyHex: String, val name: String, val atMs: Long, val seq: Long)

    class Book {
        private var seq = 0L
        private var last: Added? = null

        @Synchronized fun mark(noiseKeyHex: String, name: String, atMs: Long): Added =
            Added(noiseKeyHex.lowercase(), name.trim().ifEmpty { "your new friend" }, atMs, ++seq).also { last = it }

        @Synchronized fun current(nowMs: Long): Added? = last?.takeIf { nowMs - it.atMs < SHOW_MS }

        @Synchronized fun dismiss() { last = null }
    }

    private val book = Book()
    private val _added = MutableStateFlow<Added?>(null)
    /** Changes each time I add someone; the shell switches to Chats on a new [Added.seq]. */
    val added: StateFlow<Added?> = _added

    fun mark(noiseKeyHex: String, name: String) { _added.value = book.mark(noiseKeyHex, name, System.currentTimeMillis()) }
    private var takenSeq = 0L
    /** The newest one, once: a screen that starts again must not jump to Chats for it. */
    @Synchronized fun take(): Added? = _added.value?.takeIf { it.seq > takenSeq }?.also { takenSeq = it.seq }
    fun current(): Added? = book.current(System.currentTimeMillis())
    fun dismiss() { book.dismiss(); _added.value = null }
}
