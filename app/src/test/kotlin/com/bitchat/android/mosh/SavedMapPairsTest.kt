package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedMapPairsTest {
    @Test
    fun `a saved map's label round-trips`() {
        val m = SavedMapPairs.decode(SavedMapPairs.encode("Main stage", 1_700_000_000_000L))!!
        assertEquals("Main stage", m.name)
        assertEquals(1_700_000_000_000L, m.at)
        assertNull(m.lightOf)
    }

    @Test
    fun `a light copy names the map it belongs to`() {
        val m = SavedMapPairs.decode(SavedMapPairs.encode("Main stage", 5L, lightOf = 42L))!!
        assertEquals(42L, m.lightOf)
    }

    @Test
    fun `maps saved before light copies read as plain maps`() {
        val m = SavedMapPairs.decode("""{"name":"Camp","at":7}""".toByteArray())!!
        assertEquals("Camp", m.name)
        assertNull(m.lightOf)
    }

    @Test
    fun `broken labels read as nothing`() {
        assertNull(SavedMapPairs.decode("not json".toByteArray()))
    }

    @Test
    fun `a light copy whose map was deleted is left over`() {
        assertEquals(setOf(11L), SavedMapPairs.orphans(maps = setOf(1L), lightOf = mapOf(10L to 1L, 11L to 9L)))
    }

    @Test
    fun `light offline only where a finished light copy covers the point`() {
        val box = GeoBox(0.49, 0.24, 0.51, 0.26)
        assertTrue(SavedMapPairs.lightCovers(listOf(box to true), 0.5, 0.25))
        assertFalse(SavedMapPairs.lightCovers(listOf(box to false), 0.5, 0.25))
        assertFalse(SavedMapPairs.lightCovers(listOf(box to true), 0.6, 0.25))
    }

    @Test
    fun `maps saved now are marked as using the planet latest tiles`() {
        assertTrue(SavedMapPairs.decode(SavedMapPairs.encode("Camp", 7L))!!.latest)
        assertTrue(SavedMapPairs.decode(SavedMapPairs.encode("Camp", 7L, lightOf = 3L))!!.latest)
    }

    @Test
    fun `maps saved before 1_8 need an update - their tiles sit under a dated folder`() {
        assertFalse(SavedMapPairs.decode("""{"name":"Camp","at":7}""".toByteArray())!!.latest)
        assertFalse(SavedMapPairs.decode("""{"name":"Camp","at":7,"light_of":3}""".toByteArray())!!.latest)
    }

    @Test
    fun `a city part keeps its number and the whole city area`() {
        val area = GeoBox(0.3, 0.05, 0.7, 0.45)
        val m = SavedMapPairs.decode(SavedMapPairs.encode("Alpha", 7L, part = SavedMapPairs.Part(2, 3, area)))!!
        assertEquals(SavedMapPairs.Part(2, 3, area), m.part)
        assertTrue(m.latest)
        assertNull(SavedMapPairs.decode(SavedMapPairs.encode("Camp", 7L))!!.part)
        // A broken part reads as a plain map.
        assertNull(SavedMapPairs.decode("""{"name":"Camp","at":7,"part":2,"parts":3,"area":[1,2]}""".toByteArray())!!.part)
    }
}
