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

    @Test fun `with a weak signal and nothing else to say, it explains the circle`() {
        assertEquals("Walk around. The circle fills as you get closer.", hint(band = SignalBand.WEAK).text)
    }

    @Test fun `a trend is shown when there is one`() {
        assertEquals("Getting warmer", hint(trend = "Getting warmer").text)
    }

    @Test fun `next to them it offers a slow turn or their light`() {
        assertEquals("Turn slowly to see which side, or light up Priya's phone.", hint(band = SignalBand.VERY_CLOSE, askTurn = true).text)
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

    // Field walk 6 (1.7.5): a turn finds a direction only within about 1 m; at 2 m it pointed 63 degrees off.
    // Asking to turn at Nearby or Close sends people turning for nothing; point them to the light instead.
    @Test fun `asks to turn only next to them`() {
        assertTrue(CloseRangeHint.askTurn(compassUsable = true, hasDirection = false, band = SignalBand.VERY_CLOSE))
        listOf(SignalBand.NEARBY, SignalBand.CLOSE).forEach {
            assertFalse(it.name, CloseRangeHint.askTurn(compassUsable = true, hasDirection = false, band = it))
        }
    }

    @Test fun `close or nearby without a trend points to their light`() {
        listOf(SignalBand.NEARBY, SignalBand.CLOSE).forEach {
            assertEquals("Light up Priya's phone, then look around.", hint(band = it).text)
        }
    }

    @Test fun `does not ask to turn without a compass, with a direction, or without a usable signal`() {
        assertFalse(CloseRangeHint.askTurn(compassUsable = false, hasDirection = false, band = SignalBand.CLOSE))
        assertFalse(CloseRangeHint.askTurn(compassUsable = true, hasDirection = true, band = SignalBand.CLOSE))
        listOf(SignalBand.WEAK, SignalBand.NONE).forEach {
            assertFalse(it.name, CloseRangeHint.askTurn(compassUsable = true, hasDirection = false, band = it))
        }
    }

    // 1.7.7: "Same place" on top, so the line under it can't say "walk around".
    @Test fun `same place by GPS says look around, not walk around`() {
        val h = CloseRangeHint.of("Priya", SignalBand.NONE, null, false, false, null, "pink", false, false, samePlace = true)
        assertEquals("You're in the same spot. Look around, or light up Priya's phone.", h.text)
    }
}
