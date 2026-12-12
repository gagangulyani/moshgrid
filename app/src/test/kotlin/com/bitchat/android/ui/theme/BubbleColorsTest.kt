package com.bitchat.android.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.8 (W5.1): chat bubbles stand out in dark mode, and the text on every bubble meets WCAG 4.5:1. */
class BubbleColorsTest {
    private val schemes = listOf("dark" to DarkBitchatColorScheme, "light" to LightBitchatColorScheme)

    @Test
    fun `contrast ratio matches the WCAG formula`() {
        assertEquals(21.0, contrastRatio(Color.White, Color.Black), 0.01)
        assertEquals(1.0, contrastRatio(Color(0xFF777777), Color(0xFF777777)), 0.001)
        // Same answer whichever colour is passed first.
        assertEquals(contrastRatio(Color(0xFF2A2A2A), Color.Black), contrastRatio(Color.Black, Color(0xFF2A2A2A)), 0.0001)
        assertEquals(1.46, contrastRatio(Color(0xFF2A2A2A), Color.Black), 0.01)
    }

    @Test
    fun `dark bubbles use the plan colours`() {
        assertEquals(Color(0xFF2A2A2A), BubbleColors.of(DarkBitchatColorScheme, isSelf = false))
        assertEquals(Color(0xFF2C3A0E), BubbleColors.of(DarkBitchatColorScheme, isSelf = true))
    }

    @Test
    fun `dark bubbles stand out from the black page more than before`() {
        val page = DarkBitchatColorScheme.background
        // Before 1.8: theirs 1.14:1, mine 1.07:1.
        assertTrue(contrastRatio(BubbleColors.of(DarkBitchatColorScheme, false), page) >= 1.4)
        assertTrue(contrastRatio(BubbleColors.of(DarkBitchatColorScheme, true), page) >= 1.4)
    }

    @Test
    fun `light theirs is unchanged`() {
        assertEquals(LightBitchatColorScheme.surface, BubbleColors.of(LightBitchatColorScheme, isSelf = false))
    }

    @Test
    fun `body text, time and links meet 4_5 to 1 on every bubble in both themes`() {
        for ((name, cs) in schemes) for (mine in listOf(true, false)) {
            val bubble = BubbleColors.of(cs, mine)
            for ((what, text) in listOf("body" to cs.onSurface, "time" to BubbleColors.time(cs), "link" to cs.secondary)) {
                val ratio = contrastRatio(text, bubble)
                assertTrue("$name ${if (mine) "mine" else "theirs"} $what: $ratio", ratio >= 4.5)
            }
        }
    }

    @Test
    fun `every friend's name is readable on their bubble in both themes`() {
        // Many ids, so every hue comes up.
        for ((cs, palette) in listOf(DarkBitchatColorScheme to DarkBitchatPalette, LightBitchatColorScheme to LightBitchatPalette)) {
            val bubble = BubbleColors.of(cs, isSelf = false)
            val worst = (0 until 5000).minOf { contrastRatio(colorForPeer(com.bitchat.android.ui.PeerIdentity.mesh("peer$it"), palette), bubble) }
            assertTrue("worst $worst", worst >= 4.5)
        }
    }
}
