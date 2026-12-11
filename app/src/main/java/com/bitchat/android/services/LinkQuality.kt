package com.bitchat.android.services

import com.bitchat.android.mesh.MeshLink
import com.bitchat.android.mesh.MeshService
import com.bitchat.android.mosh.MoshNetworkGate

/** Fills a [LinkSnapshot] for one friend from the live mesh, the network gate and relay health (up and answering apart). */
object LinkQuality {
    private val NO_LINK = MeshLink(false, null, false, null)

    fun snapshot(
        mesh: MeshService,
        peerID: String?,
        nostrTarget: String,
        canNostr: (String) -> Boolean,
        nowMs: () -> Long = System::currentTimeMillis
    ): LinkSnapshot {
        val link = peerID?.let { mesh.linkFor(it) } ?: NO_LINK
        val now = nowMs()
        return LinkSnapshot(
            wifiReady = link.wifiReady,
            wifiSeenAgoMs = link.wifiLastSeenMs?.let { now - it },
            bleReady = link.bleReady,
            bleSeenAgoMs = link.bleLastSeenMs?.let { now - it },
            internetAllowed = MoshNetworkGate.allowsNostr(),
            internetUp = InternetHealth.relayUp() && InternetHealth.networkValidated(),
            nostrReachable = canNostr(nostrTarget),
            wifiDirect = link.wifiDirect,
            bleDirect = link.bleDirect,
            internetAnswering = InternetHealth.relayAnswering()
        )
    }
}
