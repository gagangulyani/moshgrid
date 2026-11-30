package com.bitchat.android.nostr

import com.bitchat.android.model.NoisePayload
import com.bitchat.android.model.NoisePayloadType
import com.bitchat.android.mosh.MediaChunks
import com.google.gson.Gson
import org.junit.Assert.assertTrue
import org.junit.Test

// Synthetic keys and bytes only (AGENTS.md privacy rules).
class MediaChunkRelaySizeTest {
    @Test fun gift_wrapped_chunk_is_under_60kb() {
        val sender = NostrIdentity.generate(); val recipient = NostrIdentity.generate()
        val rnd = java.util.Random(3)
        val piece = MediaChunks.split("A1B2C3D4-0000-1111-2222-333344445555", ByteArray(MediaChunks.CHUNK_BYTES).also { rnd.nextBytes(it) }, MediaChunks.CHUNK_BYTES).single()
        val payload = NoisePayload(NoisePayloadType.MEDIA_CHUNK, MediaChunks.encode(piece))
        val content = NostrEmbeddedBitChat.encodeMoshPayloadForNostr(payload, "0011223344556677", "8899aabbccddeeff")!!
        val event = NostrProtocol.createPrivateMessage(content, recipient.publicKeyHex, sender).single()
        val size = Gson().toJson(event).toByteArray().size
        assertTrue("gift wrap is $size bytes", size < 60_000)
    }
}
