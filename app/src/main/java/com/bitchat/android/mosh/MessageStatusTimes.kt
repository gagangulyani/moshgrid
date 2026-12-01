package com.bitchat.android.mosh

import com.bitchat.android.model.DeliveryStatus
import java.util.concurrent.ConcurrentHashMap

/** How a message or its receipt travelled. */
enum class Via { MESH, INTERNET }

/** One line of a message's status panel: what happened and when (null when not known). */
data class StatusStep(val label: String, val atMs: Long?)

/**
 * When each of my messages reached a friend's phone and was seen, for the panel a tap opens.
 * A message's status keeps only the latest step (Read replaces Delivered), so the earlier times are
 * kept here. In memory only: after a restart the panel shows what the stored status still knows.
 */
object MessageStatusTimes {
    private class Times(var deliveredAt: Long? = null, var readAt: Long? = null, var via: Via? = null)

    private val times = ConcurrentHashMap<String, Times>()
    private const val MAX = 2_000

    /** Called once per message id, on its first Delivered, PartiallyDelivered or Read. */
    @Volatile var onConfirmed: ((String) -> Unit)? = null

    fun record(id: String, status: DeliveryStatus, nowMs: Long, via: Via? = null) {
        if (times.size > MAX) times.clear()
        val t = times.getOrPut(id) { Times() }
        val firstConfirmation = t.deliveredAt == null && t.readAt == null
        when (status) {
            is DeliveryStatus.Delivered -> if (t.deliveredAt == null) t.deliveredAt = status.at.time.takeIf { it > 0 } ?: nowMs
            is DeliveryStatus.PartiallyDelivered -> if (t.deliveredAt == null) t.deliveredAt = nowMs
            is DeliveryStatus.Read -> { if (t.readAt == null) t.readAt = status.at.time.takeIf { it > 0 } ?: nowMs }
            else -> Unit
        }
        if (via != null) t.via = via
        val confirming = status is DeliveryStatus.Delivered || status is DeliveryStatus.PartiallyDelivered || status is DeliveryStatus.Read
        if (firstConfirmation && confirming) runCatching { onConfirmed?.invoke(id) }
    }

    fun steps(id: String, sentAtMs: Long): List<StatusStep> {
        val t = times[id]
        return listOfNotNull(
            t?.readAt?.let { StatusStep("Seen", it) },
            t?.deliveredAt?.let { StatusStep("Reached their phone", it) },
            StatusStep("Sent", sentAtMs),
        )
    }

    fun via(id: String): Via? = times[id]?.via

    /** True once the message reached their phone or was seen (this run of the app only). */
    fun confirmed(id: String): Boolean = times[id]?.let { it.deliveredAt != null || it.readAt != null } == true

    fun clear() = times.clear()
}

/**
 * The short explanation under a red message. [time] formats a time of day (injected for tests).
 * One idea per sentence; the update hint covers friends on an older MoshGrid that ignores newer messages.
 */
fun statusPanelText(tick: Tick, name: String, sentAtMs: Long, failed: Boolean, time: (Long) -> String): String = when {
    failed -> "Not sent. Check Bluetooth or Internet, then tap Send again."
    tick == Tick.NOT_CONFIRMED -> "Sent at ${time(sentAtMs)}, but $name's phone hasn't said it got it. " +
        "Their phone may be off, or out of Bluetooth range with no internet. If their MoshGrid is older than 1.5, ask them to update."
    else -> ""
}
