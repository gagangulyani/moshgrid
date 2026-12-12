package com.bitchat.android.ui.mosh

import com.bitchat.android.noise.NoisePeerIdentity
import com.bitchat.android.services.ContactIdentityResolver
import org.junit.Assert.assertEquals
import org.junit.Test

class ColorKeyTest {
    @Test fun a_person_has_one_colour_in_chats_groups_and_on_the_map() {
        val key = ByteArray(32) { it.toByte() }
        val hex = key.joinToString("") { "%02x".format(it) }
        val peer = NoisePeerIdentity.derivePeerID(key)!!
        assertEquals(peer, colorKey(peer))
        assertEquals(peer, colorKey(hex))
        assertEquals(peer, colorKey("contact_" + ContactIdentityResolver.fingerprintHex(key)))
    }
}
