package com.bitchat.android.ui.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A tap on the compass picks the nearest friend within reach, even if the dot moved a little as the phone turned. */
class CompassTapTest {
    private val dots = listOf("priya" to (200.0 to 100.0), "jo" to (100.0 to 250.0))

    @Test fun tapOnADotPicksIt() = assertEquals("priya", nearestBlip(200.0, 100.0, dots, 28.0))
    @Test fun tapSlightlyOffPicksNearest() = assertEquals("priya", nearestBlip(215.0, 118.0, dots, 28.0))
    @Test fun tapBetweenPicksCloser() = assertEquals("jo", nearestBlip(115.0, 235.0, dots, 28.0))
    @Test fun tapOnEmptySpacePicksNobody() = assertNull(nearestBlip(20.0, 20.0, dots, 28.0))
}
