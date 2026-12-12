package com.bitchat.android.mosh

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where one of my group messages is, for one member. Order matters: later states replace earlier ones. */
enum class GroupDelivery { WAITING, SENT, DELIVERED, READ }

data class MemberStatus(val state: GroupDelivery, val atMs: Long, val sentOverInternet: Boolean = false)

data class StoredGroupMessage(
    val id: String,
    val fromKeyHex: String,
    val kind: Int,
    val text: String,
    val sentAtMs: Long,
    val receivedAtMs: Long,
    /** For my own messages: one entry per member it was for. Empty for messages from others. */
    val status: Map<String, MemberStatus> = emptyMap(),
    /** For messages from others: true once I have seen them (and a read receipt was due). */
    val seen: Boolean = false,
)

data class Group(
    val roster: GroupRoster,
    /** Members who said they left. They get nothing more from us. */
    val left: Set<String> = emptySet(),
    /** True after I left, or after the creator took me out. The chat stays, read-only. */
    val closed: Boolean = false,
    val messages: List<StoredGroupMessage> = emptyList(),
    /** No notifications for this group's messages (Help still rings: it is separate). */
    val muted: Boolean = false,
) {
    val id: String get() = roster.groupId
    val unread: Int get() = messages.count { !it.seen && it.kind == GroupMessage.TEXT && it.status.isEmpty() }
    // Hidden delete records (1.8) don't count: an early delete must not move the group up the list.
    val lastAtMs: Long get() = messages.lastOrNull { it.kind != GroupMessage.DELETE }?.receivedAtMs ?: roster.updatedAtMs
}

/** Everything the store keeps, as written to disk. */
data class GroupSnapshot(val groups: List<Group> = emptyList(), val orphans: List<Pair<String, GroupMessage>> = emptyList())

interface GroupPersistence {
    fun load(): GroupSnapshot?
    fun save(s: GroupSnapshot)
}

/** What was deleted on this phone, by key, with a time (kept apart: the saved group's shape must not change). */
interface GoneStore {
    fun load(): Map<String, Long>
    fun save(g: Map<String, Long>)
}

/**
 * Groups and their messages. Rules (see docs/MOSH_GROUPS.md):
 * - A roster is accepted only from its creator, only if the creator is a QR-verified friend, only if
 *   I am in it, and only if it is newer than the one I have. A group's creator never changes.
 * - Messages and receipts are accepted only from current members, and only for groups I am in.
 * - A message for a group I do not know yet waits (up to [MAX_ORPHANS]) until its roster arrives.
 */
class GroupStore(
    private val myKeyHex: () -> String?,
    private val persistence: GroupPersistence? = null,
    private val goneStore: GoneStore? = null,
) {
    /** Messages and groups deleted on this phone: the relay sends the last two days again at every start. */
    private val gone = LinkedHashMap(goneStore?.load().orEmpty())
    private val _groups = MutableStateFlow<List<Group>>(emptyList())
    val groups: StateFlow<List<Group>> = _groups.asStateFlow()
    private val orphans = ArrayList<Pair<String, GroupMessage>>()

    init {
        persistence?.load()?.let { snap -> _groups.value = snap.groups; orphans += snap.orphans }
    }

    fun group(id: String): Group? = _groups.value.firstOrNull { it.id == id }

    /** Members I send to: everyone but me and anyone who left. Empty once the group is closed. */
    @Synchronized
    fun recipients(groupId: String): List<GroupMember> {
        val g = group(groupId) ?: return emptyList()
        if (g.closed) return emptyList()
        val me = myKeyHex()
        return g.roster.members.filter { it.noiseKeyHex != me && it.noiseKeyHex !in g.left }
    }

    @Synchronized
    fun create(groupId: String, name: String, me: GroupMember, others: List<GroupMember>, nowMs: Long): GroupRoster {
        val roster = GroupRoster(groupId, name.trim(), me.noiseKeyHex, nowMs, listOf(me) + others.distinctBy { it.noiseKeyHex })
        MoshCodec.encode(roster) // throws on an invalid roster (too many members, bad name)
        put(Group(roster))
        return roster
    }

    /** New roster from the creator (me): rename, add or remove people. Null if I am not the creator. */
    @Synchronized
    fun edit(groupId: String, name: String, members: List<GroupMember>, nowMs: Long): GroupRoster? {
        val g = group(groupId) ?: return null
        if (g.roster.creatorKeyHex != myKeyHex() || g.closed) return null
        val roster = g.roster.copy(name = name.trim(), members = members.distinctBy { it.noiseKeyHex },
            updatedAtMs = maxOf(nowMs, g.roster.updatedAtMs + 1))
        MoshCodec.encode(roster)
        put(g.copy(roster = roster, left = g.left.filter { k -> roster.members.any { it.noiseKeyHex == k } }.toSet()))
        return roster
    }

    @Synchronized
    fun applyRoster(fromKeyHex: String, fromIsFriend: Boolean, r: GroupRoster): Boolean {
        val me = myKeyHex() ?: return false
        if (!fromIsFriend || fromKeyHex != r.creatorKeyHex) return false
        val old = group(r.groupId)
        if (old != null && (old.roster.creatorKeyHex != r.creatorKeyHex || r.updatedAtMs <= old.roster.updatedAtMs)) return false
        val inIt = r.members.any { it.noiseKeyHex == me }
        if (old == null && !inIt) return false
        // I deleted this group: only a list its creator made after that brings it back.
        if (old == null && (gone[r.groupId] ?: Long.MIN_VALUE) >= r.updatedAtMs) return false
        val base = old ?: Group(r)
        // Removed and then added back by the creator: open again. Left on purpose: stay closed. "Left" is my key in
        // `left` (1.7), or, for groups left on 1.6, a closed group whose saved roster still lists me (a removal
        // always takes me out of the roster). Not a new field: the saved shape must not change (check_persisted_names.py).
        val leftByMe = me in base.left || (base.closed && base.roster.members.any { it.noiseKeyHex == me })
        val closed = if (!inIt) true else base.closed && leftByMe
        put(base.copy(roster = r, closed = closed,
            left = base.left.filter { k -> r.members.any { it.noiseKeyHex == k } }.toSet()))
        // Messages that arrived before the roster.
        val waiting = orphans.filter { it.second.groupId == r.groupId }
        orphans.removeAll(waiting.toSet())
        waiting.forEach { (from, m) -> applyMessage(from, m, m.sentAtMs) }
        save()
        return true
    }

    /** Returns true for a new message (send a delivered receipt), false for a repeat or a refusal. */
    @Synchronized
    fun applyMessage(fromKeyHex: String, m: GroupMessage, nowMs: Long): Boolean {
        val g = group(m.groupId)
        if (messageKey(m.groupId, fromKeyHex, m.messageId) in gone) return true // deleted here: ack it, never show it again
        if (g == null) {
            if (m.groupId in gone) return false
            if (orphans.none { it.first == fromKeyHex && it.second.messageId == m.messageId }) {
                orphans += fromKeyHex to m
                while (orphans.size > MAX_ORPHANS) orphans.removeAt(0)
                save()
            }
            return false
        }
        if (g.closed || fromKeyHex == myKeyHex() || g.roster.members.none { it.noiseKeyHex == fromKeyHex }) return false
        if (g.messages.any { it.id == m.messageId && it.fromKeyHex == fromKeyHex }) return true // repeat: ack again
        if (m.kind == GroupMessage.DELETE) return applyDelete(g, fromKeyHex, m, nowMs)
        // Its sender deleted it before it got here (the delete is kept): drop it, but ack it.
        if (m.kind == GroupMessage.TEXT && g.messages.any { it.kind == GroupMessage.DELETE && it.fromKeyHex == fromKeyHex && it.text == m.messageId }) return true
        val stored = StoredGroupMessage(m.messageId, fromKeyHex, m.kind, m.text, m.sentAtMs, nowMs,
            seen = m.kind == GroupMessage.LEFT)
        val left = if (m.kind == GroupMessage.LEFT) g.left + fromKeyHex else g.left
        put(g.copy(left = left, messages = trim(g.messages + stored)))
        return true
    }

    /**
     * 1.8 delete for everyone (docs/MOSH_DELETE.md): [m].text is the id of a message its sender wrote. That
     * message keeps its place with no text ([GroupMessage.DELETED]). The delete itself is kept, hidden, so a
     * repeat is acked and a late copy of the message (or one that hadn't come yet) is dropped.
     */
    private fun applyDelete(g: Group, fromKeyHex: String, m: GroupMessage, nowMs: Long): Boolean {
        val target = g.messages.firstOrNull { it.id == m.text && it.fromKeyHex == fromKeyHex }
        // Someone else's message with that id, or not a text: refused.
        if (target == null && g.messages.any { it.id == m.text && it.kind != GroupMessage.DELETE }) return false
        if (target != null && target.kind != GroupMessage.TEXT && target.kind != GroupMessage.DELETED) return false
        val record = StoredGroupMessage(m.messageId, fromKeyHex, GroupMessage.DELETE, m.text, m.sentAtMs,
            target?.receivedAtMs ?: nowMs, seen = true)
        val kept = g.messages.map { if (it === target) it.copy(kind = GroupMessage.DELETED, text = "") else it }
        put(g.copy(messages = trim(kept + record)))
        return true
    }

    /** My text message [targetId] deleted for everyone: kept with no text, and a delete for each member. Null if not mine/sendable. */
    @Synchronized
    fun deleteForEveryone(groupId: String, targetId: String, deleteId: String, nowMs: Long): GroupMessage? {
        val g = group(groupId) ?: return null
        val me = myKeyHex() ?: return null
        val target = g.messages.firstOrNull { it.id == targetId && it.fromKeyHex == me && it.kind == GroupMessage.TEXT } ?: return null
        val to = recipients(groupId)
        if (g.closed || to.isEmpty()) return null
        val m = GroupMessage(groupId, deleteId, GroupMessage.DELETE, targetId, nowMs)
        MoshCodec.encode(m)
        val status = to.associate { it.noiseKeyHex to MemberStatus(GroupDelivery.WAITING, nowMs) }
        val record = StoredGroupMessage(deleteId, me, GroupMessage.DELETE, targetId, nowMs, target.receivedAtMs, status, seen = true)
        val kept = g.messages.map { if (it === target) it.copy(kind = GroupMessage.DELETED, text = "") else it }
        put(g.copy(messages = trim(kept + record)))
        return m
    }

    /** For my deleted message [targetId]: how many members acked its delete, of how many it went to. Null if none. */
    fun deleteProgress(groupId: String, targetId: String): Pair<Int, Int>? {
        val g = group(groupId) ?: return null
        val me = myKeyHex() ?: return null
        val record = g.messages.firstOrNull { it.kind == GroupMessage.DELETE && it.fromKeyHex == me && it.text == targetId } ?: return null
        val live = record.status.filterKeys { it !in g.left }
        return live.values.count { it.state >= GroupDelivery.DELIVERED } to live.size
    }

    /** Adds my message with every recipient waiting. Null if I can't send to this group. */
    @Synchronized
    fun addOutgoing(groupId: String, messageId: String, kind: Int, text: String, nowMs: Long): GroupMessage? {
        val g = group(groupId) ?: return null
        val me = myKeyHex() ?: return null
        val to = recipients(groupId)
        if (g.closed || to.isEmpty()) return null
        val m = GroupMessage(groupId, messageId, kind, text, nowMs)
        MoshCodec.encode(m)
        val status = to.associate { it.noiseKeyHex to MemberStatus(GroupDelivery.WAITING, nowMs) }
        put(g.copy(messages = trim(g.messages + StoredGroupMessage(messageId, me, kind, text, nowMs, nowMs, status, seen = true), sort = false)))
        return m
    }

    @Synchronized
    fun markSent(groupId: String, messageId: String, memberKey: String, nowMs: Long, overInternet: Boolean) =
        upgrade(groupId, messageId, memberKey) { old ->
            if (old.state >= GroupDelivery.SENT) old.copy(sentOverInternet = old.sentOverInternet || overInternet)
            else MemberStatus(GroupDelivery.SENT, nowMs, old.sentOverInternet || overInternet)
        }

    @Synchronized
    fun applyReceipt(fromKeyHex: String, r: GroupReceipt): Boolean {
        val g = group(r.groupId) ?: return false
        if (g.roster.members.none { it.noiseKeyHex == fromKeyHex }) return false
        val target = if (r.read) GroupDelivery.READ else GroupDelivery.DELIVERED
        return upgrade(r.groupId, r.messageId, fromKeyHex) { old ->
            if (old.state >= target) old else MemberStatus(target, r.atMs, old.sentOverInternet)
        }
    }

    /** Marks a group's messages seen; returns the ones that need a read receipt (author key to message id). */
    @Synchronized
    fun markSeen(groupId: String): List<Pair<String, String>> {
        val g = group(groupId) ?: return emptyList()
        val due = g.messages.filter { !it.seen && it.status.isEmpty() && it.fromKeyHex != myKeyHex() }
        if (due.isEmpty()) return emptyList()
        put(g.copy(messages = g.messages.map { if (it in due) it.copy(seen = true) else it }))
        return due.map { it.fromKeyHex to it.id }
    }

    /** I leave: the chat stays but nothing more is sent or accepted. Returns the goodbye to send first. */
    @Synchronized
    fun leave(groupId: String, messageId: String, nowMs: Long): Pair<GroupMessage, List<GroupMember>>? {
        val g = group(groupId) ?: return null
        val to = recipients(groupId)
        put(g.copy(closed = true, left = g.left + (myKeyHex() ?: "")))
        return GroupMessage(groupId, messageId, GroupMessage.LEFT, "", nowMs) to to
    }

    /** Tests only: put a group as it was saved by an older version. */
    @androidx.annotation.VisibleForTesting
    @Synchronized internal fun replaceForTest(g: Group) = put(g)

    @Synchronized
    fun setMuted(groupId: String, muted: Boolean) { group(groupId)?.let { put(it.copy(muted = muted)) } }

    /** Deletes this group's messages on this phone only. My undelivered ones stop retrying too. */
    @Synchronized
    fun clearMessages(groupId: String) {
        group(groupId)?.let { g -> forget(g.messages.map { messageKey(g.id, it.fromKeyHex, it.id) to g.roster.updatedAtMs }); put(g.copy(messages = emptyList())) }
    }

    private fun messageKey(groupId: String, from: String, id: String) = "$groupId|$from|$id"

    private fun forget(keys: List<Pair<String, Long>>) {
        keys.forEach { (k, at) -> gone.remove(k); gone[k] = at }
        while (gone.size > MAX_GONE) gone.remove(gone.keys.first())
        goneStore?.save(LinkedHashMap(gone))
    }

    /** 1.6: "Delete for me" on one group message (this phone only). */
    @Synchronized
    fun deleteMessage(groupId: String, fromKeyHex: String, messageId: String) {
        forget(listOf(messageKey(groupId, fromKeyHex, messageId) to 0L))
        group(groupId)?.let { g -> put(g.copy(messages = g.messages.filterNot { it.id == messageId && it.fromKeyHex == fromKeyHex })) }
    }

    @Synchronized
    fun delete(groupId: String) {
        group(groupId)?.let { g -> forget(g.messages.map { messageKey(g.id, it.fromKeyHex, it.id) to 0L } + (g.id to g.roster.updatedAtMs)) }
        _groups.value = _groups.value.filterNot { it.id == groupId }
        save()
    }

    @Synchronized
    fun wipe() {
        _groups.value = emptyList(); orphans.clear(); save()
        gone.clear(); goneStore?.save(emptyMap())
    }

    /**
     * My messages still not delivered to someone, newer than [sinceMs], or older ones I tapped Try again on
     * ([retried]: group id, message id): (group, message, member).
     */
    @Synchronized
    fun undelivered(sinceMs: Long, retried: (String, String) -> Boolean = { _, _ -> false }): List<Triple<Group, StoredGroupMessage, GroupMember>> {
        val me = myKeyHex() ?: return emptyList()
        return _groups.value.filter { !it.closed }.flatMap { g ->
            // A message I deleted for everyone isn't sent again (its delete is).
            g.messages.filter { it.fromKeyHex == me && (it.sentAtMs >= sinceMs || retried(g.id, it.id)) && it.kind != GroupMessage.DELETED }.flatMap { m ->
                m.status.filter { it.value.state < GroupDelivery.DELIVERED && it.key !in g.left }.mapNotNull { (k, _) ->
                    g.roster.members.firstOrNull { it.noiseKeyHex == k }?.let { Triple(g, m, it) }
                }
            }
        }
    }

    private fun upgrade(groupId: String, messageId: String, memberKey: String, f: (MemberStatus) -> MemberStatus): Boolean {
        val g = group(groupId) ?: return false
        val me = myKeyHex()
        val m = g.messages.firstOrNull { it.id == messageId && it.fromKeyHex == me } ?: return false
        val old = m.status[memberKey] ?: return false
        val new = f(old)
        if (new == old) return false
        put(g.copy(messages = g.messages.map { if (it === m) it.copy(status = it.status + (memberKey to new)) else it }))
        return true
    }

    /**
     * The last [MAX_MESSAGES] shown messages, plus the hidden delete records: those whose message is kept
     * ride along; early ones (no message here) don't count against the 500 and are capped per member
     * ([MAX_EARLY_DELETES_PER_MEMBER], newest kept), so a member can't push the chat's history out.
     */
    private fun trim(all: List<StoredGroupMessage>, sort: Boolean = true): List<StoredGroupMessage> {
        val ordered = if (sort) all.sortedBy { it.receivedAtMs } else all
        val shown = ordered.filter { it.kind != GroupMessage.DELETE }.takeLast(MAX_MESSAGES)
        val keptIds = shown.mapTo(HashSet()) { it.fromKeyHex to it.id }
        val (attached, early) = ordered.filter { it.kind == GroupMessage.DELETE }.partition { (it.fromKeyHex to it.text) in keptIds }
        val keep = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<StoredGroupMessage, Boolean>())
        keep += shown; keep += attached
        early.groupBy { it.fromKeyHex }.values.forEach { keep += it.takeLast(MAX_EARLY_DELETES_PER_MEMBER) }
        return ordered.filter { it in keep }
    }

    private fun put(g: Group) {
        _groups.value = (_groups.value.filterNot { it.id == g.id } + g).sortedByDescending { it.lastAtMs }
        save()
    }

    private fun save() { persistence?.save(GroupSnapshot(_groups.value, orphans.toList())) }

    companion object {
        const val MAX_MESSAGES = 500
        const val MAX_ORPHANS = 50
        const val MAX_GONE = 2_000
        const val MAX_EARLY_DELETES_PER_MEMBER = 50
    }
}

/** WhatsApp-style tick for one of my messages, from every member's state. */
fun overallDelivery(status: Map<String, MemberStatus>): GroupDelivery = when {
    status.isEmpty() -> GroupDelivery.WAITING
    status.values.all { it.state == GroupDelivery.READ } -> GroupDelivery.READ
    status.values.all { it.state >= GroupDelivery.DELIVERED } -> GroupDelivery.DELIVERED
    status.values.any { it.state >= GroupDelivery.SENT } -> GroupDelivery.SENT
    else -> GroupDelivery.WAITING
}
