package com.bitchat.android.mosh

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.ZoneId
import java.time.ZonedDateTime

/** "Until 06:00" on Who can see me (1.9, board WhoSees). Synthetic times and places only. */
@RunWith(RobolectricTestRunner::class)
class ShareUntilTest {
    private val zone = ZoneId.of("Europe/Amsterdam")
    private fun at(day: Int, h: Int, m: Int = 0) = ZonedDateTime.of(2026, 12, day, h, m, 0, 0, zone).toInstant().toEpochMilli()
    private fun prefs() = MoshPrefs(
        RuntimeEnvironment.getApplication().getSharedPreferences("share-until-test", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
    )

    @Test fun `before midnight it is 06 00 the next morning`() = assertEquals(at(25, 6), ShareUntil.nextSix(at(24, 21, 30), zone))

    @Test fun `after midnight it is 06 00 the same morning`() = assertEquals(at(25, 6), ShareUntil.nextSix(at(25, 2, 15), zone))

    @Test fun `at or after 06 00 it is the next day`() {
        assertEquals(at(26, 6), ShareUntil.nextSix(at(25, 6), zone))
        assertEquals(at(26, 6), ShareUntil.nextSix(at(25, 7), zone))
    }

    @Test fun `sharing stops at the time, and only sharing`() {
        val p = prefs()
        ShareUntil.untilSix(p, at(24, 21, 30), zone)
        assertTrue(p.shareLocation); assertEquals(at(25, 6), p.shareUntilMs)
        p.bluetooth = true; p.internet = true
        assertFalse(ShareUntil.check(p, at(25, 5, 59)))
        assertTrue(p.shareLocation)
        assertTrue(ShareUntil.check(p, at(25, 6)))
        assertFalse(p.shareLocation)
        assertEquals(0L, p.shareUntilMs)
        assertTrue(p.bluetooth && p.internet)
        // Once done, later checks change nothing: turned on again by hand, it stays on.
        p.shareLocation = true
        assertFalse(ShareUntil.check(p, at(25, 9)))
        assertTrue(p.shareLocation)
    }

    @Test fun `until I stop clears the time`() {
        val p = prefs()
        ShareUntil.untilSix(p, at(24, 21, 30), zone)
        ShareUntil.untilIStop(p)
        assertEquals(0L, p.shareUntilMs)
        assertFalse(ShareUntil.check(p, at(26, 6)))
        assertTrue(p.shareLocation)
    }

    @Test fun `turning sharing off by hand clears the time`() {
        val p = prefs()
        ShareUntil.untilSix(p, at(24, 21, 30), zone)
        ShareUntil.setSharing(p, false)
        assertFalse(p.shareLocation); assertEquals(0L, p.shareUntilMs)
    }

    @Test fun `the time reads as on the board`() = assertEquals("Until 06:00", ShareUntil.label())

    @Test fun `after the deadline a fix still goes to a seeker I stay put for, not to friends`() {
        val p = prefs()
        ShareUntil.untilSix(p, at(24, 21, 30), zone)
        ShareUntil.check(p, at(25, 6, 1))
        val r = LocationSharer.routes(p.shareLocation, seekers = listOf("pJo"), finding = listOf("pSam"), paused = emptySet())
        assertEquals(setOf("pJo"), r.direct)
        assertFalse(r.friends)
        // While sharing is on, a friend I'm finding gets it too, unless paused.
        val on = LocationSharer.routes(true, seekers = listOf("pJo"), finding = listOf("pSam", "pKai"), paused = setOf("pKai"))
        assertEquals(setOf("pJo", "pSam"), on.direct)
        assertTrue(on.friends)
    }

    @Test fun `after the deadline a fix still updates my own position, and a Help raised then carries it`() {
        val p = prefs()
        ShareUntil.untilSix(p, at(24, 21, 30), zone)
        ShareUntil.check(p, at(25, 6, 1))
        val fix = android.location.Location("gps").apply { latitude = 0.5; longitude = 0.25; accuracy = 5f; time = System.currentTimeMillis() }
        LocationSharer(RuntimeEnvironment.getApplication()).onLocationChanged(fix)
        assertEquals(0.5, MoshRuntime.myLocation.value!!.lat, 1e-9)
        val sent = mutableListOf<MoshPayload>()
        HelpRepeater({ 0L }, { MoshRuntime.myLocation.value }, { sent += it; emptyMap() }).raise("")
        val help = sent.single() as HelpAlert
        assertEquals(0.5, help.lat, 1e-9); assertEquals(0.25, help.lon, 1e-9)
    }
}
