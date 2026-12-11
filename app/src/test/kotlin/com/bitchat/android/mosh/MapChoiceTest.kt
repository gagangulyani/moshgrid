package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapChoiceTest {
    private val here = GeoBox(0.49, 0.24, 0.51, 0.26)
    private val other = GeoBox(10.0, 10.0, 10.1, 10.1)
    private fun map(box: GeoBox, at: Long = 1L, percent: Int? = null, bytes: Long = 1_000_000L, latest: Boolean = true) =
        SavedMap(at, "m$at", at, box, bytes, percent, downloading = false, latest = latest)

    @Test
    fun `a finished saved map draws offline wherever the camera is, not only around a pin`() {
        assertTrue(MapChoice.streetMap(venueShown = false, failed = false, internet = false, maps = listOf(map(other))))
        assertFalse(MapChoice.streetMap(venueShown = false, failed = false, internet = false, maps = emptyList()))
        assertTrue(MapChoice.streetMap(venueShown = false, failed = false, internet = true, maps = emptyList()))
        assertFalse(MapChoice.streetMap(venueShown = true, failed = false, internet = true, maps = listOf(map(here))))
        assertFalse(MapChoice.streetMap(venueShown = false, failed = true, internet = true, maps = listOf(map(here))))
    }

    @Test
    fun `a half-saved map doesn't count as saved`() {
        assertFalse(MapChoice.streetMap(venueShown = false, failed = false, internet = false, maps = listOf(map(here, percent = 12))))
        assertFalse(MapChoice.covers(listOf(0.5 to 0.25), listOf(map(here, percent = 12))))
        assertTrue(MapChoice.covers(listOf(0.5 to 0.25), listOf(map(here))))
        assertFalse(MapChoice.covers(listOf(0.5 to 0.25), listOf(map(other))))
    }

    @Test
    fun `with nobody located the map opens on the newest finished saved map`() {
        val maps = listOf(map(here, at = 5L), map(other, at = 9L), map(GeoBox(1.0, 1.0, 1.1, 1.1), at = 20L, percent = 40))
        assertEquals(other, MapChoice.openOn(hasPins = false, maps = maps))
        assertNull(MapChoice.openOn(hasPins = true, maps = maps))
        assertNull(MapChoice.openOn(hasPins = false, maps = emptyList()))
    }

    @Test
    fun `a download stops at OpenFreeMap's 50 MB and isn't offered to continue`() {
        assertTrue(map(here, percent = 70, bytes = OfflineMapMath.MAX_BYTES).atSizeLimit)
        assertFalse(map(here, percent = 70, bytes = OfflineMapMath.MAX_BYTES - 1).atSizeLimit)
        assertFalse(map(here, percent = null, bytes = OfflineMapMath.MAX_BYTES + 5).atSizeLimit)
        assertTrue(MapChoice.overLimit(OfflineMapMath.MAX_BYTES, complete = false))
        assertFalse(MapChoice.overLimit(OfflineMapMath.MAX_BYTES, complete = true))
    }

    @Test
    fun `the tile cap stays inside OpenFreeMap's 3,000 tiles per download`() {
        assertTrue(OfflineMapMath.MAX_TILES <= 3_000)
        assertEquals(50_000_000L, OfflineMapMath.MAX_BYTES)
    }

    @Test
    fun `an old map needs an update`() {
        assertTrue(map(here, latest = false).needsUpdate)
        assertFalse(map(here).needsUpdate)
    }

    @Test
    fun `download errors report their reason as a failure event`() {
        assertEquals("offline_map_connection_error", MapChoice.errorEvent("REASON_CONNECTION"))
        assertEquals("offline_map_not_found_error", MapChoice.errorEvent("REASON_NOT_FOUND"))
        assertEquals("offline_map_other_error", MapChoice.errorEvent("weird reason!"))
        assertTrue(MoshMonitor.isFailure(MapChoice.errorEvent("REASON_SERVER")))
    }

    @Test
    fun `when the live map fails, a finished saved map covering the people or the view is used instead`() {
        val people = listOf(0.5 to 0.25)
        // Covered: falls back to the saved map instead of "No map".
        assertTrue(MapChoice.coversView(people, openOn = null, maps = listOf(map(here))))
        assertTrue(MapChoice.streetMap(venueShown = false, failed = true, internet = true, maps = listOf(map(here)), savedCoversView = true))
        // Nobody located: the map opens on the newest saved map, so that counts as the view.
        assertTrue(MapChoice.coversView(emptyList(), openOn = here, maps = listOf(map(here))))
        // Not covered, half-saved, or the saved map failed too: "No map".
        assertFalse(MapChoice.coversView(people, openOn = null, maps = listOf(map(other))))
        assertFalse(MapChoice.coversView(people, openOn = null, maps = listOf(map(here, percent = 40))))
        assertFalse(MapChoice.streetMap(venueShown = false, failed = true, internet = true, maps = listOf(map(other)), savedCoversView = false))
        assertFalse(MapChoice.streetMap(venueShown = false, failed = true, internet = true, maps = listOf(map(here)),
            savedCoversView = true, savedFailed = true))
        assertFalse(MapChoice.streetMap(venueShown = true, failed = true, internet = true, maps = listOf(map(here)), savedCoversView = true))
    }
}
