package com.bitchat.android.mosh

import com.bitchat.android.services.RoutePath

/** Plain words for the best path to a friend, from [com.bitchat.android.services.PathChooser.order]. */
object PathLabels {
    fun label(order: List<RoutePath>): String = when (order.firstOrNull()) {
        RoutePath.WIFI_AWARE -> "nearby (Wi-Fi Aware)"
        RoutePath.BLUETOOTH -> "nearby (Bluetooth)"
        RoutePath.INTERNET -> "over internet"
        null -> "waiting for a path"
    }
}
