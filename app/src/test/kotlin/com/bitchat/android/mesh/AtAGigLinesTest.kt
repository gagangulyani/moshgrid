package com.bitchat.android.mesh

import com.bitchat.android.ui.mosh.atAGigLines
import org.junit.Assert.assertEquals
import org.junit.Test

class AtAGigLinesTest {
    @Test
    fun `on shows the end time and the battery cost`() {
        assertEquals("At a gig until 02:00" to "Finds friends faster. Uses more battery.", atAGigLines("02:00", canStart = true))
    }

    @Test
    fun `off says what it does, what it costs and that it ends`() {
        assertEquals("At a gig" to "Finds friends faster. Uses more battery. Ends by itself after 4 hours.",
            atAGigLines(null, canStart = true))
    }

    @Test
    fun `with little room it keeps the cost`() {
        assertEquals("At a gig" to "Uses more battery", atAGigLines(null, canStart = true, short = true))
        assertEquals("At a gig until 02:00" to "Uses more battery", atAGigLines("02:00", canStart = true, short = true))
    }

    @Test
    fun `low battery says why it can't be turned on`() {
        assertEquals("At a gig" to "Battery is at 15% or less. Charge first.", atAGigLines(null, canStart = false))
    }
}
