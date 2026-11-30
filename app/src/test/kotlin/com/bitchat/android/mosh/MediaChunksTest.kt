package com.bitchat.android.mosh

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Synthetic bytes and ids only (AGENTS.md privacy rules).
class MediaChunksTest {
    private var now = 1_000_000L
    private fun payload(n: Int) = ByteArray(n) { (it * 31 + 7).toByte() }

    @Test fun golden() {
        val c = MediaChunk(ByteArray(32) { it.toByte() }, "M1", 1, 3, byteArrayOf(9, 8))
        val hex = MediaChunks.encode(c).joinToString("") { "%02x".format(it) }
        assertEquals("01" + (0 until 32).joinToString("") { "%02x".format(it) } + "02" + "4d31" + "01" + "03" + "0002" + "0908", hex)
        val back = MediaChunks.decode(MediaChunks.encode(c))!!
        assertArrayEquals(c.transferId, back.transferId); assertEquals("M1", back.messageId)
        assertEquals(1, back.index); assertEquals(3, back.count); assertArrayEquals(c.data, back.data)
    }

    @Test fun split_and_assemble_in_any_order() {
        val p = payload(50_000)
        val chunks = MediaChunks.split("M1", p, 20_000)
        assertEquals(3, chunks.size)
        val a = ChunkAssembler { now }
        assertNull(a.add("peer", chunks[2])); assertNull(a.add("peer", chunks[0]))
        assertNull(a.add("peer", chunks[0]))                    // duplicate ignored
        val done = a.add("peer", chunks[1])!!
        assertEquals("M1", done.first); assertArrayEquals(p, done.second)
    }

    @Test fun bad_hash_is_dropped() {
        val chunks = MediaChunks.split("M1", payload(30_000), 20_000)
        val bad = chunks[1].copy(data = chunks[1].data.copyOf().also { it[0] = (it[0] + 1).toByte() })
        val a = ChunkAssembler { now }
        a.add("peer", chunks[0])
        assertNull(a.add("peer", bad))
    }

    @Test fun too_many_or_inconsistent_chunks_are_rejected() {
        assertTrue(MediaChunks.split("M1", payload(9 * 1000), 1000).isEmpty())   // would be 9 > 8
        val c = MediaChunk(ByteArray(32), "M1", 3, 3, byteArrayOf(1))
        assertNull(MediaChunks.decode(MediaChunks.encode(c)))                  // index >= count
        assertNull(MediaChunks.decode(byteArrayOf(1, 2, 3)))                   // cut short
    }

    @Test fun senders_do_not_mix() {
        val chunks = MediaChunks.split("M1", payload(30_000), 20_000)
        val a = ChunkAssembler { now }
        a.add("peerA", chunks[0])
        assertNull(a.add("peerB", chunks[1]))
    }

    @Test fun partial_transfers_expire_after_30_minutes() {
        val chunks = MediaChunks.split("M1", payload(30_000), 20_000)
        val a = ChunkAssembler { now }
        a.add("peer", chunks[0])
        now += 31 * 60_000L; a.sweep()
        assertNull(a.add("peer", chunks[1]))                                    // first half was forgotten
        assertEquals(0, a.bufferedBytes() - chunks[1].data.size)
    }

    @Test fun memory_is_bounded() {
        val a = ChunkAssembler { now }
        repeat(12) { i -> a.add("peer", MediaChunks.split("M$i", payload(150_000 + i), 20_000)[0]) }
        assertTrue(a.transfers() <= ChunkAssembler.MAX_TRANSFERS)
        assertTrue(a.bufferedBytes() <= ChunkAssembler.MAX_BUFFER_BYTES)
    }
}
