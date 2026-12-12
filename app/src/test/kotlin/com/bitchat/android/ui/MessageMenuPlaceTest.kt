package com.bitchat.android.ui

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

class MessageMenuPlaceTest {
    private val window = IntSize(1080, 2400)
    private val menu = IntSize(600, 700)
    private fun at(top: Int, bottom: Int, mine: Boolean = false) = MessageMenuPlace.at(IntRect(0, top, 1080, bottom), window, menu, mine, 10, 30)

    @Test fun `under the message when there is room`() = assertEquals(510, at(400, 500).y)
    @Test fun `above it near the bottom`() = assertEquals(1990 - 700, at(2000, 2100).y)
    @Test fun `on screen beside a message taller than the screen`() = assertEquals(2400 - 30 - 700, at(-500, 3000).y)
    @Test fun `mine on the right, theirs on the left`() {
        assertEquals(1080 - 30 - 600, at(400, 500, mine = true).x); assertEquals(30, at(400, 500).x)
    }
    @Test fun `never above the top on a short window`() =
        assertEquals(30, MessageMenuPlace.at(IntRect(0, 100, 1080, 200), IntSize(1080, 600), menu, false, 10, 30).y)
}
