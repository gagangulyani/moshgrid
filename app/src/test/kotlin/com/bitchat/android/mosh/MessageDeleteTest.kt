package com.bitchat.android.mosh

import com.bitchat.android.model.NoisePayload
import com.bitchat.android.model.NoisePayloadType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** MESSAGE_DELETE (0x53, 1.8) and group kind DELETE: "delete my message for everyone" (docs/MOSH_DELETE.md). */
class MessageDeleteTest {
    private val del = MessageDelete(deleteId = "d1", targetId = "t1", atMs = 1_700_000_000_000L)
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun bytes(h: String) = ByteArray(h.length / 2) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    @Test fun `golden vector`() {
        val p = MoshCodec.encode(del)
        assertEquals(NoisePayloadType.MESSAGE_DELETE, p.type)
        assertEquals(0x53u.toUByte(), NoisePayloadType.MESSAGE_DELETE.value)
        assertEquals("01" + "026431" + "027431" + "0000018bcfe56800", hex(p.data))
        assertEquals("53" + "01" + "026431" + "027431" + "0000018bcfe56800", hex(p.encode()))
    }

    @Test fun `round trip`() {
        assertEquals(del, MoshCodec.decode(MoshCodec.encode(del)))
    }

    @Test fun `empty ids, same id twice, zero time, wrong version or trailing bytes are rejected`() {
        fun d(h: String) = MoshCodec.decode(NoisePayload(NoisePayloadType.MESSAGE_DELETE, bytes(h)))
        assertNull(d("01" + "00" + "027431" + "0000018bcfe56800"))
        assertNull(d("01" + "026431" + "00" + "0000018bcfe56800"))
        assertNull(d("01" + "027431" + "027431" + "0000018bcfe56800"))
        assertNull(d("01" + "026431" + "027431" + "0000000000000000"))
        assertNull(d("02" + "026431" + "027431" + "0000018bcfe56800"))
        assertNull(d("01" + "026431" + "027431" + "0000018bcfe56800" + "00"))
        assertNull(d("01" + "026431" + "027431" + "0000018b"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `an id over 64 bytes is refused on encode`() {
        MoshCodec.encode(del.copy(targetId = "x".repeat(65)))
    }

    @Test fun `it is a MoshGrid type`() {
        assertTrue(MoshCodec.isMoshType(NoisePayloadType.MESSAGE_DELETE))
    }

    // Group: kind 2 with the target id as text, under the delete's own message id. 1.7.x phones refuse kind 2 (isValid).
    @Test fun `group delete golden vector`() {
        val g = GroupMessage("g1", "d1", GroupMessage.DELETE, "t1", 1_700_000_000_000L)
        assertEquals(2, GroupMessage.DELETE)
        assertEquals("01" + "026731" + "026431" + "02" + "0002" + "7431" + "0000018bcfe56800", hex(MoshCodec.encode(g).data))
        assertEquals(g, MoshCodec.decode(MoshCodec.encode(g)))
    }

    @Test fun `group delete needs a target id that is not its own id`() {
        fun g(text: String, id: String = "d1") = MoshCodec.decode(MoshCodec.encodeUnchecked(GroupMessage("g1", id, GroupMessage.DELETE, text, 1L)))
        assertNull(g(""))
        assertNull(g("x".repeat(65)))
        assertNull(g("d1"))
        assertEquals("t1", (g("t1") as GroupMessage).text)
    }

    @Test fun `a kind no version knows is still refused`() {
        assertNull(MoshCodec.decode(MoshCodec.encodeUnchecked(GroupMessage("g1", "d1", 3, "t1", 1L))))
    }
}
