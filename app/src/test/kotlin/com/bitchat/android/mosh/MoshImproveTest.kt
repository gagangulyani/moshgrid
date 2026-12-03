package com.bitchat.android.mosh

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class MoshImproveTest {
    private fun prefs() = MoshPrefs(
        RuntimeEnvironment.getApplication().getSharedPreferences("improve-test", Context.MODE_PRIVATE).also { it.edit().clear().commit() })
    private val r = FindResults.Session(0, null).finish(true, 1_000, "1.7.5")

    @Test fun `nothing is kept without a yes`() {
        val p = prefs(); MoshImprove.record(p, r)
        assertTrue(MoshImprove.stored(p).isEmpty())
    }

    @Test fun `after a yes each search is kept`() {
        val p = prefs(); MoshImprove.setOptIn(p, true); MoshImprove.record(p, r); MoshImprove.record(p, r)
        assertEquals(2, MoshImprove.stored(p).size)
    }

    @Test fun `turning it off deletes what was kept`() {
        val p = prefs(); MoshImprove.setOptIn(p, true); MoshImprove.record(p, r)
        MoshImprove.setOptIn(p, false)
        assertTrue(MoshImprove.stored(p).isEmpty())
    }
}
