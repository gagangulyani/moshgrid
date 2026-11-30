package com.bitchat.android.mosh

import org.junit.Assert.assertFalse
import org.junit.Test

class MoshFeaturesTest {
    @Test
    fun all_non_v1_features_are_off() {
        assertFalse(MoshFeatures.PUBLIC_CHAT)
        // Photos and voice notes: private chats only; no live walkie-talkie.
        assertFalse(MoshFeatures.mediaAllowed(isPrivate = false)); org.junit.Assert.assertTrue(MoshFeatures.mediaAllowed(isPrivate = true))
        assertFalse(MoshFeatures.LIVE_VOICE)
        assertFalse(MoshFeatures.GLOBE); assertFalse(MoshFeatures.LOCATION_NOTES); assertFalse(MoshFeatures.CASHU)
        assertFalse(MoshFeatures.GEOHASH)
        // A stranger's phone in Bluetooth range is not news in a friends-only app.
        assertFalse(MoshFeatures.NEARBY_PEOPLE_ALERT)
    }
}
