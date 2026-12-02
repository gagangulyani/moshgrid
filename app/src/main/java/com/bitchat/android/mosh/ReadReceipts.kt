package com.bitchat.android.mosh

import com.bitchat.android.mesh.MeshService
import com.bitchat.android.model.ReadReceipt

/**
 * "Seen": tell a friend I read their message, over Bluetooth when we're connected, else over the
 * internet (before 1.7.1 only Bluetooth was tried, so most messages never showed as seen).
 * Honours the Read receipts switch.
 */
object ReadReceipts {
    /** True when the receipt was handed to a transport (or the switch is off, so there is nothing to retry). */
    fun send(mesh: MeshService, messageID: String, toPeerID: String): Boolean {
        val on = !MoshRuntime.isInitialised || MoshRuntime.prefs.readReceipts
        if (!ReadReceiptPolicy.send(on)) return true
        val context = MoshRuntime.appContextOrNull() ?: return false
        return runCatching {
            com.bitchat.android.services.MessageRouter.getInstance(context, mesh)
                .sendReadReceipt(ReadReceipt(messageID, mesh.myPeerID), toPeerID)
            com.bitchat.android.services.SeenMessageStore.getInstance(context).markReadReceiptSent(messageID)
        }.isSuccess
    }
}
