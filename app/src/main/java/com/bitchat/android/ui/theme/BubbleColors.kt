package com.bitchat.android.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.pow

/** MoshGrid chat bubbles: 1:1 and group text, photo, voice and file cards all take their fill from here. */
object BubbleColors {
    /**
     * 1.8: on the black page the old fills (surface #141414, a 16% lime tint) were 1.14:1 and 1.07:1, so bubbles
     * hardly showed. Theirs is now #2A2A2A in dark mode; mine is the lime container in both themes (dark #2C3A0E;
     * light #E6FFB0, because links on the old light tint were 4.0:1). Light theirs is unchanged.
     */
    val DarkTheirs = Color(0xFF2A2A2A)

    fun of(scheme: ColorScheme, isSelf: Boolean): Color = when {
        isSelf -> scheme.primaryContainer
        scheme.background.luminance() < 0.5f -> DarkTheirs
        else -> scheme.surface
    }

    /** The time inside a bubble (was 70% grey: 2-2.7:1). */
    fun time(scheme: ColorScheme): Color = scheme.onSurfaceVariant
}

/** WCAG 2 contrast ratio between two opaque colours: 1 (same) to 21 (black on white). */
fun contrastRatio(a: Color, b: Color): Double {
    fun channel(c: Float): Double = if (c <= 0.04045f) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    fun lum(c: Color): Double = 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
    val (hi, lo) = listOf(lum(a), lum(b)).sortedDescending()
    return (hi + 0.05) / (lo + 0.05)
}
