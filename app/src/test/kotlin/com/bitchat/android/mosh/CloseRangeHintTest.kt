package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloseRangeHintTest {
    private fun hint(
        band: SignalBand = SignalBand.CLOSE, trend: String? = null, sweeping: Int? = null,
        sweepFailed: Boolean = false, turnMore: Boolean = false, calibrate: Boolean = false,
        flash: MoshFlash.OutState? = null, noAnswer: Boolean = false, flashFailed: Boolean = false,
    ) = CloseRangeHint.of("Priya", band, trend, sweeping, sweepFailed, turnMore, calibrate, flash, "pink", noAnswer, flashFailed)

    @Test fun `no signal yet says it is looking, without asking to keep the page open`() {
        val h = hint(band = SignalBand.NONE)
        assertEquals("Looking for Priya's Bluetooth…", h.text)
        assertFalse(h.warn)
    }

    @Test fun `a trend is shown when there is one`() {
        assertEquals("Getting closer", hint(trend = "Getting closer").text)
    }

    @Test fun `with signal and no trend it says to walk`() {
        assertEquals("Walk a few steps and watch this change.", hint().text)
    }

    @Test fun `turning shows progress and wins over everything`() {
        assertEquals("Turn slowly all the way round (3 of 8)", hint(sweeping = 3, flash = MoshFlash.OutState.FLASHING).text)
    }

    @Test fun `a flash in progress replaces the signal line`() {
        assertEquals("Asking Priya to flash…", hint(flash = MoshFlash.OutState.ASKING).text)
        assertEquals("Priya's screen is flashing pink. Look around.", hint(flash = MoshFlash.OutState.FLASHING).text)
        assertEquals("No answer from Priya yet.", hint(flash = MoshFlash.OutState.ASKING, noAnswer = true).text)
        assertEquals("Priya said not now.", hint(flash = MoshFlash.OutState.NOT_NOW).text)
    }

    @Test fun `after turning, the arrow's direction is called probable`() {
        assertEquals("Priya is probably this way", CloseRangeHint.of("Priya", SignalBand.CLOSE, "Getting closer", null, false, false,
            false, null, "pink", false, false, pointing = true).text)
    }

    @Test fun `problems are warnings`() {
        assertTrue(hint(calibrate = true).warn)
        assertEquals("Move your phone in a figure of 8, then try again.", hint(calibrate = true).text)
        assertTrue(hint(sweepFailed = true).warn)
        assertEquals("Turn all the way round, slowly, then try again.", hint(sweepFailed = true, turnMore = true).text)
        assertEquals("Couldn't reach Priya. Try again in a moment.", hint(flashFailed = true).text)
    }
}
