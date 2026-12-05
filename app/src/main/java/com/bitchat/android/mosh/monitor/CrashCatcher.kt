package com.bitchat.android.mosh.monitor

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Looper
import java.io.File

/**
 * Keeps the last crash on the phone (1.7.10), so it can be read and copied without a computer: when MoshGrid
 * crashes, [CrashReportActivity] opens (in its own process, which the crash can't take down) with the crash
 * and a Copy button.
 *
 * Like [Scrubber], only exception types and stack frames are kept, never exception messages, which can quote
 * whatever the code was handling (a name, a message, an ID). The text stays in the diagnostics folder (gone
 * with a panic wipe) and leaves the phone only when the person copies it.
 */
object CrashCatcher {
    const val PROCESS_SUFFIX = ":crash"
    const val FILE_NAME = "last_crash.txt"
    const val SEEN_NAME = "last_crash.seen"
    /** What failed during this start-up without crashing (1.7.11): shown with a crash, since it is often the cause. */
    const val STARTUP_NAME = "startup_failure.txt"
    /** An older crash doesn't take over the screen on open. */
    const val SHOW_FOR_MS = 24 * 60 * 60_000L
    const val MAX_FRAMES = 40
    const val MAX_CAUSES = 5

    @Volatile private var installed = false

    private fun dir(context: Context) = File(context.applicationContext.filesDir, "diagnostics")

    /** First thing at app start, in the main process only. Keeps the handler that was there before. */
    fun install(context: Context, versionName: String) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { record(dir(app), report(versionName, Build.VERSION.SDK_INT, thread.name, e, System.currentTimeMillis())) }
            // A crash on screen (or while starting): show it now. A background crash shows at the next open.
            if (thread === Looper.getMainLooper().thread) runCatching { openReport(app) }
            previous?.uncaughtException(thread, e)
        }
    }

    /** True in the separate process that shows the crash: app start does nothing else there. */
    fun isCrashProcess(): Boolean = processName().endsWith(PROCESS_SUFFIX)

    private fun processName(): String =
        if (Build.VERSION.SDK_INT >= 28) Application.getProcessName().orEmpty()
        else runCatching { File("/proc/self/cmdline").readText().substringBefore('\u0000') }.getOrDefault("")

    /** A crash not shown yet, from the last [SHOW_FOR_MS]: MainActivity opens the crash screen instead. */
    fun shouldShow(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean = shouldShow(dir(context), nowMs)

    /** The crash, and below it what failed earlier in the same start-up, if anything did. */
    fun read(context: Context): String? = read(dir(context))?.let { crash ->
        readStartup(dir(context))?.let { crash + "\nEarlier, at start-up:\n" + it } ?: crash
    }

    /**
     * Start-up caught [e] and carried on ([e] null: a new start-up begins). Kept for this start only, like a crash:
     * exception types and stack frames, never messages.
     */
    fun noteStartup(context: Context, versionName: String, e: Throwable?) {
        runCatching {
            val text = e?.let { report(versionName, Build.VERSION.SDK_INT, Thread.currentThread().name, it, System.currentTimeMillis()) }
            noteStartup(dir(context), text)
        }
    }

    fun markSeen(context: Context) { runCatching { markSeen(dir(context)) } }

    fun clear(context: Context) { runCatching { listOf(FILE_NAME, SEEN_NAME, STARTUP_NAME).forEach { File(dir(context), it).delete() } } }

    fun openReport(context: Context) {
        context.startActivity(Intent(context, CrashReportActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    }

    // File and text rules, without Android, for tests.

    internal fun record(dir: File, text: String) {
        dir.mkdirs()
        File(dir, FILE_NAME).writeText(text)
        File(dir, SEEN_NAME).delete()
    }

    internal fun read(dir: File): String? = File(dir, FILE_NAME).takeIf { it.exists() }?.readText()

    /** [text] null starts a new start-up (the old note goes). The first failure of a start-up is kept: later ones often follow from it. */
    internal fun noteStartup(dir: File, text: String?) {
        val f = File(dir, STARTUP_NAME)
        if (text == null) { f.delete(); return }
        if (f.exists()) return
        dir.mkdirs()
        f.writeText(text)
    }

    internal fun readStartup(dir: File): String? = File(dir, STARTUP_NAME).takeIf { it.exists() }?.readText()

    internal fun markSeen(dir: File) { if (File(dir, FILE_NAME).exists()) File(dir, SEEN_NAME).writeText("") }

    internal fun shouldShow(dir: File, nowMs: Long): Boolean {
        val f = File(dir, FILE_NAME)
        // A clock set back still shows it: only an old crash is skipped.
        return f.exists() && !File(dir, SEEN_NAME).exists() && nowMs - f.lastModified() < SHOW_FOR_MS
    }

    /** Exception types and stack frames only (see the class comment), at most [MAX_CAUSES] deep. */
    fun report(versionName: String, sdkInt: Int, threadName: String, e: Throwable, atMs: Long): String {
        val out = StringBuilder()
        out.append("MoshGrid ").append(versionName).append(" · Android API ").append(sdkInt)
            .append(" · ").append(java.time.Instant.ofEpochMilli(atMs)).append('\n')
        out.append("Thread: ").append(threadName.take(60)).append('\n')
        var t: Throwable? = e
        var depth = 0
        val seen = HashSet<Throwable>()
        while (t != null && depth < MAX_CAUSES && seen.add(t)) {
            out.append(if (depth == 0) "" else "Caused by: ").append(t.javaClass.name).append('\n')
            val frames = t.stackTrace
            frames.take(MAX_FRAMES).forEach { out.append("    at ").append(it.toString()).append('\n') }
            if (frames.size > MAX_FRAMES) out.append("    … ").append(frames.size - MAX_FRAMES).append(" more\n")
            t = t.cause
            depth++
        }
        return out.toString()
    }
}
