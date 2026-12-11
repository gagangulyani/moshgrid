package com.bitchat.android.mosh

/**
 * Mute a 1:1 chat (1.8, W5.4): the choices and the line shown in the chat. Muting only stops message
 * notifications ([com.bitchat.android.ui.NotificationManager]); rings, Find asks and alerts have their own paths.
 */
object MuteCopy {
    /** Label and length; null = always. */
    val CHOICES: List<Pair<String, Long?>> = listOf(
        "For 8 hours" to com.bitchat.android.services.ConversationListPreferences.MUTE_8H_MS,
        "Always" to null,
    )

    /** [untilMs] from ConversationListPreferences.mutedUntil (Long.MAX_VALUE = always); [time] formats an end time. */
    fun line(untilMs: Long?, time: (Long) -> String): String? = when (untilMs) {
        null -> null
        Long.MAX_VALUE -> "Notifications are muted. Rings and alerts still come."
        else -> "Muted until ${time(untilMs)}. Rings and alerts still come."
    }
}
