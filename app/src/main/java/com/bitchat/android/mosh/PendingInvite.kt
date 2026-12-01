package com.bitchat.android.mosh

/**
 * A short invite code that couldn't be looked up yet (no signal, or Internet off). It is kept (one,
 * the newest) for as long as short links live, and looked up again when MoshGrid's relay connects,
 * so a friend's invite isn't lost to a weak signal right after installing.
 */
class PendingInvite(private val store: Store, private val clock: () -> Long) {
    interface Store {
        fun read(): String?
        fun write(value: String?)
    }

    @Synchronized fun keep(code: String) = store.write("$code|${clock()}")

    /** The waiting code, or null (none, or older than a short link lives). */
    @Synchronized fun peek(): String? {
        val parts = store.read()?.split('|')?.takeIf { it.size == 2 } ?: return null
        val at = parts[1].toLongOrNull() ?: return null
        if (clock() - at > ShortLinks.LIFE_SEC * 1000) { store.write(null); return null }
        return parts[0].takeIf { it.isNotBlank() }
    }

    /** Erase everything. */
    @Synchronized fun clear() = store.write(null)

    /** The code was looked up (found or refused for good): forget it, unless a newer one replaced it. */
    @Synchronized fun done(code: String) {
        if (peek() == code) store.write(null)
    }
}

/** A key's first 12 hex digits, upper case in groups of four ("AB12 CD34 EF56"), to tell look-alike names apart. */
fun shortKey(hex: String): String = hex.take(12).uppercase().chunked(4).joinToString(" ")
