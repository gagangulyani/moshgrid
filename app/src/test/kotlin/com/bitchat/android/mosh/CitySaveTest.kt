package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * W7.3 "Save a city". Synthetic boxes and cities only (centred on 0.5, 0.25, or that longitude at other latitudes).
 *
 * OpenFreeMap's terms per download: at most 3,000 tiles and 50 MB. A part is at most [CitySave.PART_TILES] = 666
 * tiles (z0-14), estimated at 60 KB a tile (London measured 99 MB / 1,707 tiles = 58 KB) = 40 MB, so a part stays
 * under both caps with room for dense cities; task 10's 50 MB stop is the backstop.
 */
class CitySaveTest {
    private fun cells(area: GeoBox) = CitySave.parts(area)!!

    @Test fun a_part_stays_inside_openfreemaps_caps() {
        assertEquals(666L, CitySave.PART_TILES)
        assertTrue(CitySave.PART_TILES <= OfflineMapMath.MAX_TILES)
        assertTrue(CitySave.PART_TILES <= 3_000L)
        assertTrue(CitySave.PART_TILES * CitySave.EST_BYTES_PER_TILE <= 40_000_000L)
        assertTrue(CitySave.PART_TILES * CitySave.EST_BYTES_PER_TILE < OfflineMapMath.MAX_BYTES)
    }

    @Test fun a_50_km_city_near_the_equator_is_one_part() {
        // 25 km each way around 0.5, 0.25: 648 tiles z0-14, about 39 MB.
        val area = CitySave.boxAround(0.5, 0.25, 25.0)
        assertEquals(648L, OfflineMapMath.tileCount(area))
        assertEquals(listOf(area), cells(area))
        assertEquals(38_880_000L, CitySave.estimateBytes(area))
    }

    @Test fun a_50_km_city_at_london_latitude_splits_into_parts_each_inside_the_caps() {
        // 25 km each way at latitude 51.5: 1,583 tiles z0-14, about 95 MB: over 50 MB, so more than one download.
        val area = CitySave.boxAround(51.5, 0.25, 25.0)
        assertEquals(1_583L, OfflineMapMath.tileCount(area))
        val parts = cells(area)
        // Three bands north to south: 576 + 595 + 586 tiles (low zooms repeat in each), about 35 + 36 + 35 MB.
        assertEquals(listOf(576L, 595L, 586L), parts.map { OfflineMapMath.tileCount(it) })
        parts.forEach { p ->
            val t = OfflineMapMath.tileCount(p)
            assertTrue("part has $t tiles", t <= CitySave.PART_TILES)
            assertTrue(t * CitySave.EST_BYTES_PER_TILE <= 40_000_000L)
            assertTrue(OfflineMapMath.fits(p))
        }
        // The parts cover the whole area with no gaps.
        assertEquals(area.south, parts.minOf { it.south }, 1e-9)
        assertEquals(area.north, parts.maxOf { it.north }, 1e-9)
        assertEquals(area.west, parts.minOf { it.west }, 1e-9)
        assertEquals(area.east, parts.maxOf { it.east }, 1e-9)
        val areaDeg = (area.north - area.south) * (area.east - area.west)
        assertEquals(areaDeg, parts.sumOf { (it.north - it.south) * (it.east - it.west) }, 1e-9)
    }

    @Test fun the_split_is_the_same_every_time_so_part_2_can_be_found_later() {
        val area = CitySave.boxAround(51.5, 0.25, 25.0)
        assertEquals(CitySave.parts(area), CitySave.parts(area.copy()))
    }

    @Test fun an_area_needing_more_than_six_parts_is_refused_and_a_city_shrinks_to_fit() {
        // 25 km each way at latitude 70: 5,072 tiles, needs more than 6 parts.
        val far = CitySave.boxAround(70.0, 0.25, 25.0)
        assertEquals(5_072L, OfflineMapMath.tileCount(far))
        assertNull(CitySave.parts(far))
        val city = CitySave.City("Polar", 70.0, 0.25, 20_000_000)
        val area = CitySave.cityArea(city)
        val parts = CitySave.parts(area)
        assertNotNull(parts)
        parts!!
        assertTrue(parts.size <= CitySave.MAX_PARTS)
        assertTrue(parts.all { OfflineMapMath.tileCount(it) <= CitySave.PART_TILES })
        assertTrue((70.0 to 0.25) in area)
    }

    @Test fun city_size_grows_with_population() {
        assertEquals(6.0, CitySave.radiusKm(50_000), 0.01)
        assertEquals(16.0, CitySave.radiusKm(4_000_000), 0.01)
        assertEquals(25.0, CitySave.radiusKm(20_000_000), 0.01)
    }

    @Test fun around_me_is_a_square_of_the_chosen_distance_each_way() {
        val b = CitySave.boxAround(0.5, 0.25, 10.0)
        val (w, h) = b.sizeKm()
        assertEquals(20.0, w, 0.1)
        assertEquals(20.0, h, 0.1)
        assertTrue((0.5 to 0.25) in b)
    }

    private fun map(id: Long, part: Int?, of: Int = 3, area: GeoBox = GeoBox(0.0, 0.0, 1.0, 1.0), percent: Int? = null,
                    downloading: Boolean = false, bytes: Long = 1_000_000) =
        SavedMap(id, "Alpha", 1L, area, bytes, percent, downloading, part = part?.let { SavedMapPairs.Part(it, of, area) })

    @Test fun the_next_part_is_offered_once_a_part_finishes_and_only_if_not_saved_yet() {
        assertEquals(mapOf(1L to 2), CitySave.nextParts(listOf(map(1, 1))))
        assertEquals(mapOf(2L to 3), CitySave.nextParts(listOf(map(1, 1), map(2, 2))))
        assertEquals(emptyMap<Long, Int>(), CitySave.nextParts(listOf(map(1, 1), map(2, 2), map(3, 3))))
        // Still saving: not yet (each download is started by the user, one after the other).
        assertEquals(emptyMap<Long, Int>(), CitySave.nextParts(listOf(map(1, 1, percent = 40, downloading = true))))
        // Stopped part way: Continue comes first.
        assertEquals(emptyMap<Long, Int>(), CitySave.nextParts(listOf(map(1, 1, percent = 40))))
        // Stopped at 50 MB: it can't continue, so the next part is offered.
        assertEquals(mapOf(1L to 2), CitySave.nextParts(listOf(map(1, 1, percent = 90, bytes = 50_000_000))))
        // A plain map, or another city's part 2, doesn't count.
        assertEquals(mapOf(1L to 2), CitySave.nextParts(listOf(map(1, 1), map(2, null), map(3, 2, of = 2, area = GeoBox(2.0, 2.0, 3.0, 3.0)))))
        // Part 2 deleted: part 1 offers it again.
        assertEquals(mapOf(1L to 2), CitySave.nextParts(listOf(map(1, 1), map(3, 3))))
    }

    private val cities = listOf(
        CitySave.City("Alpha", 0.5, 0.25, 1_000_000),
        CitySave.City("Beta Town", 0.9, 0.25, 200_000),
        CitySave.City("Gamma", 5.0, 5.0, 3_000_000),
    )

    @Test fun nearest_cities_come_first() {
        assertEquals(listOf("Alpha", "Beta Town"), CitySave.nearest(cities, 0.6, 0.25, 2).map { it.name })
    }

    @Test fun search_matches_word_starts_ignoring_case_biggest_first() {
        assertEquals(listOf("Beta Town"), CitySave.search(cities, "town").map { it.name })
        assertEquals(listOf("Alpha"), CitySave.search(cities, "AL").map { it.name })
        val bays = listOf(CitySave.City("Bay Small", 0.0, 0.0, 200_000), CitySave.City("Big Bay", 0.0, 0.0, 3_000_000))
        assertEquals(listOf("Big Bay", "Bay Small"), CitySave.search(bays, "bay").map { it.name })
        assertEquals(emptyList<String>(), CitySave.search(cities, " ").map { it.name })
        assertEquals(emptyList<String>(), CitySave.search(cities, "zz").map { it.name })
    }

    @Test fun the_bundled_city_list_parses() {
        val json = """{"cities":[{"n":"Alpha","r":2,"cap":0,"mega":0,"pop":75000,"lon":0.25,"lat":0.5},{"n":"Bad"}]}"""
        assertEquals(listOf(CitySave.City("Alpha", 0.5, 0.25, 75_000)), CitySave.parseCities(json))
    }
}
