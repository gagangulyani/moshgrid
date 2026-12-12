package com.bitchat.android.mosh

/**
 * Which friends I told my name (1.8.1: it can be changed in You), and how new the name is that each friend sent me, so an
 * old note a relay repeats can't bring an old name back. Keys are Noise keys.
 *
 * Nothing says a name arrived, and a friend may update MoshGrid only days later, so each name goes out [SENDS] times, a day apart.
 */
class NameBook(private val store: Store, private val clock: () -> Long) {
    interface Store { fun read(key: String): String?; fun write(key: String, value: String?); fun clear() }

    private class Told(val times: Int, val atMs: Long, val name: String)
    private val triedAt = HashMap<String, Long>()

    // The name is last: it may hold any character.
    private fun toldTo(friend: String): Told? = store.read("told_$friend")?.split('|', limit = 3)?.takeIf { it.size == 3 }
        ?.let { Told(it[0].toIntOrNull() ?: return null, it[1].toLongOrNull() ?: return null, it[2]) }

    /** Friends who should hear [myName] now. */
    @Synchronized
    fun due(myName: String, friends: List<String>): List<String> {
        val now = clock()
        return friends.filter { k ->
            val told = toldTo(k)
            val wants = told == null || told.name != myName || (told.times < SENDS && now - told.atMs >= AGAIN_MS)
            wants && now - (triedAt[k] ?: Long.MIN_VALUE / 2) >= TRY_EVERY_MS
        }.onEach { triedAt[it] = now }
    }

    /** It left this phone. */
    @Synchronized
    fun told(friend: String, myName: String) {
        val times = toldTo(friend)?.takeIf { it.name == myName }?.times ?: 0
        store.write("told_$friend", "${times + 1}|${clock()}|$myName")
        triedAt -= friend
    }

    /** True when a name [friend] sent at [atMs] is newer than the last one taken from them. A clock a day ahead isn't believed. */
    @Synchronized
    fun isNewer(friend: String, atMs: Long): Boolean {
        if (atMs > clock() + CLOCK_AHEAD_MS || atMs <= (store.read("from_$friend")?.toLongOrNull() ?: 0L)) return false
        store.write("from_$friend", atMs.toString())
        return true
    }

    /** Removed: added again later, they hear the name that counts then. */
    @Synchronized fun forget(friend: String) { store.write("told_$friend", null) }

    @Synchronized fun wipe() { triedAt.clear(); store.clear() }

    companion object {
        const val TRY_EVERY_MS = 5 * 60_000L
        const val AGAIN_MS = 24 * 3_600_000L
        const val SENDS = 14
        const val CLOCK_AHEAD_MS = 24 * 3_600_000L
    }
}
