package com.bitchat.android.mosh

import com.bitchat.android.services.RoutePath
import org.junit.Assert.assertEquals
import org.junit.Test

class PathLabelsTest {
    @Test fun wifiAwareFirstReadsNearbyWifiAware() =
        assertEquals("nearby (Wi-Fi Aware)", PathLabels.label(listOf(RoutePath.WIFI_AWARE, RoutePath.INTERNET)))

    @Test fun bluetoothFirstReadsNearbyBluetooth() =
        assertEquals("nearby (Bluetooth)", PathLabels.label(listOf(RoutePath.BLUETOOTH)))

    @Test fun internetFirstReadsOverInternet() =
        assertEquals("over internet", PathLabels.label(listOf(RoutePath.INTERNET)))

    @Test fun noPathReadsWaiting() =
        assertEquals("waiting for a path", PathLabels.label(emptyList()))

    @Test fun staleNearbyAfterInternetReadsOverInternet() =
        assertEquals("over internet", PathLabels.label(listOf(RoutePath.INTERNET, RoutePath.BLUETOOTH)))

    @Test fun reachReadsNearbyForEitherRadio() {
        assertEquals("Nearby", PathLabels.reach(listOf(RoutePath.WIFI_AWARE, RoutePath.INTERNET)))
        assertEquals("Nearby", PathLabels.reach(listOf(RoutePath.BLUETOOTH)))
    }

    @Test fun reachReadsOverInternet() =
        assertEquals("Over internet", PathLabels.reach(listOf(RoutePath.INTERNET, RoutePath.BLUETOOTH)))

    @Test fun reachWithNoPathReadsNotReachableNow() =
        assertEquals("Not reachable now", PathLabels.reach(emptyList()))
}
