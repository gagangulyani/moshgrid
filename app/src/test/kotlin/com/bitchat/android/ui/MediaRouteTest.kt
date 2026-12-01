package com.bitchat.android.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A photo or voice note goes over Bluetooth only to a friend connected right now; otherwise the relay. */
class MediaRouteTest {
    @Test fun connectedFriendWithBluetoothOnUsesBluetooth() = assertFalse(mediaPrefersRelay(meshConnected = true, bluetoothOn = true))
    @Test fun friendSeenEarlierButNotConnectedUsesRelay() = assertTrue(mediaPrefersRelay(meshConnected = false, bluetoothOn = true))
    @Test fun myBluetoothOffUsesRelayEvenIfPeerStillListed() = assertTrue(mediaPrefersRelay(meshConnected = true, bluetoothOn = false))
}
