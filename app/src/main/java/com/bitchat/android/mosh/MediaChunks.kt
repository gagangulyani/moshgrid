package com.bitchat.android.mosh

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.MessageDigest

/**
 * One piece of a photo or voice note sent over the relay. A relay event holds about 64 KB, and the
 * nested encryption of a private message more than doubles the bytes, so a file travels as a few
 * pieces. [transferId] is the SHA-256 of the whole file packet; [messageId] is the sender's chat
 * message, so the receiver's delivered and read receipts move the sender's ticks.
 * Wire (docs/MOSH_MEDIA.md): u8 version(1) | transferId(32) | u8 len + messageId | u8 index | u8 count | u16 len + data.
 */
data class MediaChunk(val transferId: ByteArray, val messageId: String, val index: Int, val count: Int, val data: ByteArray) {
    override fun equals(other: Any?) = other is MediaChunk && other.transferId.contentEquals(transferId) &&
        other.messageId == messageId && other.index == index && other.count == count && other.data.contentEquals(data)
    override fun hashCode() = transferId.contentHashCode() * 31 + index
}

object MediaChunks {
    const val VERSION = 1
    const val MAX_CHUNKS = 8
    /** Raw bytes per piece; MediaChunkRelaySizeTest proves one gift-wrapped piece stays under 60 KB. */
    const val CHUNK_BYTES = 20_000
    private const val MAX_ID_BYTES = 64

    /** Pieces of [payload] of at most [chunkBytes] each; empty when it would need more than [MAX_CHUNKS]. */
    fun split(messageId: String, payload: ByteArray, chunkBytes: Int): List<MediaChunk> {
        val count = (payload.size + chunkBytes - 1) / chunkBytes
        if (count !in 1..MAX_CHUNKS) return emptyList()
        val id = MessageDigest.getInstance("SHA-256").digest(payload)
        return List(count) { i -> MediaChunk(id, messageId, i, count, payload.copyOfRange(i * chunkBytes, minOf(payload.size, (i + 1) * chunkBytes))) }
    }

    fun encode(c: MediaChunk): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply {
            val id = c.messageId.toByteArray(Charsets.UTF_8)
            writeByte(VERSION); write(c.transferId); writeByte(id.size); write(id)
            writeByte(c.index); writeByte(c.count); writeShort(c.data.size); write(c.data)
            flush()
        }
        return bytes.toByteArray()
    }

    fun decode(b: ByteArray): MediaChunk? = try {
        val input = DataInputStream(b.inputStream())
        if (input.readUnsignedByte() != VERSION) null else {
            val tid = ByteArray(32).also { input.readFully(it) }
            val idLen = input.readUnsignedByte()
            val mid = if (idLen in 1..MAX_ID_BYTES) String(ByteArray(idLen).also { input.readFully(it) }, Charsets.UTF_8) else null
            val index = input.readUnsignedByte(); val count = input.readUnsignedByte()
            val data = ByteArray(input.readUnsignedShort()).also { input.readFully(it) }
            if (mid == null || count !in 1..MAX_CHUNKS || index >= count || input.available() != 0 || data.isEmpty()) null
            else MediaChunk(tid, mid, index, count, data)
        }
    } catch (_: java.io.IOException) {
        null
    }
}

/**
 * Collects pieces per sender and file until all are in, then checks the file's hash.
 * Bounded: [MAX_TRANSFERS] files and [MAX_BUFFER_BYTES] at once (oldest dropped first); a file not
 * complete within [EXPIRE_MS] is forgotten by [sweep].
 */
class ChunkAssembler(private val clock: () -> Long) {
    private class Partial(val count: Int, val messageId: String, val startedMs: Long) {
        val parts = arrayOfNulls<ByteArray>(count)
        val bytes get() = parts.sumOf { it?.size ?: 0 }
    }

    private val partials = LinkedHashMap<String, Partial>()

    @Synchronized
    fun add(from: String, c: MediaChunk): Pair<String, ByteArray>? {
        sweep()
        val key = from + "|" + c.transferId.joinToString("") { "%02x".format(it) }
        val p = partials.getOrPut(key) { Partial(c.count, c.messageId, clock()) }
        if (p.count != c.count || p.messageId != c.messageId || c.index >= p.count) return null
        if (p.parts[c.index] == null) p.parts[c.index] = c.data
        trim()
        if (p.parts.any { it == null }) return null
        partials.remove(key)
        val whole = p.parts.fold(ByteArray(0)) { acc, part -> acc + part!! }
        val hash = MessageDigest.getInstance("SHA-256").digest(whole)
        return if (hash.contentEquals(c.transferId)) p.messageId to whole else null
    }

    @Synchronized
    fun sweep() {
        val now = clock()
        partials.entries.removeAll { now - it.value.startedMs > EXPIRE_MS }
    }

    private fun trim() {
        while (partials.size > MAX_TRANSFERS || bufferedBytes() > MAX_BUFFER_BYTES) {
            val oldest = partials.keys.firstOrNull() ?: return
            partials.remove(oldest)
        }
    }

    @Synchronized fun bufferedBytes(): Int = partials.values.sumOf { it.bytes }
    @Synchronized fun transfers(): Int = partials.size

    companion object {
        const val MAX_TRANSFERS = 8
        const val MAX_BUFFER_BYTES = 1_000_000
        const val EXPIRE_MS = 30 * 60_000L
    }
}
