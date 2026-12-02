package com.bitchat.android.mosh

/**
 * The one line under "Close" on the Finding page. Only the most useful thing shows: turning
 * progress, then a problem, then a flash in progress, then what the signal is doing.
 */
object CloseRangeHint {
    data class Hint(val text: String, val warn: Boolean = false)

    fun of(
        name: String, band: SignalBand, trend: String?, sweepingSectors: Int?, sweepFailed: Boolean, turnMore: Boolean,
        calibrate: Boolean, flash: MoshFlash.OutState?, flashColour: String, noAnswer: Boolean, flashFailed: Boolean, pointing: Boolean = false,
    ): Hint = when {
        sweepingSectors != null -> Hint("Turn slowly all the way round ($sweepingSectors of 8)")
        pointing -> Hint("$name is probably this way")
        calibrate -> Hint("Move your phone in a figure of 8, then try again.", warn = true)
        sweepFailed -> Hint(if (turnMore) "Turn all the way round, slowly, then try again."
            else "Couldn't tell. Try again a few steps away from walls and crowds.", warn = true)
        flashFailed -> Hint("Couldn't reach $name. Try again in a moment.", warn = true)
        flash == MoshFlash.OutState.ASKING -> Hint(if (noAnswer) "No answer from $name yet." else "Asking $name to flash…")
        flash == MoshFlash.OutState.FLASHING -> Hint("$name's screen is flashing $flashColour. Look around.")
        flash == MoshFlash.OutState.NOT_NOW -> Hint("$name said not now.")
        flash == MoshFlash.OutState.STOPPED -> Hint("$name stopped flashing.")
        band == SignalBand.NONE -> Hint("Looking for $name's Bluetooth…")
        trend != null -> Hint(trend)
        else -> Hint("Walk a few steps and watch this change.")
    }
}
