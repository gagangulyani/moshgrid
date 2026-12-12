package com.bitchat.android.mosh

/**
 * Which friends already know my name (1.8.1: the name can be changed in You), and how new the name is that each
 * friend sent me, so an old note a relay repeats can't bring an old name back. Keys are Noise keys.
 */
class NameBook(private val store: Store, private val clock: () -> Long) {
    interface Store { fun read(key: String): String?; fun write(key: String, value: String?); fun clear() }

    private val triedAt = HashMap<String, Long>()

    /** Friends who should hear [myName] now. Someone new got it with the invite or the code, so they only count as told. */
    @Synchronized
    fun due(myName: String, friends: List<String>): List<String> {
        val now = clock()
        return friends.filter { k ->
            val told = store.read("told_$k")
            if (told == null) { store.write("told_$k", myName); return@filter false }
            told != myName && now - (triedAt[k] ?: Long.MIN_VALUE / 2) >= TRY_EVERY_MS
        }.onEach { triedAt[it] = now }
    }

    @Synchronized fun told(friend: String, myName: String) { store.write("told_$friend", myName) }

    /** True when a name [friend] sent at [atMs] is newer than the last one taken from them. */
    @Synchronized
    fun isNewer(friend: String, atMs: Long): Boolean {
        val at = minOf(atMs, clock())
        if (at <= (store.read("from_$friend")?.toLongOrNull() ?: 0L)) return false
        store.write("from_$friend", at.toString())
        return true
    }

    /** Removed: added again later, they hear the name that counts then. */
    @Synchronized fun forget(friend: String) { store.write("told_$friend", null) }

    @Synchronized fun wipe() { triedAt.clear(); store.clear() }

    companion object { const val TRY_EVERY_MS = 5 * 60_000L }
}
