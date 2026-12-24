package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** 1.9 task 3.1: every word the pure copy shows says Help, never alert (tools/release_gate/check_help_wording.py checks the rest). */
class HelpWordingTest {
    private val word = Regex("\\balert(s|ed|ing)?\\b", RegexOption.IGNORE_CASE)
    private fun clean(s: String?) { if (s != null) assertFalse("says alert: $s", word.containsMatchIn(s)) }

    @Test fun notificationsSayHelp() {
        assertEquals("Priya stopped asking for help", HelpCopy.stopped("Priya").first)
        assertEquals("Priya's call for help ended", HelpCopy.ended("Priya").first)
        assertEquals("Help ended after 24 hours", HelpCopy.RAN_OUT.first)
        assertEquals("It stays on if you do nothing, and ends after 24 hours.", HelpCopy.STILL_NEED.second)
        assertEquals("Friends who need help", HelpCopy.CHANNEL)
        listOf(HelpCopy.stopped("Jo"), HelpCopy.ended("Jo"), HelpCopy.RAN_OUT, HelpCopy.STILL_NEED).forEach { clean(it.first); clean(it.second) }
        listOf(HelpCopy.CHANNEL, HelpCopy.CHANNEL_INFO, HelpCopy.ENDS_CHANNEL, HelpCopy.ENDS_CHANNEL_INFO, HelpCopy.ALREADY_ENDED).forEach(::clean)
    }

    @Test fun noticesSayHelp() {
        val a = Notices.FriendAlert("p1", "Priya", 1_000, "red cap", "h1")
        val all = Notices.of(Notices.Facts(myAlertOn = true, alerts = listOf(a), requests = listOf("r" to "Maya"), canNotify = false,
            bluetoothOn = false, locationOn = false, backgroundOff = true, losesPermissions = true, nowMs = 1_000)) +
            Notices.of(Notices.Facts(canFullScreen = false, batteryLimited = true, alerts = listOf(a, a.copy(peerID = "p2", name = "Jo")), nowMs = 1_000))
        assertEquals("Help is on", all.first { it.id == Notices.Id.MY_ALERT }.title)
        all.forEach { clean(it.title); clean(it.line); clean(it.action) }
    }

    @Test fun updatePageSaysHelp() {
        val u = AvailableUpdate(99, "9.9.9", "https://example.invalid/a.apk", "00")
        val s = UpdateCopy.of(MoshUpdater.State.Ready(u), MoshUpdater.Check.None, alertLive = true, confirms = false)
        assertEquals("Help is on, so MoshGrid is waiting. Installing closes MoshGrid for a moment, and calls for help can't arrive during that time.", s.line)
    }

    @Test fun findRingAndMuteSayHelp() {
        listOf(MuteCopy.NOTE, MuteCopy.line(Long.MAX_VALUE) { "" }, MuteCopy.line(5) { "21:00" }).forEach(::clean)
        val m = FindSessionBook.Mine("s1", FindSessionBook.Mine.ASKING, 0L)
        listOf(0L, 60_000L).forEach { clean(FindSessionBook.statusLine("Jo", m, it)) }
        listOf(0L, 30_000L, 200_000L).forEach { clean(RingBook.statusLine("Jo", 0L, it, null, false, null, false, true)) }
    }
}
