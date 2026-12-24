package com.bitchat.android.mosh

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

operator fun GeoBox.contains(p: Pair<Double, Double>): Boolean = p.first in south..north && p.second in west..east

val GeoBox.valid: Boolean get() = south < north && west < east && south >= -85.0 && north <= 85.0 && west >= -180.0 && east <= 180.0

/** Rough size in km (width at the middle latitude, height), for "about 12 × 9 km". */
fun GeoBox.sizeKm(): Pair<Double, Double> {
    val mid = (south + north) / 2 * PI / 180
    return (east - west) * 111.32 * cos(mid) to (north - south) * 110.57
}

/** How big an offline map is before it is saved. Street tiles stop at [MAX_ZOOM]; closer views reuse them. */
object OfflineMapMath {
    const val MIN_ZOOM = 0
    const val MAX_ZOOM = 14
    /** About a 90 km square at India's latitude: a whole city and its outskirts, tens of MB. */
    const val MAX_TILES = 1_500L
    /** OpenFreeMap's terms: at most 3,000 tiles and 50 MB per download. Tiles are capped above; bytes while saving. */
    const val MAX_BYTES = 50_000_000L

    fun tileCount(box: GeoBox, minZoom: Int = MIN_ZOOM, maxZoom: Int = MAX_ZOOM): Long =
        (minZoom..maxZoom).sumOf { z ->
            val (x1, y1) = tile(box.north, box.west, z)
            val (x2, y2) = tile(box.south, box.east, z)
            (x2 - x1 + 1).toLong() * (y2 - y1 + 1).toLong()
        }

    /** "84 MB" (board Maps): whole megabytes, at least 1. */
    fun sizeWords(bytes: Long): String = "${((bytes + 500_000) / 1_000_000).coerceAtLeast(1)} MB"

    /** A saved map's line on Offline maps: "84 MB · saved 2 December", "Saving, 40%", or where it stopped. */
    fun savedLine(bytes: Long, savedOn: String?, percent: Int?, downloading: Boolean): String = when {
        percent != null && downloading -> "Saving, $percent%"
        percent != null -> "Stopped at $percent%"
        savedOn != null -> "${sizeWords(bytes)} · saved $savedOn"
        else -> sizeWords(bytes)
    }

    fun fits(box: GeoBox): Boolean = box.valid && tileCount(box) <= MAX_TILES

    /** Slippy-map tile x, y holding a point at zoom [z]. */
    fun tile(lat: Double, lon: Double, z: Int): Pair<Int, Int> {
        val n = 1 shl z
        val r = lat * PI / 180
        val x = floor((lon + 180) / 360 * n).toInt().coerceIn(0, n - 1)
        val y = floor((1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * n).toInt().coerceIn(0, n - 1)
        return x to y
    }
}

/** Which street map Find draws (W7.2). Only finished saved maps count: a half-saved one draws mostly empty. */
object MapChoice {
    fun usable(maps: List<SavedMap>): List<SavedMap> = maps.filter { it.percent == null }

    /**
     * The street map loads online, or from any finished saved map: a saved map draws wherever the camera
     * goes, not only when a pin is inside it (with no GPS fix and nobody located, it never drew before).
     */
    fun streetMap(
        venueShown: Boolean,
        failed: Boolean,
        internet: Boolean,
        maps: List<SavedMap>,
        savedCoversView: Boolean = false,
        savedFailed: Boolean = false,
    ): Boolean = !venueShown && when {
        // The live map failed: a finished saved map that covers the people (or the view) is drawn instead,
        // unless loading it failed too.
        failed -> savedCoversView && !savedFailed && usable(maps).isNotEmpty()
        else -> internet || usable(maps).isNotEmpty()
    }

    /**
     * A finished saved map covers what Find shows: one of the [points] (me, friends, meeting point), or,
     * with nobody located, the saved map the view opens on ([openOn]).
     */
    fun coversView(points: List<Pair<Double, Double>>, openOn: GeoBox?, maps: List<SavedMap>): Boolean =
        if (points.isNotEmpty()) covers(points, maps) else openOn != null && usable(maps).any { it.box == openOn }

    /** True if a finished saved map covers one of the points. */
    fun covers(points: List<Pair<Double, Double>>, maps: List<SavedMap>): Boolean =
        usable(maps).any { m -> points.any { it in m.box } }

    /** Where the map opens with nobody located: the newest finished saved map (null: no such map, or pins to frame). */
    fun openOn(hasPins: Boolean, maps: List<SavedMap>): GeoBox? =
        if (hasPins) null else usable(maps).maxByOrNull { it.savedAtMs }?.box

    /** A download that reached 50 MB before finishing stops there (OpenFreeMap's terms). */
    fun overLimit(bytes: Long, complete: Boolean): Boolean = !complete && bytes >= OfflineMapMath.MAX_BYTES

    /** MapLibre's download error reason as a failure event ("offline_map_connection_error"), so reports say why. */
    fun errorEvent(reason: String): String {
        val r = reason.removePrefix("REASON_").lowercase()
        return "offline_map_" + (if (r in setOf("not_found", "server", "connection", "success")) r else "other") + "_error"
    }
}
