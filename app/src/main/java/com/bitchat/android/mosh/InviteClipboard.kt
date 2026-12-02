package com.bitchat.android.mosh

import android.content.Context

/**
 * A friend's invite copied on the invite page before installing MoshGrid is picked up by itself:
 * the clipboard is read once, the first time MoshGrid has the screen after install, and never again.
 * Anything that isn't a MoshGrid invite is ignored and not kept. The invite dialog still asks first.
 */
class InviteClipboard(private val store: Store, private val freshInstall: Boolean, private val read: () -> String?) {
    interface Store {
        fun checked(): Boolean
        fun markChecked()
    }

    /** The clipboard's text the first time only; null after that (or when nothing could be read). */
    @Synchronized fun takeOnce(): String? {
        if (store.checked()) return null
        store.markChecked()
        // An update can't have an invite copied for it: don't read (Android would say "pasted from your clipboard").
        return if (freshInstall) read() else null
    }

    companion object {
        /** Called when MoshGrid's window gets focus (Android only lets the app in front read the clipboard). */
        fun checkOnce(context: Context) {
            val prefs = context.getSharedPreferences("moshgrid_invite_clipboard", Context.MODE_PRIVATE)
            val store = object : Store {
                override fun checked() = prefs.getBoolean("checked", false)
                override fun markChecked() { prefs.edit().putBoolean("checked", true).apply() }
            }
            val fresh = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).let { it.firstInstallTime == it.lastUpdateTime } }
                .getOrDefault(false)
            val text = InviteClipboard(store, fresh) {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                runCatching { cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString() }.getOrNull()
            }.takeOnce() ?: return
            // Only a MoshGrid invite does anything; any other text is dropped here.
            if (InviteLink.parse(text.trim()) != null || ShortLinks.parse(text.trim()) != null) MoshInvites.open(context, text, fromClipboard = true)
        }
    }
}
