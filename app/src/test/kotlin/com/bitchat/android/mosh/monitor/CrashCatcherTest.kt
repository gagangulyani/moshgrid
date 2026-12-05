package com.bitchat.android.mosh.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CrashCatcherTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun crash(): Throwable =
        IllegalStateException("message for alice at 28.6,77.2", RuntimeException("inner secret"))

    @Test
    fun report_keeps_types_and_frames_but_never_exception_messages() {
        val text = CrashCatcher.report("1.7.10", 36, "main", crash(), 0L)
        assertTrue(text.startsWith("MoshGrid 1.7.10 · Android API 36 · 1970-01-01T00:00:00Z"))
        assertTrue(text.contains("java.lang.IllegalStateException\n"))
        assertTrue(text.contains("Caused by: java.lang.RuntimeException\n"))
        assertTrue(text.contains("    at com.bitchat.android.mosh.monitor.CrashCatcherTest.crash"))
        assertFalse(text.contains("alice"))
        assertFalse(text.contains("28.6"))
        assertFalse(text.contains("secret"))
    }

    @Test
    fun report_cuts_long_stacks_and_cause_loops() {
        val e = RuntimeException()
        e.stackTrace = Array(CrashCatcher.MAX_FRAMES + 7) { StackTraceElement("C", "m$it", "C.kt", it) }
        val loop = Exception()
        val top = Exception(loop)
        loop.initCause(top)
        val text = CrashCatcher.report("1", 26, "main", e, 0L)
        assertEquals(CrashCatcher.MAX_FRAMES, text.lines().count { it.startsWith("    at ") })
        assertTrue(text.contains("    … 7 more"))
        // A cause loop ends instead of repeating forever.
        assertEquals(2, CrashCatcher.report("1", 26, "main", top, 0L).lines().count { it.startsWith("java.lang.Exception") || it.startsWith("Caused by:") })
    }

    @Test
    fun a_new_crash_shows_once_then_not_after_it_was_seen() {
        val dir = tmp.root
        val now = System.currentTimeMillis()
        assertFalse(CrashCatcher.shouldShow(dir, now))
        assertNull(CrashCatcher.read(dir))

        CrashCatcher.record(dir, "boom")
        assertTrue(CrashCatcher.shouldShow(dir, now))
        assertEquals("boom", CrashCatcher.read(dir))

        CrashCatcher.markSeen(dir)
        assertFalse(CrashCatcher.shouldShow(dir, now))
        // Still there to read, so "Open MoshGrid" crashing again shows the new one.
        assertEquals("boom", CrashCatcher.read(dir))

        CrashCatcher.record(dir, "boom again")
        assertTrue(CrashCatcher.shouldShow(dir, now))
    }

    @Test
    fun an_old_crash_does_not_take_over_the_screen() {
        val dir = tmp.root
        CrashCatcher.record(dir, "boom")
        val f = File(dir, CrashCatcher.FILE_NAME)
        val now = f.lastModified() + CrashCatcher.SHOW_FOR_MS + 1
        assertFalse(CrashCatcher.shouldShow(dir, now))
    }

    @Test
    fun a_start_up_failure_is_kept_until_the_next_start_up() {
        val dir = tmp.root
        assertNull(CrashCatcher.readStartup(dir))
        CrashCatcher.noteStartup(dir, CrashCatcher.report("1.7.11", 37, "main", crash(), 0L))
        val note = CrashCatcher.readStartup(dir)!!
        assertTrue(note.contains("java.lang.IllegalStateException"))
        assertFalse(note.contains("alice"))
        // The first failure of a start-up stays: what fails after it often only follows from it.
        CrashCatcher.noteStartup(dir, "a later failure")
        assertEquals(note, CrashCatcher.readStartup(dir))
        CrashCatcher.noteStartup(dir, null)
        assertNull(CrashCatcher.readStartup(dir))
    }
}
