package com.bitchat.android.mosh

/**
 * The one line under the signal circle on the Finding page. Only the most useful thing shows: a
 * problem, then their light, then "next to you", then the direction, the trend, and what to do.
 */
object CloseRangeHint {
    data class Hint(val text: String, val warn: Boolean = false)

    /** Ask for a slow turn while it can still find a direction: a working compass, none found yet, a usable signal. */
    fun askTurn(compassUsable: Boolean, hasDirection: Boolean, band: SignalBand): Boolean =
        compassUsable && !hasDirection && (band == SignalBand.NEARBY || band == SignalBand.CLOSE || band == SignalBand.VERY_CLOSE)

    fun of(
        name: String, band: SignalBand, trend: String?, pointing: Boolean, askTurn: Boolean,
        light: MoshFlash.OutState?, lightColour: String, noAnswer: Boolean, failed: Boolean,
    ): Hint = when {
        failed -> Hint("Couldn't reach $name. Try again in a moment.", warn = true)
        light == MoshFlash.OutState.ASKING -> Hint(if (noAnswer) "No answer from $name yet." else "Asking $name to light up their phone…")
        light == MoshFlash.OutState.FLASHING -> Hint("$name's phone is lit up $lightColour. Look around.")
        light == MoshFlash.OutState.NOT_NOW -> Hint("$name said not now.")
        light == MoshFlash.OutState.STOPPED -> Hint("$name turned their light off.")
        band == SignalBand.VERY_CLOSE -> Hint("Light up $name's phone to spot them.")
        band == SignalBand.NONE -> Hint("Looking for $name's Bluetooth… walk around.")
        pointing -> Hint("$name is probably this way")
        trend != null -> Hint(trend)
        askTurn -> Hint("Walk a few steps or turn slowly to find the direction")
        else -> Hint("Walk around. The circle fills as you get closer.")
    }
}
