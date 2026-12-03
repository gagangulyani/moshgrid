package com.bitchat.android.mosh

import org.robolectric.RuntimeEnvironment
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MoshPrefsTest {
    private fun prefs() = MoshPrefs(
        RuntimeEnvironment.getApplication().getSharedPreferences("mosh-test", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
    )

    @Test
    fun defaults_are_bluetooth_and_internet_on_and_nothing_shared_until_asked() {
        val p = prefs()
        assertTrue(p.bluetooth); assertTrue(p.internet); assertTrue(p.shareLocation)
        // 1.7.5: crash reports and "Help improve MoshGrid" are an explicit yes (Indian DPDP consent rules).
        assertFalse(p.monitoringOptIn); assertFalse(p.improveOptIn)
        assertFalse(p.offlineOnly)
    }

    @Test
    fun internet_off_blocks_nostr_and_sentry() {
        val p = prefs(); p.internet = false; p.monitoringOptIn = true
        assertTrue(p.offlineOnly)
        assertFalse(nostrAllowed(p)); assertFalse(sentryAllowed(p))
    }

    @Test
    fun sentry_waits_for_setup_and_stops_when_switched_off() {
        val p = prefs()
        // Nothing is sent before setup ends, and only after a yes.
        p.monitoringOptIn = true
        assertFalse(sentryAllowed(p))
        p.onboardingDone = true
        assertTrue(sentryAllowed(p))
        p.monitoringOptIn = false
        assertFalse(sentryAllowed(p))
    }

    @Test
    fun paused_friends_round_trip() {
        val p = prefs()
        p.setPaused("a", true); p.setPaused("b", true); p.setPaused("a", false)
        assertEquals(setOf("b"), p.pausedFriends)
    }

    @Test
    fun find_results_are_kept_on_the_phone_newest_last() {
        val p = prefs()
        assertTrue(p.findResultLines.isEmpty())
        p.findResultLines = listOf("a", "b")
        assertEquals(listOf("a", "b"), p.findResultLines)
    }
}
