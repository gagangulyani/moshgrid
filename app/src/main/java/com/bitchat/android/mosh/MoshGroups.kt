package com.bitchat.android.mosh

import android.content.Context
import android.content.SharedPreferences
import com.bitchat.android.noise.NoisePeerIdentity
import com.bitchat.android.services.ContactIdentityResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Groups on the phone: sending (one locked copy per member, Bluetooth first, internet once),
 * receiving, receipts and retries. Rules live in [GroupStore]; the wire format in docs/MOSH_GROUPS.md.
 */
object MoshGroups {
    /** Undelivered messages are retried over Bluetooth for this long. */
    private const val RETRY_FOR_MS = GROUP_RETRY_FOR_MS

    /** My group messages I tapped "Try again" on ("groupId/messageId" to when): retried for another 12 h. In memory. */
    private val retriedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** When [m] was sent, or I last tapped Try again on it (the start of its retries, for the status line). */
    fun triedFrom(groupId: String, m: StoredGroupMessage): Long = maxOf(m.sentAtMs, retriedAt["$groupId/${m.id}"] ?: 0L)

    /** "Not sent · Tap to try again" on my group message: same id, to every member who hasn't it, retried 12 h more. */
    fun tryAgain(groupId: String, messageId: String) {
        if (!isInitialised) return
        val now = System.currentTimeMillis()
        retriedAt["$groupId/$messageId"] = now
        val g = store.group(groupId) ?: return
        store.undelivered(Long.MAX_VALUE) { gid, id -> gid == groupId && id == messageId }.forEach { (_, m, member) ->
            if (g.roster.creatorKeyHex == myKeyHex()) send(g.roster, member)
            deliver(g, GroupMessage(g.id, m.id, m.kind, m.text, m.sentAtMs), member, allowInternet = true)
        }
    }

    @Volatile private var app: Context? = null
    @Volatile private var myNostrHex: String? = null
    @Volatile private var groupPrefs: PrefsGroups? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Sends a payload to one member: (payload, peerID, member, internet allowed) -> (mesh accepted, internet accepted). */
    @Volatile internal var transport: ((MoshPayload, String, GroupMember, Boolean) -> Pair<Boolean, Boolean>)? = null

    /**
     * Never unset (1.7.11): an empty store, in memory only, until [init] replaces it. Before, a failure anywhere in
     * start-up before [init] left this lateinit unset, and Chats crashed on every open from then on.
     */
    @Volatile var store: GroupStore = GroupStore(myKeyHex = { null })
        private set

    /** The group whose chat is on screen: its messages are read as they arrive. */
    private val _open = MutableStateFlow<String?>(null)
    val open: StateFlow<String?> = _open.asStateFlow()

    val isInitialised: Boolean get() = app != null

    fun init(context: Context, securePrefs: SharedPreferences) {
        if (app != null) return
        // The store first, then "initialised": a failure in between can't leave groups half set up.
        val saved = PrefsGroups(securePrefs)
        store = GroupStore(myKeyHex = { myKeyHex() }, persistence = saved, goneStore = PrefsGone(securePrefs))
        groupPrefs = saved
        app = context.applicationContext
        MoshInbox.groupMember = { peer -> memberByPeer(peer) != null }
        // Never fatal (1.7.11): a failure here is off the main thread, where nothing else would catch it.
        scope.launch {
            runCatching { myNostrHex = com.bitchat.android.nostr.NostrIdentityBridge.getCurrentNostrIdentity(context.applicationContext)?.publicKeyHex }
                .onFailure { MoshMonitor.failed("groups_identity_failed", it) }
        }
    }

    private class PrefsGone(private val prefs: SharedPreferences) : GoneStore {
        override fun load(): Map<String, Long> = runCatching { prefs.getString("groups_gone", null) }.getOrNull().orEmpty().lines().mapNotNull { l ->
            l.substringAfterLast(' ', "").toLongOrNull()?.let { l.substringBeforeLast(' ') to it }
        }.toMap()
        override fun save(g: Map<String, Long>) = prefs.edit().putString("groups_gone", g.entries.joinToString("\n") { it.key + " " + it.value }).apply()
    }

    /**
     * Saved groups in [prefs] (1.7.11): written by [GroupSnapshotCodec] under [KEY]. Groups saved by 1.7.10 or older
     * ([OLD_KEY]) are read once and kept until the first save in the new form has gone in; if they can't be read at
     * all they are left alone, never overwritten. Reading never throws: a saved file must not stop MoshGrid opening.
     */
    internal class PrefsGroups(private val prefs: SharedPreferences) : GroupPersistence {
        @Volatile private var keepOld = false

        override fun load(): GroupSnapshot? = runCatching {
            prefs.getString(KEY, null)?.let { saved -> GroupSnapshotCodec.decode(saved)?.let { return@runCatching it } }
            val old = prefs.getString(OLD_KEY, null) ?: return@runCatching null
            GroupSnapshotCodec.decode(old).also {
                // Not read, or something is there and nothing came out of it: keep it, in case a later version can.
                if (it == null || (it.groups.isEmpty() && it.orphans.isEmpty() && old.length > EMPTY_MAX)) {
                    keepOld = true; MoshMonitor.failed("groups_load_failed")
                }
            }
        }.onFailure { keepOld = true; MoshMonitor.failed("groups_load_failed", it) }.getOrNull()

        override fun save(s: GroupSnapshot) {
            val e = prefs.edit().putString(KEY, GroupSnapshotCodec.encode(s))
            if (!keepOld) e.remove(OLD_KEY)
            e.apply()
        }

        /** Panic wipe: nothing of the groups stays, readable or not. */
        fun wipe() { keepOld = false; prefs.edit().remove(KEY).remove(OLD_KEY).commit() }

        companion object {
            const val KEY = "groups_v2"
            const val OLD_KEY = "groups_v1"
            /** Longer than an empty saved file ({"a":[],"b":[]}, or with the full names). */
            const val EMPTY_MAX = 32
        }
    }

    fun myKeyHex(): String? = com.bitchat.android.services.VerificationService.myNoiseKeyHex()

    private fun peerOf(m: GroupMember): String? = ContactIdentityResolver.bytesFromHex(m.noiseKeyHex)?.let { NoisePeerIdentity.derivePeerID(it) }

    /** A member of any of my open groups, by mesh peer ID. */
    fun memberByPeer(peerID: String): GroupMember? = if (!isInitialised) null else
        store.groups.value.filter { !it.closed }.flatMap { it.roster.members }.firstOrNull { peerOf(it) == peerID }

    /** True when [peerID] is a member of my open group [groupId] (1.6: group rings). */
    fun isMember(groupId: String, peerID: String): Boolean = isInitialised &&
        store.groups.value.firstOrNull { it.id == groupId && !it.closed }?.let { g ->
            g.roster.members.any { peerOf(it) == peerID } && peerID !in g.left.mapNotNull { k -> ContactIdentityResolver.bytesFromHex(k)?.let { NoisePeerIdentity.derivePeerID(it) } }
        } == true

    /** How many phones a group ring would reach: everyone in [groupId] but me and those who left (board RingGroup). */
    fun otherMembers(groupId: String): Int {
        if (!isInitialised) return 0
        val g = store.groups.value.firstOrNull { it.id == groupId && !it.closed } ?: return 0
        val me = myKeyHex()
        return g.roster.members.count { it.noiseKeyHex != me && it.noiseKeyHex !in g.left }
    }

    /** Sends [p] to every member of [groupId] but me and those who left. Returns the peer IDs it went out to. */
    fun sendToMembers(groupId: String, p: MoshPayload): List<String> {
        if (!isInitialised) return emptyList()
        val g = store.groups.value.firstOrNull { it.id == groupId && !it.closed } ?: return emptyList()
        val me = myKeyHex()
        return g.roster.members.filter { it.noiseKeyHex != me && it.noiseKeyHex !in g.left }.mapNotNull { m ->
            val (mesh, net) = send(p, m)
            if (mesh || net) peerOf(m) else null
        }
    }

    /** Sends [p] to one member of any of my groups (a reply to a group ring from someone who isn't my friend). */
    fun sendToPeer(peerID: String, p: MoshPayload): Boolean = memberByPeer(peerID)?.let { m -> send(p, m).let { it.first || it.second } } == true

    /**
     * Noise key of a group member who wrote to us over Nostr, as their group's creator told us. Only inside the group the
     * payload is for, and never for someone who is my friend: I know a friend's own internet key, so a list that gives
     * them another one could be a member posing as them.
     */
    fun noiseKeyForNostr(senderPubkey: String, p: MoshPayload): ByteArray? {
        if (!isInitialised) return null
        val hex = ContactIdentityResolver.nostrPubkeyHex(senderPubkey) ?: return null
        val gid = when (p) { is GroupRoster -> p.groupId; is GroupMessage -> p.groupId; is GroupReceipt -> p.groupId; is Ring -> p.groupId; else -> null }
        val g = gid?.let { store.group(it) }?.takeIf { !it.closed } ?: return null
        val m = g.roster.members.firstOrNull { it.nostrPubHex == hex } ?: return null
        if (MoshRuntime.friends.friends().any { it.noiseKeyHex == m.noiseKeyHex }) return null
        return ContactIdentityResolver.bytesFromHex(m.noiseKeyHex)
    }

    private fun meAsMember(name: String): GroupMember? {
        val key = myKeyHex() ?: return null
        return GroupMember(key, myNostrHex ?: "", name.take(32))
    }

    /** One of my friends as a group member, with the Nostr key we got when we added each other. */
    fun memberFromFriend(f: Friend): GroupMember {
        val npub = runCatching {
            com.bitchat.android.favorites.FavoritesPersistenceService.shared
                .getFavoriteStatus(ContactIdentityResolver.bytesFromHex(f.noiseKeyHex) ?: ByteArray(0))?.peerNostrPublicKey
        }.getOrNull()
        return GroupMember(f.noiseKeyHex, npub?.let { ContactIdentityResolver.nostrPubkeyHex(it) } ?: "", f.displayName.take(32))
    }

    /** Creates a group with me and [friends]; returns its id, or null if my identity is not ready. */
    fun create(name: String, myName: String, friends: List<Friend>): String? {
        val me = meAsMember(myName) ?: return null
        val roster = store.create(UUID.randomUUID().toString(), name, me, friends.map { memberFromFriend(it) }, System.currentTimeMillis())
        sendRoster(roster, roster.members)
        return roster.groupId
    }

    /** Creator only: rename and change members. Removed people get the new roster too, so their chat closes. */
    fun edit(groupId: String, name: String, keep: List<GroupMember>, add: List<Friend>): Boolean {
        val old = store.group(groupId)?.roster ?: return false
        val me = old.members.firstOrNull { it.noiseKeyHex == myKeyHex() } ?: return false
        val members = (listOf(me) + keep.filter { it.noiseKeyHex != me.noiseKeyHex } + add.map { memberFromFriend(it) }).distinctBy { it.noiseKeyHex }
        val roster = store.edit(groupId, name, members, System.currentTimeMillis()) ?: return false
        sendRoster(roster, (old.members + roster.members).distinctBy { it.noiseKeyHex })
        return true
    }

    fun sendText(groupId: String, text: String): Boolean {
        // Over the limit (a long draft plus a reply quote) would fail encoding: refuse instead of crashing.
        if (text.trim().toByteArray().size > MoshCodec.MAX_GROUP_TEXT_BYTES) return false
        val m = store.addOutgoing(groupId, UUID.randomUUID().toString(), GroupMessage.TEXT, text.trim(), System.currentTimeMillis()) ?: return false
        val g = store.group(groupId) ?: return false
        store.recipients(groupId).forEach { deliver(g, m, it, allowInternet = true) }
        return true
    }

    /**
     * 1.8 "Delete for everyone" on my text message (docs/MOSH_DELETE.md): it loses its text here, and a delete goes
     * to every member under its own id, retried like a message until each one's receipt. False if not possible.
     */
    fun deleteForEveryone(groupId: String, messageId: String): Boolean {
        val m = store.deleteForEveryone(groupId, messageId, UUID.randomUUID().toString(), System.currentTimeMillis()) ?: return false
        val g = store.group(groupId) ?: return false
        store.recipients(groupId).forEach { deliver(g, m, it, allowInternet = true) }
        return true
    }

    /** Clear chat: the group's messages go from this phone only, with its notification. Membership is unchanged. */
    fun clearChat(groupId: String) {
        store.clearMessages(groupId)
        app?.let { GroupNotifier.cancel(it, groupId) }
    }

    fun leave(groupId: String) {
        val (bye, to) = store.leave(groupId, UUID.randomUUID().toString(), System.currentTimeMillis()) ?: return
        to.forEach { send(bye, it) }
    }

    fun setOpen(groupId: String?) {
        _open.value = groupId
        if (groupId != null) { markSeen(groupId); app?.let { GroupNotifier.cancel(it, groupId) } }
    }

    private fun markSeen(groupId: String) {
        val g = store.group(groupId) ?: return
        store.markSeen(groupId).forEach { (author, id) ->
            g.roster.members.firstOrNull { it.noiseKeyHex == author }?.let { send(GroupReceipt(groupId, id, read = true, atMs = System.currentTimeMillis()), it) }
        }
    }

    /** Called for every group payload that passed [MoshInbox]. */
    fun onReceived(context: Context, fromPeerID: String, p: MoshPayload) {
        if (!isInitialised) return
        val fromKey = MoshRuntime.friends.friends().firstOrNull { it.peerID == fromPeerID }?.noiseKeyHex
            ?: memberByPeer(fromPeerID)?.noiseKeyHex ?: return
        val isFriend = MoshRuntime.friends.isFriend(fromPeerID)
        when (p) {
            is GroupRoster -> if (store.applyRoster(fromKey, isFriend, p)) {
                // A roster can unlock messages that came early: acknowledge those.
                store.group(p.groupId)?.messages?.filter { it.status.isEmpty() && it.fromKeyHex != myKeyHex() }?.forEach { m ->
                    p.members.firstOrNull { it.noiseKeyHex == m.fromKeyHex }?.let { send(GroupReceipt(p.groupId, m.id, false, System.currentTimeMillis()), it) }
                }
                if (_open.value == p.groupId) markSeen(p.groupId)
            }
            is GroupMessage -> {
                val wasNew = store.group(p.groupId)?.messages?.none { it.id == p.messageId && it.fromKeyHex == fromKey } ?: true
                if (store.applyMessage(fromKey, p, System.currentTimeMillis())) {
                    val sender = store.group(p.groupId)?.roster?.members?.firstOrNull { it.noiseKeyHex == fromKey } ?: return
                    send(GroupReceipt(p.groupId, p.messageId, read = false, atMs = System.currentTimeMillis()), sender)
                    val g = store.group(p.groupId) ?: return
                    // A text its sender already deleted (the delete came first) is acked but never shown.
                    val shown = g.messages.any { it.id == p.messageId && it.fromKeyHex == fromKey && it.kind == GroupMessage.TEXT }
                    if (_open.value == p.groupId) markSeen(p.groupId)
                    else if (wasNew && p.kind == GroupMessage.DELETE) GroupNotifier.refresh(context, g)
                    else if (wasNew && shown && !GroupMute.isMuted(context, g)) GroupNotifier.show(context, g, sender.name, p.text)
                }
            }
            is GroupReceipt -> store.applyReceipt(fromKey, p)
            else -> Unit
        }
    }

    private val rosterOnline = java.util.Collections.synchronizedSet(HashSet<String>())

    /** Every minute: retry undelivered messages over Bluetooth (the internet copy went once). */
    fun tick() {
        if (!isInitialised) return
        val since = System.currentTimeMillis() - RETRY_FOR_MS
        retriedAt.values.removeIf { it < since }
        val told = HashSet<String>()
        store.undelivered(since) { gid, id -> retriedAt.containsKey("$gid/$id") }.forEach { (g, m, member) ->
            // They may not have the group yet: the roster goes first (they ignore repeats).
            // Over the internet once per member and version: a copy per message per minute would fill the relay and push
            // out real messages. Over Bluetooth once a minute is enough.
            if (g.roster.creatorKeyHex == myKeyHex() && told.add(g.id + member.noiseKeyHex))
                send(g.roster, member, allowInternet = rosterOnline.add("${g.id}|${member.noiseKeyHex}|${g.roster.updatedAtMs}"))
            deliver(g, GroupMessage(g.id, m.id, m.kind, m.text, m.sentAtMs), member, allowInternet = m.status[member.noiseKeyHex]?.sentOverInternet != true)
        }
    }

    fun wipe() { retriedAt.clear(); if (isInitialised) { store.wipe(); groupPrefs?.wipe() } }

    private fun sendRoster(r: GroupRoster, to: List<GroupMember>) {
        val me = myKeyHex()
        to.filter { it.noiseKeyHex != me }.forEach { send(r, it) }
    }

    private fun deliver(g: Group, m: GroupMessage, member: GroupMember, allowInternet: Boolean) {
        val (mesh, net) = send(m, member, allowInternet)
        if (mesh || net) store.markSent(g.id, m.messageId, member.noiseKeyHex, System.currentTimeMillis(), overInternet = net)
    }

    private fun send(p: MoshPayload, to: GroupMember, allowInternet: Boolean = true): Pair<Boolean, Boolean> {
        val peer = peerOf(to) ?: return false to false
        val t = transport ?: return false to false
        return runCatching { t(p, peer, to, allowInternet) }.onFailure { MoshMonitor.failed("group_send_failed", it) }.getOrDefault(false to false)
    }
}
