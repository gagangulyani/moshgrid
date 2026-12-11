package com.bitchat.android.mosh

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Each saved street map is stored twice: the dark style the user sees in the list, and a hidden
 * light copy ([lightOf] = the dark map's region id) so Find can draw the light map with no signal.
 * Both styles use the same tiles, which the offline store keeps once, so the copy costs only the
 * light style's own file. Labels are hand-written JSON (not reflection) so R8 can't rename them.
 */
object SavedMapPairs {
    /** [latest]: saved with tiles under planet/latest (1.8, see [OpenFreeMapHttp]); older maps need saving again. */
    data class Label(val name: String, val at: Long, val lightOf: Long?, val latest: Boolean = true, val part: Part? = null)

    /** Part [index] of [of] of a city saved in several downloads (W7.3, [CitySave]); [area] is the whole city. */
    data class Part(val index: Int, val of: Int, val area: GeoBox)

    fun encode(name: String, at: Long, lightOf: Long? = null, part: Part? = null): ByteArray =
        JsonObject().apply {
            addProperty("name", name)
            addProperty("at", at)
            if (lightOf != null) addProperty("light_of", lightOf)
            addProperty("tiles", "latest")
            if (part != null) {
                addProperty("part", part.index)
                addProperty("parts", part.of)
                add("area", JsonArray().apply { listOf(part.area.south, part.area.west, part.area.north, part.area.east).forEach { add(it) } })
            }
        }.toString().toByteArray()

    private fun part(o: JsonObject): Part? = runCatching {
        val a = o.getAsJsonArray("area")?.takeIf { it.size() == 4 }?.map { it.asDouble } ?: return null
        val p = Part(o.get("part").asInt, o.get("parts").asInt, GeoBox(a[0], a[1], a[2], a[3]))
        p.takeIf { it.index in 1..it.of && it.area.valid }
    }.getOrNull()

    fun decode(bytes: ByteArray): Label? = runCatching {
        val o = JsonParser.parseString(String(bytes)).asJsonObject
        Label(
            name = o.get("name")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            at = o.get("at")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L,
            lightOf = o.get("light_of")?.takeIf { it.isJsonPrimitive }?.asLong,
            latest = o.get("tiles")?.takeIf { it.isJsonPrimitive }?.asString == "latest",
            part = part(o),
        )
    }.getOrNull()

    /** Light copies whose map is gone. [lightOf]: light region id to its map's id. */
    fun orphans(maps: Set<Long>, lightOf: Map<Long, Long>): Set<Long> = lightOf.filterValues { it !in maps }.keys

    /** True if a finished light copy ([boxes]: area to finished) covers the point. */
    fun lightCovers(boxes: List<Pair<GeoBox, Boolean>>, lat: Double, lon: Double): Boolean =
        boxes.any { (box, done) -> done && (lat to lon) in box }
}
