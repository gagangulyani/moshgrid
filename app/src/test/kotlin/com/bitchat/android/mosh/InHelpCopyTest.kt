package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Test

/** A friend's Help over everything (board InHelp): the line under the title. */
class InHelpCopyTest {
    @Test fun `distance and the way to go`() =
        assertEquals("64 m away, ahead of you", HelpCopy.inHelp("Priya", false, "64 m", false, 0, "", from = "ahead").sub)

    @Test fun `at the same spot it says so, with no way to go ("0 m away, ahead of you" was wrong)`() =
        assertEquals("Right here", HelpCopy.inHelp("Priya", false, "0 m", false, 0, "", from = "ahead", sameSpot = true).sub)

    @Test fun `same spot, heard a while ago`() =
        assertEquals("Right here · heard 5 min ago", HelpCopy.inHelp("Priya", false, "2 m", false, 5, "", sameSpot = true).sub)
}
