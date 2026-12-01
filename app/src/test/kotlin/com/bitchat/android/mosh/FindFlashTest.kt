package com.bitchat.android.mosh

import com.bitchat.android.model.NoisePayload
import com.bitchat.android.model.NoisePayloadType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FindFlashTest {
    private val ask = FindFlash("f1", FindFlash.ASK, FindFlash.PINK, 1_700_000_000_000L)
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun bytes(h: String) = ByteArray(h.length / 2) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    @Test fun `golden vector`() {
        val p = MoshCodec.encode(ask)
        assertEquals(NoisePayloadType.FIND_FLASH, p.type)
        assertEquals(0x51u.toUByte(), NoisePayloadType.FIND_FLASH.value)
        assertEquals("01" + "02" + "6631" + "00" + "00ff2d55" + "0000018bcfe56800", hex(p.data))
    }

    @Test fun `round trip`() {
        listOf(FindFlash.ASK, FindFlash.FLASHING, FindFlash.STOP, FindFlash.NOT_NOW).forEach { k ->
            val f = ask.copy(kind = k, color = FindFlash.GREEN)
            assertEquals(f, MoshCodec.decode(MoshCodec.encode(f)))
        }
    }

    @Test fun `unknown kind is rejected`() {
        assertNull(MoshCodec.decode(NoisePayload(NoisePayloadType.FIND_FLASH, bytes("0102663104" + "00ff2d55" + "0000018bcfe56800"))))
    }

    @Test fun `colour outside the palette is rejected`() {
        assertNull(MoshCodec.decode(NoisePayload(NoisePayloadType.FIND_FLASH, bytes("0102663100" + "00123456" + "0000018bcfe56800"))))
    }

    @Test fun `a stop or not-now may carry no colour`() {
        listOf(FindFlash.STOP, FindFlash.NOT_NOW).forEach { k ->
            val f = ask.copy(kind = k, color = 0)
            assertEquals(f, MoshCodec.decode(MoshCodec.encode(f)))
        }
        assertNull(MoshCodec.decode(NoisePayload(NoisePayloadType.FIND_FLASH, bytes("0102663101" + "00000000" + "0000018bcfe56800"))))
    }

    @Test fun `trailing bytes are rejected`() {
        assertNull(MoshCodec.decode(NoisePayload(NoisePayloadType.FIND_FLASH, bytes("0102663100" + "00ff2d55" + "0000018bcfe56800" + "00"))))
    }

    @Test fun `FIND_FLASH is a MoshGrid type`() {
        assertTrue(MoshCodec.isMoshType(NoisePayloadType.FIND_FLASH))
    }

    @Test fun `a stranger's flash ask is dropped`() {
        val nobody = object : FriendRegistry {
            override fun status(peerID: String) = FriendStatus.NOT_FRIEND
            override fun friends() = emptyList<Friend>()
            override fun displayName(peerID: String): String? = null
        }
        var got: MoshPayload? = null
        assertFalse(MoshInbox.receive("aaaabbbbccccdddd", MoshCodec.encode(ask), nobody) { _, p -> got = p })
        assertNull(got)
    }
}
