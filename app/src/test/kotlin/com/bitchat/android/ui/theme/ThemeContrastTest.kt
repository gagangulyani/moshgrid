package com.bitchat.android.ui.theme

import androidx.compose.ui.graphics.Color
import com.bitchat.android.ui.mosh.MoshColors
import org.junit.Assert.assertTrue
import org.junit.Test

/** WCAG 2.2: text 4.5:1, the edge of a button 3:1, in both themes. */
class ThemeContrastTest {
    private val schemes = listOf("dark" to DarkBitchatColorScheme, "light" to LightBitchatColorScheme)

    private fun check(what: String, a: Color, b: Color, min: Double) {
        val r = contrastRatio(a, b)
        assertTrue("$what is %.2f:1, needs $min".format(r), r >= min)
    }

    @Test fun `words are readable on the page, on cards and on raised cards`() {
        for ((name, cs) in schemes) for ((where, bg) in listOf("page" to cs.background, "card" to cs.surface, "raised" to cs.surfaceVariant))
            for ((ink, color) in listOf("text" to cs.onSurface, "grey" to cs.onSurfaceVariant, "primary" to cs.primary, "secondary" to cs.secondary, "error" to cs.error))
                check("$name $ink on $where", color, bg, 4.5)
    }

    @Test fun `words on filled buttons are readable`() {
        for ((name, cs) in schemes) {
            check("$name primary button", cs.onPrimary, cs.primary, 4.5)
            check("$name unread count", cs.onSecondary, cs.secondary, 4.5)
        }
        check("white on the Alert red", Color.White, MoshColors.Red, 4.5)
    }

    @Test fun `outlined buttons can be seen`() {
        for ((name, cs) in schemes) for (bg in listOf(cs.background, cs.surface)) check("$name outline", cs.outline, bg, 3.0)
    }
}
