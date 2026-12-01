package com.bitchat.android.mosh

import com.bitchat.android.model.NoisePayloadType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FriendHealTest {
    private var now = 1_700_000_000_000L
    private val saved = HashMap<String, Long>()
    private val heal = FriendHeal(object : FriendHeal.Store {
        override fun removedAt(key: String) = saved[key]
        override fun setRemovedAt(key: String, atMs: Long) { saved[key] = atMs }
        override fun clear() = saved.clear()
    }) { now }

    @Test fun `erase everything forgets who removed me`() {
        heal.onRemovedMe(bob, now - 30_000)
        heal.wipe()
        assertTrue(saved.isEmpty())
    }
    private val bob = "b".repeat(64)

    private fun ok(status: FriendStatus = FriendStatus.WAITING_FOR_THEM, proven: Boolean = true,
                   type: NoisePayloadType = NoisePayloadType.LOCATION, madeAt: Long = now) =
        heal.shouldHeal(bob, status, proven, type, madeAt)

    @Test fun `a fresh location over a live session from someone I added means they added me back`() {
        assertTrue(ok())
        assertTrue(ok(type = NoisePayloadType.HELP))
        assertTrue(ok(type = NoisePayloadType.MEETING_POINT))
    }

    @Test fun `only people I added, never strangers or friends already mutual`() {
        assertFalse(ok(status = FriendStatus.NOT_FRIEND))
        assertFalse(ok(status = FriendStatus.FRIEND))
    }

    @Test fun `only over Bluetooth or Wi-Fi Aware, where the key is proven`() {
        assertFalse(ok(proven = false))
    }

    @Test fun `rings and group messages never heal`() {
        for (t in listOf(NoisePayloadType.RING, NoisePayloadType.GROUP_MESSAGE, NoisePayloadType.GROUP_ROSTER,
                         NoisePayloadType.FIND_FLASH, NoisePayloadType.PROFILE_PHOTO)) assertFalse(t.name, ok(type = t))
    }

    @Test fun `an old payload never heals`() {
        assertFalse(ok(madeAt = now - 3 * 60_000))
    }

    @Test fun `a payload made before they removed me never heals`() {
        heal.onRemovedMe(bob, now - 30_000)
        assertFalse(ok(madeAt = now - 60_000))
        assertTrue(ok(madeAt = now - 10_000))
    }

    @Test fun `a favourite note counts only for the key that signed it`() {
        assertEquals("npubSIGNER", FriendHeal.trustedNpub(claimed = "npubOTHER", signer = "npubSIGNER"))
        assertEquals("npubSIGNER", FriendHeal.trustedNpub(claimed = null, signer = "npubSIGNER"))
        assertNull(FriendHeal.trustedNpub(claimed = "npubOTHER", signer = null))
    }
}
