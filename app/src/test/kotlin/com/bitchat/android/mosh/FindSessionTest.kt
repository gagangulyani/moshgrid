package com.bitchat.android.mosh

import com.bitchat.android.model.NoisePayload
import com.bitchat.android.model.NoisePayloadType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** FIND_SESSION (0x52, 1.7.5): "I'm coming to find you, stay put", the answer, found, stop. */
class FindSessionTest {
    private val start = FindSession("s1", FindSession.START, 1_700_000_000_000L)
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun bytes(h: String) = ByteArray(h.length / 2) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    @Test fun `golden vector`() {
        val p = MoshCodec.encode(start)
        assertEquals(NoisePayloadType.FIND_SESSION, p.type)
        assertEquals(0x52u.toUByte(), NoisePayloadType.FIND_SESSION.value)
        assertEquals("01" + "02" + "7331" + "00" + "0000018bcfe56800", hex(p.data))
    }

    @Test fun `round trip every kind`() {
        (FindSession.START..FindSession.RECEIVED).forEach { k ->
            val s = start.copy(kind = k)
            assertEquals(s, MoshCodec.decode(MoshCodec.encode(s)))
        }
    }

    @Test fun `unknown kind, empty id, zero time or trailing bytes are rejected`() {
        assertNull(MoshCodec.decode(NoisePayload(NoisePayloadType.FIND_SESSION, bytes("01027331" + "06" + "0000018bcfe56800"))))
        assertNull(MoshCodec.decode(NoisePayload(NoisePayloadType.FIND_SESSION, bytes("0100" + "00" + "0000018bcfe56800"))))
        assertNull(MoshCodec.decode(NoisePayload(NoisePayloadType.FIND_SESSION, bytes("01027331" + "00" + "0000000000000000"))))
        assertNull(MoshCodec.decode(NoisePayload(NoisePayloadType.FIND_SESSION, bytes("01027331" + "00" + "0000018bcfe56800" + "00"))))
    }

    // 1.8: the friend's phone says it showed the alert. Kind 5: 1.7.x phones reject it (kind range 0..4) and drop it.
    @Test fun `golden vector for received`() {
        assertEquals("01" + "02" + "7331" + "05" + "0000018bcfe56800", hex(MoshCodec.encode(start.copy(kind = FindSession.RECEIVED)).data))
        assertEquals(5, FindSession.RECEIVED)
    }

    @Test fun `it is a MoshGrid type`() {
        assertEquals(true, MoshCodec.isMoshType(NoisePayloadType.FIND_SESSION))
    }
}
