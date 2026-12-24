package com.bitchat.android.mosh

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Initial great-circle bearing from A to B, 0..360, 0 = north. */
fun bearingDeg(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double): Double {
    val p1 = Math.toRadians(fromLat); val p2 = Math.toRadians(toLat)
    val dl = Math.toRadians(toLon - fromLon)
    val y = sin(dl) * cos(p2)
    val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
    return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
}

sealed interface Guidance {
    /** [rough]: GPS error is as big as the distance, so the direction may be off; shown dimmed, not hidden. */
    data class Arrow(val bearingDeg: Double, val distanceM: Double, val rough: Boolean = false) : Guidance
    object CloseLookAround : Guidance
}

/**
 * Within [CLOSE_LOOK_AROUND_M] and inside GPS error an arrow would spin, so say "close, look around". Further
 * away a rough arrow stays: in a crowd both fixes are often 30 m off, and hiding the arrow for anyone within
 * 60 m took the direction away exactly when walking to a friend (two phones nearby share most of the error).
 */
fun guidance(me: LocationUpdate, target: LocationUpdate): Guidance {
    val d = distanceM(me.lat, me.lon, target.lat, target.lon)
    val insideError = me.accuracyM + target.accuracyM >= d
    if (insideError && d <= CLOSE_LOOK_AROUND_M) return Guidance.CloseLookAround
    return Guidance.Arrow(bearingDeg(me.lat, me.lon, target.lat, target.lon), d, rough = insideError)
}

const val CLOSE_LOOK_AROUND_M = 20.0
const val SAME_PLACE_M = 5.0

/** Both phones in one spot (user, 1.7.7): say so, instead of "0 m" or an arrow that spins. */
fun samePlace(me: LocationUpdate, them: LocationUpdate): Boolean = distanceM(me.lat, me.lon, them.lat, them.lon) < SAME_PLACE_M

/** Words for a direction relative to where the phone points (0 = straight ahead). */
fun directionWords(relativeDeg: Double): String {
    val a = ((relativeDeg % 360) + 360) % 360
    return when {
        a < 15 || a >= 345 -> "ahead"
        a < 60 -> "ahead, slightly right"
        a < 120 -> "to your right"
        a < 165 -> "behind you, to the right"
        a < 195 -> "behind you"
        a < 240 -> "behind you, to the left"
        a < 300 -> "to your left"
        else -> "ahead, slightly left"
    }
}

data class Venue(
    // Names are pinned: Gson reads venues.json by field name, and R8 renames fields in release builds.
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
    @SerializedName("city") val city: String,
    @SerializedName("dates") val dates: List<String>,
    /** west, south, east, north */
    @SerializedName("bbox") val bbox: List<Double>,
    @SerializedName("asset") val asset: String,
) {
    val centerLat: Double get() = (bbox[1] + bbox[3]) / 2
    val centerLon: Double get() = (bbox[0] + bbox[2]) / 2
    fun contains(lat: Double, lon: Double) = lon in bbox[0]..bbox[2] && lat in bbox[1]..bbox[3]
}

object VenueRegistry {
    private class VenueFile(@SerializedName("venues") val venues: List<Venue>?)

    fun load(json: String): List<Venue> {
        val venues = Gson().fromJson(json, VenueFile::class.java)?.venues ?: emptyList()
        venues.forEach { require(it.bbox.size == 4) { "bbox needs 4 numbers: ${it.id}" } }
        return venues
    }

    fun nearest(lat: Double, lon: Double, venues: List<Venue>): Venue? = venues.firstOrNull { it.contains(lat, lon) }

    /** Venue to draw: the one around the first point that is inside a venue (pass yourself first). */
    fun around(points: List<Pair<Double, Double>>, venues: List<Venue>): Venue? =
        points.firstNotNullOfOrNull { (lat, lon) -> nearest(lat, lon, venues) }
}

/**
 * Direction the user faces, 0..360 (0 = north), from a 3x3 rotation matrix (device to world,
 * world X east, Y north, Z up). Uses the phone's top edge plus its camera direction, so the answer
 * holds whether the phone lies flat or is held upright in front of you; Android's
 * getOrientation() azimuth breaks down when the phone is upright. Null when the phone points
 * straight up or down and no direction can be read.
 */
fun headingFromRotationMatrix(r: FloatArray): Double? {
    val east = r[1] - r[2]
    val north = r[4] - r[5]
    if (kotlin.math.hypot(east.toDouble(), north.toDouble()) < 0.1) return null
    return (Math.toDegrees(atan2(east.toDouble(), north.toDouble())) + 360.0) % 360.0
}

/** Eight-point compass words, for phones without a compass. */
fun compassWords(bearingDeg: Double): String {
    val names = listOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")
    val a = ((bearingDeg % 360) + 360) % 360
    return names[((a + 22.5) / 45).toInt() % 8]
}

/**
 * 1.8.1: where someone is, in words, the same on every screen that shows a distance. [arrowDeg]: how far to turn from
 * the way the phone points; null when no arrow can be trusted (no compass, or too close for GPS), so none is drawn.
 */
data class Whereabouts(val distance: String, val direction: String?, val arrowDeg: Double?) {
    val line get() = listOfNotNull(distance, direction).joinToString(" · ")
}

fun whereabouts(me: LocationUpdate, them: LocationUpdate, headingDeg: Double?): Whereabouts {
    if (samePlace(me, them)) return Whereabouts("Right here", null, null)
    return when (val g = guidance(me, them)) {
        Guidance.CloseLookAround -> Whereabouts("Within 20 m", "look around", null)
        is Guidance.Arrow -> {
            val distance = (if (g.rough) "about " else "") + distanceWords(g.distanceM)
            if (headingDeg == null) Whereabouts(distance, "to the ${compassWords(g.bearingDeg)}", null)
            else (((g.bearingDeg - headingDeg) % 360 + 360) % 360).let { Whereabouts(distance, directionWords(it), it) }
        }
    }
}

fun distanceWords(d: Double): String = when {
    d < 1000 -> "${d.toInt()} m"
    d < 100_000 -> "%.1f km".format(d / 1000)
    else -> "%,d km".format(Math.round(d / 1000))   // far away: tenths add nothing
}

/** South-west and north-east corners of what the map should show. */
data class GeoBox(val south: Double, val west: Double, val north: Double, val east: Double)

/**
 * Box around every point, grown to at least [minSpanM] each way so a single pin, or two pins
 * metres apart, still show their surroundings. Null when there are no points.
 */
fun fitBox(points: List<Pair<Double, Double>>, minSpanM: Double = 250.0): GeoBox? {
    if (points.isEmpty()) return null
    var s = points.minOf { it.first }; var n = points.maxOf { it.first }
    var w = points.minOf { it.second }; var e = points.maxOf { it.second }
    val midLat = (s + n) / 2
    val minLat = minSpanM / 111_320.0
    val minLon = minSpanM / (111_320.0 * cos(Math.toRadians(midLat)).coerceAtLeast(0.01))
    if (n - s < minLat) { val c = (s + n) / 2; s = c - minLat / 2; n = c + minLat / 2 }
    if (e - w < minLon) { val c = (w + e) / 2; w = c - minLon / 2; e = c + minLon / 2 }
    return GeoBox(s, w, n, e)
}

/**
 * Where someone sits on the compass, as a fraction of its outer ring (0 = centre). Log scale, so
 * friends close by do not bunch up in the middle; 800 m and beyond sit on the edge.
 */
/**
 * Where a dot goes on the compass: (fraction of the radius, screen angle in degrees, 0 = top).
 * Friends inside GPS error ([closeSlot] set) have no knowable direction, so they share the inner
 * ring at fixed, evenly spaced places that don't turn with the phone (nothing pretends to point).
 */
/** Inside the inner ring, where a close friend with a Bluetooth direction sits (in their wedge). */
const val CLOSE_WITH_DIRECTION_FRACTION = 0.3

/** No face sits nearer my dot than this (of the radius): 54 dp of 150, clear of my halo and with room for its name. */
const val MIN_FACE_FRACTION = 0.36

/**
 * [closeDirectionDeg]: for a friend inside GPS error, the compass bearing their Bluetooth signal says
 * they're probably at (see DirectionTracker); without it they share the inner ring with no direction.
 */
fun radarPlacement(distanceM: Double, bearingDeg: Double, headingDeg: Double, closeSlot: Int?, closeSlots: Int,
                   closeDirectionDeg: Double? = null): Pair<Double, Double> = when {
    closeSlot != null && closeDirectionDeg != null -> CLOSE_WITH_DIRECTION_FRACTION to closeDirectionDeg - headingDeg
    closeSlot != null -> radarFraction(0.0) to 360.0 * closeSlot / closeSlots.coerceAtLeast(1)
    else -> radarFraction(distanceM) to bearingDeg - headingDeg
}.let { (r, a) -> r.coerceAtLeast(MIN_FACE_FRACTION) to a }

fun radarFraction(distanceM: Double): Double {
    val d = distanceM.coerceIn(0.0, 800.0)
    return (26 + 124 * Math.log(1 + d / 25) / Math.log(1 + 800.0 / 25)) / 150
}

/** One dot of the Find arrow. [lit] dots form the beam toward the target; [alpha] 0 = outside the round field. */
data class FieldDot(val lit: Boolean, val centre: Boolean, val alpha: Float)

/**
 * The design's 17 by 17 dot field: a beam of lit dots fanning out from the centre toward
 * [relativeDeg] (0 = up on screen), brighter further out. Row-major, top-left first.
 */
fun dotField(relativeDeg: Double): List<FieldDot> {
    val n = 17; val c = 8
    val ang = Math.toRadians(relativeDeg - 90)
    val out = ArrayList<FieldDot>(n * n)
    for (y in 0 until n) for (x in 0 until n) {
        val dx = (x - c).toDouble(); val dy = (y - c).toDouble()
        val r = Math.hypot(dx, dy)
        when {
            r > 8.4 -> out += FieldDot(lit = false, centre = false, alpha = 0f)
            r < 0.6 -> out += FieldDot(lit = false, centre = true, alpha = 1f)
            else -> {
                var a = atan2(dy, dx) - ang
                a = atan2(sin(a), cos(a))
                val beam = (1 - Math.abs(a) / 0.42).coerceAtLeast(0.0)
                val lit = beam > 0.05
                out += FieldDot(lit, centre = false, alpha = if (lit) (0.25 + 0.75 * beam * minOf(1.0, r / 3.5)).toFloat() else 0.22f)
            }
        }
    }
    return out
}
