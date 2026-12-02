package com.bitchat.android.mosh

import com.bitchat.android.mesh.MeshService
import com.bitchat.android.model.ReadReceipt

/**
 * "Seen": tell a friend I read their message. Over Bluetooth when we're connected with a session,
 * else over the internet (before 1.7.1 only Bluetooth was tried, so most messages never showed as seen).
 * Honours the Read receipts switch.
 */
object ReadReceipts {
    /** The Read receipts switch (on when MoshGrid isn't set up yet, e.g. in tests). */
    fun on() = !MoshRuntime.isInitialised || MoshRuntime.prefs.readReceipts

    /**
     * [meshPeerID] when Bluetooth is connected with a session, else null; [peerID] identifies them for the
     * internet. True when handed to a transport (or receipts are off, so there is nothing to retry).
     */
    fun send(mesh: MeshService, messageID: String, meshPeerID: String?, peerID: String, nickname: String): Boolean {
        if (!ReadReceiptPolicy.send(on())) return true
        if (meshPeerID != null) {
            mesh.sendReadReceipt(messageID, meshPeerID, nickname)
            return true
        }
        val context = MoshRuntime.appContextOrNull() ?: return false
        return runCatching {
            com.bitchat.android.services.MessageRouter.getInstance(context, mesh)
                .sendReadReceipt(ReadReceipt(messageID, mesh.myPeerID), peerID)
            com.bitchat.android.services.SeenMessageStore.getInstance(context).markReadReceiptSent(messageID)
        }.isSuccess
    }
}
