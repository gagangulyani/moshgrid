package com.bitchat.android.util

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Fingerprints and packet ids built from this string are compared across phones, so the fast
 * encoder must give exactly the text the old per-byte format gave.
 */
class ByteArrayHexTest {

    @Test
    fun `every byte value encodes like the old per-byte format`() {
        val all = ByteArray(256) { it.toByte() }
        val expected = all.joinToString("") { "%02x".format(it) }
        assertEquals(expected, all.toHexString())
        assertEquals(512, all.toHexString().length)
    }

    @Test
    fun `empty array gives empty string`() {
        assertEquals("", ByteArray(0).toHexString())
    }

    @Test
    fun `wrapper and extension agree`() {
        val bytes = byteArrayOf(0x00, 0x7f, 0x80.toByte(), 0xff.toByte())
        assertEquals("007f80ff", bytes.toHexString())
        assertEquals("007f80ff", ByteArrayWrapper(bytes).toHexString())
    }
}
