package com.bitchat.android.ui.mosh

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StillMissingTest {
    private val fine = "android.permission.ACCESS_FINE_LOCATION"
    private val coarse = "android.permission.ACCESS_COARSE_LOCATION"

    @Test fun approximate_is_not_a_yes_to_precise() {
        assertTrue(stillMissing(mapOf(fine to false, coarse to true)))
        assertFalse(stillMissing(mapOf(fine to true, coarse to true)))
    }

    @Test fun one_refused_among_allowed_ones_is_missing() {
        assertTrue(stillMissing(mapOf("android.permission.BLUETOOTH_SCAN" to false, fine to true, coarse to true)))
        assertFalse(stillMissing(emptyMap()))
    }
}
