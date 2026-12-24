package com.bitchat.android.mosh

/** 1.9 (boards InviteOpened, InviteExpired): the words of an opened invite link and of sending the ask. Pure, so it can be tested. */
object InviteCopy {
    enum class Result { SENT, ALREADY_FRIENDS, MINE, EXPIRED, NOT_READY }

    /** [yes]: the button that acts, null when there is nothing to do yet (the internet is off). */
    data class Dialog(val title: String, val text: String, val yes: String?, val no: String)

    fun result(r: Result, name: String): String = when (r) {
        Result.SENT -> "Asked $name. They show as waiting until they accept."
        Result.ALREADY_FRIENDS -> "You're already friends."
        Result.MINE -> "That's your own invite link."
        Result.EXPIRED -> "This link has expired. Ask $name for a new one."
        Result.NOT_READY -> "Couldn't send yet. Check your connection and try again."
    }

    /** [pasted]: the link came from the clipboard, so it says whose key it is. */
    fun dialog(name: String, expired: Boolean, pasted: Boolean, internetOn: Boolean, keyStart: String): Dialog {
        if (expired) return Dialog("This link has expired", "Ask $name for a new one, or scan $name's code when you're together.", "Scan a code", "Close")
        val text = if (!internetOn) "Invites travel over the internet. Turn on Use internet in Phone check, then open the link again."
        else "$name sent you this link. You'll see each other on Find and can call each other for help."
        val key = if (pasted) "\n\n$name's key starts $keyStart. If you weren't expecting an invite from $name, check it with them first." else ""
        return Dialog(if (pasted) "Invite from your clipboard: add $name?" else "Add $name?", text + key, if (internetOn) "Ask $name" else null, "Cancel")
    }
}
