package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloseRangeHintTest {
    private fun hint(
        band: SignalBand = SignalBand.CLOSE, trend: String? = null, pointing: Boolean = false, askTurn: Boolean = false,
        light: MoshFlash.OutState? = null, noAnswer: Boolean = false, failed: Boolean = false,
    ) = CloseRangeHint.of("Priya", band, trend, pointing, askTurn, light, "pink", noAnswer, failed)

    @Test fun `no signal yet says it is looking`() {
        assertEquals("Looking for Priya's Bluetooth… walk around.", hint(band = SignalBand.NONE).text)
    }

    @Test fun `with signal and nothing else to say, it explains the circle`() {
        assertEquals("Walk around. The circle fills as you get closer.", hint().text)
    }

    @Test fun `a trend is shown when there is one`() {
        assertEquals("Getting warmer", hint(trend = "Getting warmer").text)
    }

    @Test fun `asks once to turn for a direction`() {
        assertEquals("Turn slowly to find the direction", hint(askTurn = true).text)
    }

    @Test fun `a direction is called probable and beats the trend`() {
        assertEquals("Priya is probably this way", hint(pointing = true, trend = "Getting warmer").text)
    }

    @Test fun `next to you hands over to lighting up their phone`() {
        assertEquals("Light up Priya's phone to spot them.", hint(band = SignalBand.VERY_CLOSE, pointing = true).text)
    }

    @Test fun `their light says what their phone is doing`() {
        assertEquals("Asking Priya to light up their phone…", hint(light = MoshFlash.OutState.ASKING).text)
        assertEquals("No answer from Priya yet.", hint(light = MoshFlash.OutState.ASKING, noAnswer = true).text)
        assertEquals("Priya's phone is lit up pink. Look around.", hint(light = MoshFlash.OutState.FLASHING, pointing = true).text)
        assertEquals("Priya said not now.", hint(light = MoshFlash.OutState.NOT_NOW).text)
        assertEquals("Priya turned their light off.", hint(light = MoshFlash.OutState.STOPPED).text)
    }

    @Test fun `failing to reach them is a warning`() {
        val h = hint(failed = true)
        assertEquals("Couldn't reach Priya. Try again in a moment.", h.text)
        assertTrue(h.warn)
        assertFalse(hint().warn)
    }
}
