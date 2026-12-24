package com.bitchat.android.mosh

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.bitchat.android.MainActivity
import com.bitchat.android.R

/** "Meet here" (1.8.1): what may be shown to friends, in which words. Pure. */
object MeetHere {
    enum class Spot { GOOD, NONE, OLD, ROUGH }

    private const val MAX_AGE_MS = 2 * 60_000L
    private const val MAX_ACCURACY_M = 50f

    /** Whether my position is good enough to send people to. A wrong spot is worse than none. */
    fun spot(me: LocationUpdate?, nowMs: Long): Spot = when {
        me == null -> Spot.NONE
        nowMs - me.takenAtMs > MAX_AGE_MS -> Spot.OLD
        me.accuracyM > MAX_ACCURACY_M -> Spot.ROUGH
        else -> Spot.GOOD
    }

    enum class Do { PICK_ON_MAP, TRY_AGAIN, TURN_ON_LOCATION }
    /** The sheet's heading, the line under it, and, when there is no spot to send yet (board MeetWait), its buttons. */
    data class Head(val title: String, val line: String, val wait: List<Do>)

    fun head(spot: Spot, locationOn: Boolean, picked: Boolean): Head {
        val sure = picked || spot == Spot.GOOD
        return when {
            sure -> Head(if (picked) "What's it near?" else if (!locationOn) "Your location is off" else "Where are you?",
                "Friends get the way to this spot.", emptyList())
            !locationOn -> Head("Your location is off", "Turn it on, or pick the spot yourself.", listOf(Do.PICK_ON_MAP, Do.TURN_ON_LOCATION))
            else -> Head("Not sure where you are yet", "A wrong spot is worse than none. Wait a moment, or pick the spot yourself.",
                listOf(Do.PICK_ON_MAP, Do.TRY_AGAIN))
        }
    }

    /** Who sees the spot, who doesn't and why, and until when (boards MeetHere, MeetGroup). */
    fun who(friends: List<String>, paused: List<String>, until: String): String =
        "${names(friends)} ${if (friends.size == 1) "sees" else "see"} this spot until $until." + when (paused.size) {
            0 -> ""
            1 -> " Not ${paused[0]}: you stopped sharing with ${paused[0]}."
            else -> " Not ${paused.dropLast(1).joinToString(", ")} or ${paused.last()}: you stopped sharing with them."
        }

    /** The near-chips (board MeetHere); the one picked becomes [MeetingPoint.label]. */
    val CHIPS = listOf("Main stage", "Bar", "Food", "Toilets", "Entrance")

    /** "Send to Ben", "Send to Ben and Jo", "Send to 3 friends". */
    fun sendLabel(names: List<String>): String = when (names.size) {
        1 -> "Send to ${names[0]}"
        2 -> "Send to ${names[0]} and ${names[1]}"
        else -> "Send to ${names.size} friends"
    }

    const val DEFAULT_LABEL = "Meeting point"

    /** The label sent: the chip word cut to fit the wire ([MoshCodec.MAX_LABEL_BYTES]), or "Meeting point". */
    fun label(chip: String?): String {
        var out = chip?.trim().orEmpty()
        if (out.isEmpty()) return DEFAULT_LABEL
        while (out.toByteArray(Charsets.UTF_8).size > MoshCodec.MAX_LABEL_BYTES) out = out.dropLast(1)
        return out
    }

    private fun names(n: List<String>): String = when {
        n.size == 1 -> n[0]
        n.size <= 4 -> n.dropLast(1).joinToString(", ") + " and " + n.last()
        else -> n.take(3).joinToString(", ") + " and ${n.size - 3} more"
    }
}

/** A friend set a meeting point: one quiet notification. Never a ring: it can wait, an Alert can't. */
object MeetingNotifier {
    /** In [HelpNotifier.EXTRA_OPEN_FIND] instead of a friend: open Find on the meeting point. */
    const val OPEN_MEETING = "__meeting__"
    private const val CHANNEL_ID = "mosh_meeting"
    private const val ID = 0x4A001
    private const val EVERY_MS = 10 * 60_000L
    private const val MAX_AGE_MS = 2 * 3_600_000L
    private val toldAt = HashMap<String, Long>()

    /** Pure rule: one per friend in ten minutes, and nothing about a spot set hours ago (a late relay). */
    internal fun tells(p: MeetingPoint, nowMs: Long, lastToldMs: Long?): Boolean =
        !p.cleared && nowMs - p.setAtMs <= MAX_AGE_MS && (lastToldMs == null || nowMs - lastToldMs >= EVERY_MS)

    /** The meeting point changed because of [from]. */
    fun onChange(context: Context, from: String, p: MeetingPoint) {
        if (p.cleared) { cancel(context); return }
        val now = System.currentTimeMillis()
        synchronized(toldAt) { if (!tells(p, now, toldAt[from])) return; toldAt[from] = now }
        runCatching {
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Meeting points", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "A friend set a place to meet"
                })
            val open = PendingIntent.getActivity(context, ID,
                Intent(context, MainActivity::class.java).putExtra(HelpNotifier.EXTRA_OPEN_FIND, OPEN_MEETING)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val name = MoshRuntime.friends.displayName(from) ?: "A friend"
            val away = MoshRuntime.myLocation.value?.let { distanceWords(distanceM(it.lat, it.lon, p.lat, p.lon)) }
            val copy = NoteCopy.meet(name, p.label, away)
            val n = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(copy.title)
                .setContentText(copy.text)
                .setContentIntent(open).setAutoCancel(true).setSilent(true)
                // Board Shade: "See where" opens Find on the spot, like a tap. ("Coming" needs a new receiver: not in 1.9.0.)
                .addAction(0, "See where", open)
                .setTimeoutAfter((p.setAtMs + FriendStateStore.MEETING_MS - now).coerceAtLeast(1_000))
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(NotificationCompat.Builder(context, CHANNEL_ID).setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(copy.publicTitle).build())
                .build()
            try { NotificationManagerCompat.from(context).notify(ID, n) } catch (_: SecurityException) { }
        }.onFailure { MoshMonitor.failed("notify_failed", it) }
    }

    fun cancel(context: Context) = NotificationManagerCompat.from(context).cancel(ID)
}
