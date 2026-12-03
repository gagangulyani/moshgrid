package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Help improve MoshGrid" (1.7.5): one search's result, worked out on the phone, in buckets. Never a
 * place, a path, a name or a time of day.
 */
class FindResultsTest {
    private fun session(startMs: Long = 0, locationAgeMs: Long? = 30_000) = FindResults.Session(startMs, locationAgeMs)

    @Test fun `a search that ends with Found records found, how long and how close it got`() {
        val s = session()
        s.onBand(SignalBand.NEARBY); s.onBand(SignalBand.VERY_CLOSE); s.onBand(SignalBand.CLOSE)
        val r = s.finish(found = true, endMs = 150_000, version = "1.7.5")
        assertEquals("found", r.outcome)
        assertEquals("1-3 min", r.duration)
        assertEquals("next to you", r.closest)
        assertEquals("under 1 min", r.locationAge)
    }

    @Test fun `leaving the page without Found is stopped`() {
        assertEquals("stopped", session().finish(found = false, endMs = 10_000, version = "1.7.5").outcome)
    }

    @Test fun `durations and location ages fall in coarse buckets`() {
        assertEquals("under 1 min", FindResults.minutes(59_000))
        assertEquals("3-10 min", FindResults.minutes(9 * 60_000L))
        assertEquals("10 min or more", FindResults.minutes(40 * 60_000L))
        assertEquals("none", FindResults.age(null))
        assertEquals("10 min or more", FindResults.age(11 * 60_000L))
    }

    @Test fun `light up is recorded as asked and how it was answered`() {
        val s = session()
        s.onLight(MoshFlash.OutState.ASKING); s.onLight(MoshFlash.OutState.FLASHING)
        val r = s.finish(true, 1_000, "1.7.5")
        assertTrue(r.lightAsked); assertEquals("lit up", r.lightAnswer)
        val n = session().also { it.onLight(MoshFlash.OutState.ASKING); it.onLight(MoshFlash.OutState.NOT_NOW) }.finish(false, 1_000, "1.7.5")
        assertEquals("not now", n.lightAnswer)
        val none = session().finish(false, 1_000, "1.7.5")
        assertFalse(none.lightAsked); assertEquals("not asked", none.lightAnswer)
    }

    @Test fun `no Bluetooth signal at all is recorded as such`() {
        assertEquals("no signal", session().finish(false, 1_000, "1.7.5").closest)
    }

    @Test fun `a result reads back from its stored line, and junk reads as nothing`() {
        val r = session().also { it.onBand(SignalBand.CLOSE) }.finish(true, 200_000, "1.7.5")
        assertEquals(r, FindResults.Result.parse(r.line()))
        assertNull(FindResults.Result.parse("found|x"))
    }

    @Test fun `the book keeps the newest 50`() {
        val book = FindResults.Book()
        repeat(60) { book.add(session().finish(it % 2 == 0, 1_000, "1.7.$it")) }
        assertEquals(50, book.all().size)
        assertEquals("1.7.59", book.all().last().version)
    }

    @Test fun `the stored line holds no times of day or ids`() {
        val line = session(startMs = 1_764_000_000_000).finish(true, 1_764_000_090_000, "1.7.5").line()
        assertFalse(line.contains("1764"))
    }
}
