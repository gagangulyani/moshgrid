package com.bitchat.android.ui.mosh

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class FriendColourContrastTest {
    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    @Test fun words_on_every_friend_colour_are_readable() {
        MoshColors.Avatars.forEach { c -> assertTrue("$c ${contrast(c, onFriendColour(c))}", contrast(c, onFriendColour(c)) >= 4.5f) }
        assertTrue(contrast(Color(0xFFFF8A80), Color(0xFF111111)) >= 4.5f)
    }
}
