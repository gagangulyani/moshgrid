package com.bitchat.android.mosh

import com.bitchat.android.model.DeliveryStatus
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

const val SEND_MIN_MOVE_M = 15.0
const val SEND_MAX_INTERVAL_MS = 120_000L
private const val EARTH_RADIUS_M = 6_371_000.0

/** Great-circle distance in metres (haversine). */
fun distanceM(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
    val dLat = Math.toRadians(bLat - aLat)
    val dLon = Math.toRadians(bLon - aLon)
    val h = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(aLat)) * cos(Math.toRadians(bLat)) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * EARTH_RADIUS_M * asin(sqrt(h.coerceIn(0.0, 1.0)))
}

/** Last-known fixes older than this are not used to seed our position on start. */
const val LAST_KNOWN_MAX_AGE_MS = 10 * 60_000L

/** The newest of (fix time, fix) pairs that is not in the future and at most [LAST_KNOWN_MAX_AGE_MS] old. */
fun <T> freshestRecent(fixes: List<Pair<Long, T>>, nowMs: Long): T? =
    fixes.filter { (t, _) -> t <= nowMs && nowMs - t <= LAST_KNOWN_MAX_AGE_MS }.maxByOrNull { it.first }?.second

/** Share a new location when we moved more than 15 m, or 2 minutes passed since the last share. */
fun shouldSend(last: LocationUpdate?, current: LocationUpdate, nowMs: Long): Boolean {
    if (last == null) return true
    if (nowMs - last.takenAtMs >= SEND_MAX_INTERVAL_MS) return true
    return distanceM(last.lat, last.lon, current.lat, current.lon) > SEND_MIN_MOVE_M
}

enum class Tick { CLOCK, ONE_GREY, TWO_GREY, TWO_BLUE, NOT_SENT }

/**
 * Message status icon: a clock while nothing has left the phone, one grey tick once it was handed to any path,
 * two when the friend's phone has it, blue when seen. Red only when it could not be sent; time alone never turns it red.
 */
fun tickFor(status: DeliveryStatus?): Tick = when (status) {
    null, is DeliveryStatus.Sending -> Tick.CLOCK
    is DeliveryStatus.Sent -> Tick.ONE_GREY
    is DeliveryStatus.Delivered, is DeliveryStatus.PartiallyDelivered -> Tick.TWO_GREY
    is DeliveryStatus.Read -> Tick.TWO_BLUE
    is DeliveryStatus.Failed -> Tick.NOT_SENT
}

/** The small line under my own 1:1 message, if any. */
enum class StatusLine { NONE, STILL_TRYING, NOT_SENT }

const val STILL_TRYING_AFTER_MS = 90_000L

/**
 * [waitingSinceMs]: when the outbox took the message (written, or the last Send again); null when the outbox
 * no longer holds it. Grey "still trying" after 90 s without Delivered; red only for a message that failed.
 */
fun statusLineFor(status: DeliveryStatus?, waitingSinceMs: Long?, nowMs: Long): StatusLine = when (status) {
    is DeliveryStatus.Failed -> StatusLine.NOT_SENT
    null, is DeliveryStatus.Sending, is DeliveryStatus.Sent ->
        if (waitingSinceMs != null && nowMs - waitingSinceMs >= STILL_TRYING_AFTER_MS) StatusLine.STILL_TRYING else StatusLine.NONE
    else -> StatusLine.NONE
}

/** Undelivered group messages are retried over Bluetooth for this long (from sending, or the last Try again). */
const val GROUP_RETRY_FOR_MS = 12 * 60 * 60 * 1000L

/**
 * The line under my own group message, like 1:1 ([statusLineFor]). [triedFromMs]: when it was sent, or the last
 * Try again. Grey "still trying" after 90 s while a member who hasn't left doesn't have it and retries run; red
 * "Not sent" once the retries ended and nobody has it. Partly delivered after the retries: no line (Message
 * info says who hasn't it).
 */
fun groupStatusLine(status: Map<String, MemberStatus>, left: Set<String>, triedFromMs: Long, nowMs: Long): StatusLine {
    val live = status.filterKeys { it !in left }.values
    if (live.isEmpty() || live.all { it.state >= GroupDelivery.DELIVERED }) return StatusLine.NONE
    val age = nowMs - triedFromMs
    return when {
        age < STILL_TRYING_AFTER_MS -> StatusLine.NONE
        age < GROUP_RETRY_FOR_MS -> StatusLine.STILL_TRYING
        live.none { it.state >= GroupDelivery.DELIVERED } -> StatusLine.NOT_SENT
        else -> StatusLine.NONE
    }
}

fun statusLineText(line: StatusLine): String? = when (line) {
    StatusLine.NONE -> null
    StatusLine.STILL_TRYING -> "Not delivered yet · still trying"
    StatusLine.NOT_SENT -> "Not sent · Tap to try again"
}

const val ARRIVED_LATE_AFTER_MS = 10 * 60_000L

/** A received 1:1 message that reached this phone more than 10 minutes after it was written. */
fun arrivedLate(writtenAtMs: Long, receivedAtMs: Long?): Boolean =
    receivedAtMs != null && receivedAtMs - writtenAtMs > ARRIVED_LATE_AFTER_MS

/** [time] formats a time of day (injected for tests). */
fun arrivedLateText(writtenAtMs: Long, time: (Long) -> String): String = "sent ${time(writtenAtMs)} · arrived late"
