package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Test

class LabelStackTest {
    @Test fun `labels apart stay where they are`() {
        assertEquals(listOf(0, 0), LabelStack.rows(listOf(0f to 0f, 200f to 0f), width = 120f, height = 40f))
    }

    @Test fun `labels on the same spot stack one under another`() {
        assertEquals(listOf(0, 1, 2), LabelStack.rows(listOf(10f to 10f, 12f to 11f, 9f to 14f), width = 120f, height = 40f))
    }

    @Test fun `a label that would land on a moved label moves past it too`() {
        // Second sits on the first and moves to y = 40, where the third starts: the third moves one row, to y = 80.
        assertEquals(listOf(0, 1, 1), LabelStack.rows(listOf(0f to 0f, 0f to 0f, 0f to 40f), width = 120f, height = 40f))
    }
}
