package com.bitchat.android.mosh

import com.bitchat.android.services.RoutePath
import org.junit.Assert.assertEquals
import org.junit.Test

class PathLabelsTest {
    @Test fun wifiAwareFirstReadsNearbyWifiAware() =
        assertEquals("Wi-Fi nearby", PathLabels.label(listOf(RoutePath.WIFI_AWARE, RoutePath.INTERNET)))

    @Test fun bluetoothFirstReadsNearbyBluetooth() =
        assertEquals("Bluetooth", PathLabels.label(listOf(RoutePath.BLUETOOTH)))

    @Test fun internetFirstReadsOverInternet() =
        assertEquals("Internet", PathLabels.label(listOf(RoutePath.INTERNET)))

    @Test fun noPathReadsWaiting() =
        assertEquals("Not reachable now. Messages wait", PathLabels.label(emptyList()))

    @Test fun staleNearbyAfterInternetReadsOverInternet() =
        assertEquals("Internet", PathLabels.label(listOf(RoutePath.INTERNET, RoutePath.BLUETOOTH)))

    @Test fun reachReadsNearbyForEitherRadio() {
        assertEquals("Nearby", PathLabels.reach(listOf(RoutePath.WIFI_AWARE, RoutePath.INTERNET)))
        assertEquals("Nearby", PathLabels.reach(listOf(RoutePath.BLUETOOTH)))
    }

    @Test fun reachReadsOverInternet() =
        assertEquals("Over internet", PathLabels.reach(listOf(RoutePath.INTERNET, RoutePath.BLUETOOTH)))

    @Test fun reachWithNoPathReadsNotReachableNow() =
        assertEquals("Not reachable now", PathLabels.reach(emptyList()))
}
