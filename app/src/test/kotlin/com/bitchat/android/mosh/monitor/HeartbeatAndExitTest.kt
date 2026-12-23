package com.bitchat.android.mosh.monitor

import android.app.ApplicationExitInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HeartbeatAndExitTest {
    @get:Rule val tmp = TemporaryFolder()
    private var now = 0L

    @Test
    fun heartbeat_gap_over_3_minutes_is_reported() {
        val f = File(tmp.root, "hb")
        now = 1_000; Heartbeat(f) { now }.beat()
        now = 1_000 + 180_001
        assertEquals(180_001L, Heartbeat(f) { now }.gapOnStartMs())
    }

    @Test
    fun heartbeat_gap_under_3_minutes_is_ignored() {
        val f = File(tmp.root, "hb")
        now = 1_000; Heartbeat(f) { now }.beat()
        now = 1_000 + 179_000
        assertNull(Heartbeat(f) { now }.gapOnStartMs())
        assertNull(Heartbeat(File(tmp.root, "none")) { now }.gapOnStartMs())
    }

    @Test
    fun stop_causes_explain_the_gap() {
        // Booted after the last beat: the phone was off, whatever the last exit record says.
        assertEquals(StopCause.PHONE_RESTARTED, stopCause(ApplicationExitInfo.REASON_CRASH, lastBeatMs = 1_000, bootedAtMs = 2_000))
        assertEquals(StopCause.CRASHED, stopCause(ApplicationExitInfo.REASON_CRASH, 5_000, 2_000))
        assertEquals(StopCause.FROZE, stopCause(ApplicationExitInfo.REASON_ANR, 5_000, 2_000))
        assertEquals(StopCause.BATTERY, stopCause(ApplicationExitInfo.REASON_LOW_MEMORY, 5_000, 2_000))
        assertEquals(StopCause.FORCE_STOPPED, stopCause(ApplicationExitInfo.REASON_USER_STOPPED, 5_000, 2_000))
        assertEquals(StopCause.PERMISSION_CHANGED, stopCause(ApplicationExitInfo.REASON_PERMISSION_CHANGE, 5_000, 2_000))
        assertEquals(StopCause.UPDATED, stopCause(ApplicationExitInfo.REASON_PACKAGE_UPDATED, 5_000, 2_000))
        assertEquals(StopCause.UNKNOWN, stopCause(null, 5_000, 2_000))
        assertEquals(true, StopCause.CRASHED.ours); assertEquals(false, StopCause.BATTERY.ours)
    }

    @Test
    fun cleared_heartbeat_reports_no_gap() {
        val f = File(tmp.root, "hb")
        now = 1_000; Heartbeat(f) { now }.beat()
        Heartbeat(f) { now }.clear()
        now = 1_000 + 3_600_000
        assertNull(Heartbeat(f) { now }.gapOnStartMs())
    }

    @Test
    fun only_our_faults_and_system_kills_are_reported() {
        assertEquals(true, shouldReportStop(StopCause.CRASHED))
        assertEquals(true, shouldReportStop(StopCause.FROZE))
        assertEquals(true, shouldReportStop(StopCause.UNKNOWN))
        assertEquals(true, shouldReportStop(StopCause.BATTERY))
        assertEquals(false, shouldReportStop(StopCause.PHONE_RESTARTED))
        assertEquals(false, shouldReportStop(StopCause.UPDATED))
        assertEquals(false, shouldReportStop(StopCause.FORCE_STOPPED))
        assertEquals(false, shouldReportStop(StopCause.PERMISSION_CHANGED))
    }

    @Test
    fun stop_report_text_passes_the_scrubber_format() {
        val text = stopReportText(StopCause.BATTERY, 714)
        assertEquals("app_stopped_battery 714", text)
        assertEquals(true, Regex("^[a-z_]+( \\d+)?$").matches(text))
    }

    @Test fun `an update after the last beat is an update, even when Android calls it user requested`() {
        assertEquals(StopCause.UPDATED, stopCause(ApplicationExitInfo.REASON_USER_REQUESTED, 5_000, 2_000, updatedAtMs = 6_000))
        assertEquals(StopCause.FORCE_STOPPED, stopCause(ApplicationExitInfo.REASON_USER_REQUESTED, 5_000, 2_000, updatedAtMs = 4_000))
    }

    @Test fun `the exit that ended the gap is the first one after the last beat, not the newest`() {
        val exits = listOf(9_000L to ApplicationExitInfo.REASON_OTHER, 6_000L to ApplicationExitInfo.REASON_USER_REQUESTED, 1_000L to ApplicationExitInfo.REASON_CRASH)
        assertEquals(ApplicationExitInfo.REASON_USER_REQUESTED, exitAfter(exits, lastBeatMs = 5_000))
        assertEquals(null, exitAfter(exits, lastBeatMs = 10_000))
        assertEquals(null, exitAfter(exits, lastBeatMs = null))
    }

    @Test fun `each stop is reported once, however often the app is woken after it`() {
        val dir = java.nio.file.Files.createTempDirectory("stops").toFile()
        val log = StopLog(java.io.File(dir, "stop"))
        assertEquals(null, log.last())
        assertTrue(log.record(5_000, 120) { StopCause.BATTERY })
        assertEquals(false, log.record(5_000, 120) { StopCause.BATTERY })
        assertEquals(StopLog.Stop(5_000, 120, StopCause.BATTERY), log.last())
        dir.deleteRecursively()
    }

    @Test fun `a stop that goes on after the first wake grows, without a second report`() {
        val dir = java.nio.file.Files.createTempDirectory("stops2").toFile()
        val log = StopLog(java.io.File(dir, "stop"))
        assertTrue(log.record(5_000, 7) { StopCause.BATTERY })
        assertEquals(false, log.record(5_000, 180) { StopCause.CRASHED })
        assertEquals(StopLog.Stop(5_000, 180, StopCause.BATTERY), log.last())
        assertEquals(false, log.record(5_000, 30) { StopCause.BATTERY })
        assertEquals(180L, log.last()?.minutes)
        dir.deleteRecursively()
    }
}
