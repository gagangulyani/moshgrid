package com.bitchat.android.services

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Is the internet path usable right now: a relay connected and the default network validated. */
object InternetHealth {
    private const val RTT_KEEP = 8

    /** Set by NostrRelayManager when it is created, so reading health never creates the manager. */
    @Volatile private var relayConnected: StateFlow<Boolean>? = null

    // Default true until the first network callback: a missing signal must not block the internet
    // path; relayUp() still has to be true for healthy().
    @Volatile private var validated: Boolean = true

    private val rtts = ArrayDeque<Long>()

    fun attachRelay(connected: StateFlow<Boolean>) { relayConnected = connected }

    fun relayUp(): Boolean = relayConnected?.value == true

    fun networkValidated(): Boolean = validated

    fun healthy(): Boolean = relayUp() && networkValidated()

    fun onNetworkValidated(isValidated: Boolean) { validated = isValidated }

    fun onNetworkLost() { validated = false }

    /** Relay OK round trip for a gift wrap. Shown on the Network page only; never gates sending. */
    fun onRelayOk(rttMs: Long) = synchronized(rtts) {
        rtts.addLast(rttMs)
        while (rtts.size > RTT_KEEP) rtts.removeFirst()
    }

    fun recentRelayRttMs(): List<Long> = synchronized(rtts) { rtts.toList() }

    internal fun setForTest(relayUp: Boolean, validated: Boolean) {
        relayConnected = MutableStateFlow(relayUp)
        this.validated = validated
        synchronized(rtts) { rtts.clear() }
    }
}
