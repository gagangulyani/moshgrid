package com.bitchat.android.mosh

import com.bitchat.android.model.DeliveryStatus
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** The chat header's "online" / "last seen today at 14:05" (WhatsApp's wording), from when we last heard from them. */
object LastSeen {
    const val ONLINE_MS = 120_000L

    fun label(heardMs: Long?, nowMs: Long, tz: TimeZone = TimeZone.getDefault()): String? {
        val at = heardMs ?: return null
        if (nowMs - at < ONLINE_MS) return "online"
        val then = Calendar.getInstance(tz).apply { timeInMillis = at }
        val today = Calendar.getInstance(tz).apply { timeInMillis = nowMs }
        val time = "%02d:%02d".format(then.get(Calendar.HOUR_OF_DAY), then.get(Calendar.MINUTE))
        fun sameDay(a: Calendar, b: Calendar) = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
        if (sameDay(then, today)) return "last seen today at $time"
        val yesterday = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
        if (sameDay(then, yesterday)) return "last seen yesterday at $time"
        val month = then.getDisplayName(Calendar.MONTH, Calendar.SHORT, Locale.UK) ?: ""
        return "last seen ${then.get(Calendar.DAY_OF_MONTH)} $month"
    }
}

/** "Read receipts" switch (WhatsApp): off means none are sent and others' "seen" shows as delivered. */
object ReadReceiptPolicy {
    fun send(on: Boolean): Boolean = on

    fun shown(status: DeliveryStatus, on: Boolean): DeliveryStatus =
        if (!on && status is DeliveryStatus.Read) DeliveryStatus.Delivered(status.by, status.at) else status
}
