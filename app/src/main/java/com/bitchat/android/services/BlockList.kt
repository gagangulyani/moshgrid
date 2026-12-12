package com.bitchat.android.services

import android.content.Context

/** The saved block list (written by the profile's Block), for code that runs without the chat screen. */
object BlockList {
    fun isBlocked(context: Context, noiseKeyHex: String): Boolean {
        val key = ContactIdentityResolver.bytesFromHex(noiseKeyHex) ?: return false
        return context.getSharedPreferences("bitchat_prefs", Context.MODE_PRIVATE)
            .getStringSet("blocked_users", null)?.contains(ContactIdentityResolver.fingerprintHex(key)) == true
    }
}
