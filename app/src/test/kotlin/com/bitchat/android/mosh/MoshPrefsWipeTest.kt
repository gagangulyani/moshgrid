package com.bitchat.android.mosh

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Every key added in 1.9 lives in MoshPrefs, so Erase everything and the panic wipe clear it. */
@RunWith(RobolectricTestRunner::class)
class MoshPrefsWipeTest {
    private fun prefs() = MoshPrefs(
        RuntimeEnvironment.getApplication().getSharedPreferences("mosh-wipe-test", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
    )

    @Test fun `meet_audience is wiped`() {
        val p = prefs()
        p.meetAudience = setOf("pBen", "pJo")
        assertEquals(setOf("pBen", "pJo"), p.meetAudience)
        p.meetAudience = null
        assertNull(p.meetAudience)
        p.meetAudience = setOf("pBen")
        p.clear()
        assertNull(p.meetAudience)
    }

    @Test fun `auto_gig_day and auto_gig_used_ms are wiped`() {
        val p = prefs()
        p.autoGigDay = 20_000L; p.autoGigUsedMs = 3_600_000L
        assertEquals(20_000L, p.autoGigDay); assertEquals(3_600_000L, p.autoGigUsedMs)
        p.clear()
        assertEquals(Long.MIN_VALUE, p.autoGigDay); assertEquals(0L, p.autoGigUsedMs)
    }

    @Test fun `share_until_ms is wiped`() {
        val p = prefs()
        p.shareUntilMs = 1_800_000_000_000L
        assertEquals(1_800_000_000_000L, p.shareUntilMs)
        p.clear()
        assertEquals(0L, p.shareUntilMs)
    }

    @Test fun `nearby_watch is wiped, and one friend can be taken out`() {
        val p = prefs()
        assertEquals(emptySet<String>(), p.nearbyWatch)
        p.setNearbyWatch("aa11", true); p.setNearbyWatch("bb22", true)
        assertEquals(setOf("aa11", "bb22"), p.nearbyWatch)
        p.setNearbyWatch("AA11", false)                                // keys compare without case
        assertEquals(setOf("bb22"), p.nearbyWatch)
        p.clear()
        assertEquals(emptySet<String>(), p.nearbyWatch)
    }

    @Test fun `looking_for is wiped and survives a reload`() {
        val p = prefs()
        val on = LookingFor.encode(mapOf("a1".repeat(32) to LookingFor.Entry(1_000L, 1_000L)))
        p.lookingFor = on
        assertEquals(on, MoshPrefs(RuntimeEnvironment.getApplication().getSharedPreferences("mosh-wipe-test", Context.MODE_PRIVATE)).lookingFor)
        p.clear()
        assertEquals(emptySet<String>(), p.lookingFor)
    }
}
