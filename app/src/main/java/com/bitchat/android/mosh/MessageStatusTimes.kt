package com.bitchat.android.mosh

import com.bitchat.android.model.DeliveryStatus
import java.util.concurrent.ConcurrentHashMap

/** How a message or its receipt travelled. */
enum class Via { MESH, INTERNET }

/** One line of Message info: what happened and when (null when not known). */
data class StatusStep(val label: String, val atMs: Long?)

/**
 * When each of my messages reached a friend's phone and was seen, for Message info (long-press).
 * A message's status keeps only the latest step (Read replaces Delivered), so the earlier times are
 * kept here. In memory only: after a restart Message info shows what the stored status still knows.
 */
object MessageStatusTimes {
    private class Times(var deliveredAt: Long? = null, var readAt: Long? = null, var via: Via? = null)

    private val times = ConcurrentHashMap<String, Times>()
    private const val MAX = 2_000

    /** Bluetooth photos and voice notes are marked Delivered to "mesh" once fully sent; nobody has confirmed them. */
    private const val SENT_NOT_CONFIRMED = "mesh"

    /** Called once per message id, on its first Delivered, PartiallyDelivered or Read. */
    @Volatile var onConfirmed: ((String) -> Unit)? = null

    fun record(id: String, status: DeliveryStatus, nowMs: Long, via: Via? = null) {
        if (times.size > MAX) times.clear()
        val t = times.getOrPut(id) { Times() }
        val firstConfirmation = t.deliveredAt == null && t.readAt == null
        when (status) {
            is DeliveryStatus.Delivered -> if (t.deliveredAt == null && status.to != SENT_NOT_CONFIRMED) t.deliveredAt = status.at.time.takeIf { it > 0 } ?: nowMs
            is DeliveryStatus.PartiallyDelivered -> if (t.deliveredAt == null) t.deliveredAt = nowMs
            is DeliveryStatus.Read -> { if (t.readAt == null) t.readAt = status.at.time.takeIf { it > 0 } ?: nowMs }
            else -> Unit
        }
        if (via != null) t.via = via
        val confirming = status is DeliveryStatus.Delivered || status is DeliveryStatus.PartiallyDelivered || status is DeliveryStatus.Read
        if (firstConfirmation && confirming) runCatching { onConfirmed?.invoke(id) }
    }

    /**
     * [stored] is the message's saved status: after a restart it is all that is left.
     * [receiptsOn] false (Read receipts switched off): "Seen" shows as reached, like the ticks.
     */
    fun steps(id: String, sentAtMs: Long, stored: DeliveryStatus? = null, receiptsOn: Boolean = true): List<StatusStep> {
        val t = times[id]
        val seenAt = t?.readAt ?: (stored as? DeliveryStatus.Read)?.at?.time
        val readAt = seenAt.takeIf { receiptsOn }
        val deliveredAt = t?.deliveredAt
            ?: (stored as? DeliveryStatus.Delivered)?.takeIf { it.to != SENT_NOT_CONFIRMED }?.at?.time
            ?: seenAt.takeIf { !receiptsOn }
        return listOfNotNull(
            readAt?.let { StatusStep("Seen", it) },
            deliveredAt?.let { StatusStep("Reached their phone", it) },
            StatusStep("Sent", sentAtMs),
        )
    }

    fun via(id: String): Via? = times[id]?.via

    fun clear() = times.clear()
}
