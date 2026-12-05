package com.bitchat.android.mosh

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.bitchat.android.mosh.SavedJson.array
import com.bitchat.android.mosh.SavedJson.bool
import com.bitchat.android.mosh.SavedJson.int
import com.bitchat.android.mosh.SavedJson.list
import com.bitchat.android.mosh.SavedJson.long
import com.bitchat.android.mosh.SavedJson.dict
import com.bitchat.android.mosh.SavedJson.obj
import com.bitchat.android.mosh.SavedJson.parse
import com.bitchat.android.mosh.SavedJson.pick
import com.bitchat.android.mosh.SavedJson.str

/**
 * How MoshGrid's own lists are written to the phone (1.7.11): field by field, under fixed names.
 *
 * Before, Gson wrote and read these classes by reflection. In release builds R8 renames their fields ("a", "b", ...)
 * and strips the element types of their lists, so a saved list came back as maps, not as the classes: reading saved
 * groups threw at start-up, and saved broadcasts came back empty. Debug builds and unit tests never showed it.
 *
 * Reading accepts the fixed name or the letter a release build up to 1.7.10 wrote (the fields in declaration
 * order), so what those builds saved is still read. Anything missing a required part is dropped; reading never throws.
 */
internal object SavedJson {
    fun parse(json: String?): JsonElement? = if (json.isNullOrBlank()) null else runCatching { JsonParser.parseString(json) }.getOrNull()

    fun JsonObject.pick(name: String, old: String): JsonElement? = (get(name) ?: get(old))?.takeUnless { it.isJsonNull }

    fun JsonElement?.obj(): JsonObject? = this?.takeIf { it.isJsonObject }?.asJsonObject
    fun JsonElement?.arr(): JsonArray? = this?.takeIf { it.isJsonArray }?.asJsonArray
    fun JsonElement?.str(): String? = this?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
    fun JsonElement?.long(): Long? = this?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.let { runCatching { it.asLong }.getOrNull() }
    fun JsonElement?.int(): Int? = long()?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
    fun JsonElement?.bool(): Boolean? = this?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean

    fun <T> JsonElement?.list(item: (JsonElement) -> T?): List<T> = arr()?.mapNotNull { e -> runCatching { item(e) }.getOrNull() } ?: emptyList()

    fun <T> JsonElement?.dict(value: (JsonElement) -> T?): Map<String, T> = obj()?.entrySet()
        ?.mapNotNull { (k, v) -> runCatching { value(v) }.getOrNull()?.let { k to it } }?.toMap() ?: emptyMap()

    fun array(items: Iterable<JsonElement>): JsonArray = JsonArray().apply { items.forEach { add(it) } }
}

/** Saved groups: [GroupSnapshot] to and from JSON. See [SavedJson]. */
internal object GroupSnapshotCodec {
    fun encode(s: GroupSnapshot): String = JsonObject().apply {
        add("groups", array(s.groups.map { group(it) }))
        add("orphans", array(s.orphans.map { (from, m) -> JsonObject().apply { addProperty("first", from); add("second", message(m)) } }))
    }.toString()

    /** Null when [json] isn't a saved-groups object at all; otherwise everything in it that is whole. */
    fun decode(json: String?): GroupSnapshot? {
        val o = parse(json).obj() ?: return null
        return runCatching {
            GroupSnapshot(
                groups = o.pick("groups", "a").list { group(it) }.distinctBy { it.id },
                orphans = o.pick("orphans", "b").list { e ->
                    val p = e.obj() ?: return@list null
                    val from = p.pick("first", "a").str() ?: return@list null
                    val m = message(p.pick("second", "b")) ?: return@list null
                    from to m
                },
            )
        }.getOrNull()
    }

    private fun group(g: Group) = JsonObject().apply {
        add("roster", JsonObject().apply {
            addProperty("groupId", g.roster.groupId); addProperty("name", g.roster.name)
            addProperty("creatorKeyHex", g.roster.creatorKeyHex); addProperty("updatedAtMs", g.roster.updatedAtMs)
            add("members", array(g.roster.members.map { m ->
                JsonObject().apply { addProperty("noiseKeyHex", m.noiseKeyHex); addProperty("nostrPubHex", m.nostrPubHex); addProperty("name", m.name) }
            }))
        })
        add("left", array(g.left.map { com.google.gson.JsonPrimitive(it) }))
        addProperty("closed", g.closed)
        add("messages", array(g.messages.map { m ->
            JsonObject().apply {
                addProperty("id", m.id); addProperty("fromKeyHex", m.fromKeyHex); addProperty("kind", m.kind); addProperty("text", m.text)
                addProperty("sentAtMs", m.sentAtMs); addProperty("receivedAtMs", m.receivedAtMs)
                add("status", JsonObject().apply {
                    m.status.forEach { (k, st) ->
                        add(k, JsonObject().apply { addProperty("state", st.state.name); addProperty("atMs", st.atMs); addProperty("sentOverInternet", st.sentOverInternet) })
                    }
                })
                addProperty("seen", m.seen)
            }
        }))
        addProperty("muted", g.muted)
    }

    private fun message(m: GroupMessage) = JsonObject().apply {
        addProperty("groupId", m.groupId); addProperty("messageId", m.messageId); addProperty("kind", m.kind)
        addProperty("text", m.text); addProperty("sentAtMs", m.sentAtMs)
    }

    private fun group(e: JsonElement): Group? {
        val o = e.obj() ?: return null
        val r = o.pick("roster", "a").obj() ?: return null
        val roster = GroupRoster(
            groupId = r.pick("groupId", "a").str()?.takeIf { it.isNotEmpty() } ?: return null,
            name = r.pick("name", "b").str() ?: return null,
            creatorKeyHex = r.pick("creatorKeyHex", "c").str() ?: return null,
            updatedAtMs = r.pick("updatedAtMs", "d").long() ?: 0L,
            members = r.pick("members", "e").list { me ->
                val m = me.obj() ?: return@list null
                GroupMember(m.pick("noiseKeyHex", "a").str() ?: return@list null, m.pick("nostrPubHex", "b").str().orEmpty(), m.pick("name", "c").str().orEmpty())
            },
        )
        return Group(
            roster = roster,
            left = o.pick("left", "b").list { it.str() }.toSet(),
            closed = o.pick("closed", "c").bool() ?: false,
            messages = o.pick("messages", "d").list { stored(it) },
            muted = o.pick("muted", "e").bool() ?: false,
        )
    }

    private fun stored(e: JsonElement): StoredGroupMessage? {
        val m = e.obj() ?: return null
        return StoredGroupMessage(
            id = m.pick("id", "a").str() ?: return null,
            fromKeyHex = m.pick("fromKeyHex", "b").str() ?: return null,
            kind = m.pick("kind", "c").int() ?: return null,
            text = m.pick("text", "d").str() ?: return null,
            sentAtMs = m.pick("sentAtMs", "e").long() ?: 0L,
            receivedAtMs = m.pick("receivedAtMs", "f").long() ?: 0L,
            status = m.pick("status", "g").dict { se ->
                val st = se.obj() ?: return@dict null
                val state = st.pick("state", "a")
                val delivery = state.str()?.let { n -> GroupDelivery.values().firstOrNull { it.name == n } }
                    ?: state.int()?.let { GroupDelivery.values().getOrNull(it) } ?: return@dict null
                MemberStatus(delivery, st.pick("atMs", "b").long() ?: 0L, st.pick("sentOverInternet", "c").bool() ?: false)
            },
            seen = m.pick("seen", "h").bool() ?: false,
        )
    }

    private fun message(e: JsonElement?): GroupMessage? {
        val m = e.obj() ?: return null
        return GroupMessage(
            groupId = m.pick("groupId", "a").str() ?: return null,
            messageId = m.pick("messageId", "b").str() ?: return null,
            kind = m.pick("kind", "c").int() ?: return null,
            text = m.pick("text", "d").str() ?: return null,
            sentAtMs = m.pick("sentAtMs", "e").long() ?: 0L,
        )
    }
}
