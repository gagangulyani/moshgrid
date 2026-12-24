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
}
