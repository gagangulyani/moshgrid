package com.bitchat.android.mosh

/**
 * Mute a 1:1 chat (1.8, W5.4; 1.9 board MuteFor): the choices and the line shown in the chat. Muting only stops
 * message notifications ([com.bitchat.android.ui.NotificationManager]); rings, Find asks and calls for help have their own paths.
 */
object MuteCopy {
    /** Label and length; null = until turned back on. */
    val CHOICES: List<Pair<String, Long?>> = listOf(
        "For 8 hours" to com.bitchat.android.services.ConversationListPreferences.MUTE_8H_MS,
        "Until I turn it back on" to null,
    )

    const val NOTE = "Rings and calls for help still come through."

    fun title(name: String): String = "Mute $name"

    fun menuLabel(muted: Boolean): String = if (muted) "Unmute" else "Mute"

    /** [untilMs] from ConversationListPreferences.mutedUntil (Long.MAX_VALUE = always); [time] formats an end time. */
    fun line(untilMs: Long?, time: (Long) -> String): String? = when (untilMs) {
        null -> null
        Long.MAX_VALUE -> "Notifications are muted. Rings and calls for help still come."
        else -> "Muted until ${time(untilMs)}. Rings and calls for help still come."
    }
}
