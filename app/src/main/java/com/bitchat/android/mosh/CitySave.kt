package com.bitchat.android.mosh

import com.google.gson.JsonParser
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * "Save a city" and "Around me" (W7.3). A city is a square box around a bundled place (assets/world_cities.geojson,
 * Natural Earth, public domain), sized by population. OpenFreeMap's terms allow at most 3,000 tiles and 50 MB per
 * download, each started by the user, so a big city is split into parts saved one after the other: each part is
 * its own saved map and the user taps "Save part 2 of 3" when part 1 is done.
 */
object CitySave {
    /** Bytes per tile for "about N MB" (OpenFreeMap z0-14: London 58 KB, Delhi 29 KB, Bengaluru 72 KB a tile). */
    const val EST_BYTES_PER_TILE = 60_000L
    /** Estimated size of one part: 40 MB, leaving room under the 50 MB stop for denser places than the estimate. */
    const val PART_BYTES = 40_000_000L
    /** 666 tiles: under OpenFreeMap's 3,000 and this app's 1,500 per map. */
    val PART_TILES: Long = minOf(OfflineMapMath.MAX_TILES, PART_BYTES / EST_BYTES_PER_TILE)
    /** More parts than this is too many taps: the city shrinks instead. */
    const val MAX_PARTS = 6
    val AROUND_ME_KM = listOf(5, 10, 25)

    data class City(val name: String, val lat: Double, val lon: Double, val pop: Long)

    /** Half the city's width: 6 km for a town, up to 25 km (a 50 km square) for the biggest cities. */
    fun radiusKm(pop: Long): Double = (8.0 * sqrt(pop / 1e6)).coerceIn(6.0, 25.0)

    fun boxAround(lat: Double, lon: Double, km: Double): GeoBox {
        val dLat = km / 110.57
        val dLon = km / (111.32 * cos(lat * PI / 180).coerceAtLeast(0.01))
        return GeoBox((lat - dLat).coerceAtLeast(-85.0), (lon - dLon).coerceAtLeast(-180.0),
            (lat + dLat).coerceAtMost(85.0), (lon + dLon).coerceAtMost(180.0))
    }

    /** The city's box, made smaller until it fits in [MAX_PARTS] parts (far north, tiles are small). */
    fun cityArea(city: City): GeoBox {
        var km = radiusKm(city.pop)
        var box = boxAround(city.lat, city.lon, km)
        while (parts(box) == null && km > 2) { km *= 0.9; box = boxAround(city.lat, city.lon, km) }
        return box
    }

    /**
     * The fewest equal grid cells, each at most [PART_TILES] tiles, covering [area]; null if it needs more than
     * [MAX_PARTS] or the box is broken. The same area always splits the same way, so part 2 can be saved later.
     */
    fun parts(area: GeoBox): List<GeoBox>? {
        if (!area.valid) return null
        val (wKm, hKm) = area.sizeKm()
        for (n in 1..MAX_PARTS) {
            val layouts = (1..n).filter { n % it == 0 }.map { it to n / it }
                .sortedBy { (cols, rows) -> abs(ln((wKm / cols) / (hKm / rows))) }   // squarest cells first
            for ((cols, rows) in layouts) {
                val cells = grid(area, cols, rows)
                if (cells.all { OfflineMapMath.tileCount(it) <= PART_TILES }) return cells
            }
        }
        return null
    }

    /** Rows north to south, each west to east. */
    private fun grid(a: GeoBox, cols: Int, rows: Int): List<GeoBox> {
        fun lat(i: Int) = if (i == rows) a.south else a.north - (a.north - a.south) * i / rows
        fun lon(j: Int) = if (j == cols) a.east else a.west + (a.east - a.west) * j / cols
        return (0 until rows).flatMap { i -> (0 until cols).map { j -> GeoBox(lat(i + 1), lon(j), lat(i), lon(j + 1)) } }
    }

    fun estimateBytes(box: GeoBox): Long = OfflineMapMath.tileCount(box) * EST_BYTES_PER_TILE

    /** Saved map id to the part number to offer next ("Save part 2 of 3"), once that map is done and the part isn't saved. */
    fun nextParts(maps: List<SavedMap>): Map<Long, Int> {
        val have = maps.mapNotNull { m -> m.part?.let { it.area to it.index } }.toSet()
        return maps.mapNotNull { m ->
            val p = m.part ?: return@mapNotNull null
            val done = !m.downloading && (m.percent == null || m.atSizeLimit)
            val next = p.index + 1
            if (done && next <= p.of && (p.area to next) !in have) m.id to next else null
        }.toMap()
    }

    fun nearest(cities: List<City>, lat: Double, lon: Double, n: Int): List<City> {
        val k = cos(lat * PI / 180)
        return cities.sortedBy { c -> (c.lat - lat) * (c.lat - lat) + (c.lon - lon) * k * (c.lon - lon) * k }.take(n)
    }

    /** Cities with a word starting with [query], biggest first. */
    fun search(cities: List<City>, query: String): List<City> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return cities.filter { c ->
            val name = c.name.lowercase()
            name.startsWith(q) || name.split(' ', '-').any { it.startsWith(q) }
        }.sortedByDescending { it.pop }
    }

    /** The bundled list ({"cities":[{"n","lat","lon","pop"}...]}); broken entries are skipped. */
    fun parseCities(json: String): List<City> =
        JsonParser.parseString(json).asJsonObject.getAsJsonArray("cities").mapNotNull { e ->
            runCatching {
                val o = e.asJsonObject
                City(o.get("n").asString, o.get("lat").asDouble, o.get("lon").asDouble, o.get("pop").asLong)
            }.getOrNull()
        }
}
