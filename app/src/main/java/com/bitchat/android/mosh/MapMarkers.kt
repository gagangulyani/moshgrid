package com.bitchat.android.mosh

/** A location older than this is drawn as old: grey, with how long ago it was sent. */
const val STALE_LOCATION_MS = 600_000L

/** What a labelled pin on the Find map stands for. */
enum class MarkerKind { ME, FRIEND, MEETING, HELP }

/**
 * One labelled, tappable pin on the Find map. [id] is what a tap selects: a friend's peer ID,
 * [helpId] of a peer for their Help, or the caller's ids for the meeting point and you.
 */
data class MapMarker(
    val id: String,
    val kind: MarkerKind,
    val peerID: String?,
    val name: String,
    val lat: Double,
    val lon: Double,
    val atMs: Long,
    val stale: Boolean,
)

fun helpId(peerID: String) = "help:$peerID"

/**
 * Every pin the Find map labels, named so nobody has to guess whose dot is whose.
 * [help] holds only alerts with a known location. You come last so you are drawn on top.
 */
fun mapMarkers(
    friends: List<Friend>,
    locations: Map<String, LocationUpdate>,
    me: LocationUpdate?,
    meeting: MeetingPoint?,
    help: Map<String, HelpAlert>,
    now: Long,
    meetingId: String,
    meId: String,
): List<MapMarker> {
    val out = mutableListOf<MapMarker>()
    meeting?.let { out += MapMarker(meetingId, MarkerKind.MEETING, null, it.label, it.lat, it.lon, it.setAtMs, stale = false) }
    friends.forEach { f ->
        locations[f.peerID]?.let { l ->
            out += MapMarker(f.peerID, MarkerKind.FRIEND, f.peerID, f.displayName, l.lat, l.lon, l.takenAtMs,
                stale = now - l.takenAtMs > STALE_LOCATION_MS)
        }
    }
    help.forEach { (peer, h) ->
        val name = friends.firstOrNull { it.peerID == peer }?.displayName ?: "Someone"
        out += MapMarker(helpId(peer), MarkerKind.HELP, peer, name, h.lat, h.lon, h.raisedAtMs, stale = false)
    }
    me?.let { out += MapMarker(meId, MarkerKind.ME, null, "You", it.lat, it.lon, it.takenAtMs, stale = false) }
    return out
}
