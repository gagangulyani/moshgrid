package com.bitchat.android.mosh

/**
 * The one line under the signal circle on the Finding page. Only the most useful thing shows: a
 * problem, then their light, then "next to you", then the direction, the trend, then their light again.
 */
object CloseRangeHint {
    data class Hint(val text: String, val warn: Boolean = false)

    /**
     * Offer a slow turn only where one can find a direction: next to them, with a working compass and none found yet.
     * Field walk 6 (1.7.5): a turn pointed 5 degrees off at 1 m but 63 degrees off at 2 m.
     */
    fun askTurn(compassUsable: Boolean, hasDirection: Boolean, band: SignalBand): Boolean =
        compassUsable && !hasDirection && band == SignalBand.VERY_CLOSE

    fun of(
        name: String, band: SignalBand, trend: String?, pointing: Boolean, askTurn: Boolean,
        light: MoshFlash.OutState?, lightColour: String, noAnswer: Boolean, failed: Boolean, samePlace: Boolean = false,
    ): Hint = when {
        failed -> Hint("Couldn't reach $name. Try again in a moment.", warn = true)
        light == MoshFlash.OutState.ASKING -> Hint(if (noAnswer) "No answer from $name yet." else "Asking $name to light up their phone…")
        light == MoshFlash.OutState.FLASHING -> Hint("$name's phone is lit up $lightColour. Look around.")
        light == MoshFlash.OutState.NOT_NOW -> Hint("$name said not now.")
        light == MoshFlash.OutState.STOPPED -> Hint("$name turned their light off.")
        band == SignalBand.VERY_CLOSE && askTurn -> Hint("Turn slowly to see which side, or light up $name's phone.")
        band == SignalBand.VERY_CLOSE -> Hint("Light up $name's phone to spot them.")
        samePlace && (band == SignalBand.NONE || band == SignalBand.WEAK) -> Hint("You're in the same spot. Look around, or light up $name's phone.")
        band == SignalBand.NONE -> Hint("Looking for $name's Bluetooth… walk around.")
        pointing -> Hint("$name is probably this way")
        trend != null -> Hint(trend)
        // In a crowd you see a few metres: past arm's length, their light raised above heads is what finds them.
        band == SignalBand.CLOSE || band == SignalBand.NEARBY -> Hint("Light up $name's phone, then look around.")
        else -> Hint("Walk around. The circle fills as you get closer.")
    }
}
