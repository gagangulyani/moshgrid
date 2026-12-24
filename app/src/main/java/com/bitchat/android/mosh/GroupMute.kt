package com.bitchat.android.mosh

import android.content.Context
import com.bitchat.android.services.ConversationListPreferences

/**
 * 1.9: a group mutes like a one-to-one chat (board MuteFor: "For 8 hours", "Until I turn it back on").
 * "Until I turn it back on" is the group's saved flag, as in 1.8; "For 8 hours" is an end time kept in
 * [ConversationListPreferences] under [key], so the saved Group stays as it is. Rings and calls for help still come.
 */
object GroupMute {
    fun key(groupId: String): String = "mosh_group_$groupId"

    /** When the mute ends: [Long.MAX_VALUE] for always, null when not muted. [timedUntil]: the saved end time, if any. */
    fun until(flag: Boolean, timedUntil: Long?, nowMs: Long): Long? =
        if (flag) Long.MAX_VALUE else timedUntil?.takeIf { it > nowMs }

    fun until(context: Context, g: Group, nowMs: Long = System.currentTimeMillis()): Long? =
        until(g.muted, ConversationListPreferences.getInstance(context).mutedUntil(key(g.id), nowMs), nowMs)

    fun isMuted(context: Context, g: Group, nowMs: Long = System.currentTimeMillis()): Boolean = until(context, g, nowMs) != null

    /** [untilMs] null: until turned back on. */
    fun mute(context: Context, groupId: String, untilMs: Long?) {
        if (untilMs == null) MoshGroups.store.setMuted(groupId, true)
        else ConversationListPreferences.getInstance(context).muteUntil(key(groupId), untilMs)
    }

    fun unmute(context: Context, groupId: String) {
        MoshGroups.store.setMuted(groupId, false)
        ConversationListPreferences.getInstance(context).unmute(key(groupId))
    }
}
