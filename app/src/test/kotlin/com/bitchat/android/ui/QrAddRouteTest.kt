package com.bitchat.android.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Adding a friend from their code goes the in-person (Bluetooth) way only when they are connected right now and my
 * Bluetooth is on. A phone seen earlier stays listed for a while; picking it sent nothing (1.6 E2E, qr_add_over_internet).
 */
class QrAddRouteTest {
    @Test fun connectedWithBluetoothOnAddsInPerson() = assertTrue(qrAddOverBluetooth(meshConnected = true, bluetoothOn = true))
    @Test fun listedButNotConnectedAddsOverInternet() = assertFalse(qrAddOverBluetooth(meshConnected = false, bluetoothOn = true))
    @Test fun myBluetoothOffAddsOverInternetEvenIfStillListed() = assertFalse(qrAddOverBluetooth(meshConnected = true, bluetoothOn = false))
}
