package com.bitchat.android.mosh

import android.bluetooth.BluetoothManager
import android.content.Context
import com.bitchat.android.mosh.monitor.Heartbeat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/** Runs inside the mesh foreground service: location sharing, heartbeat, Help repeats, health checks. */
class MoshTicker(private val context: Context, private val scope: CoroutineScope) {
    private val sharer = LocationSharer(context)
    private var job: Job? = null
    private var looking: Job? = null

    fun start() {
        if (job != null) return
        AutoGigRunner.started()
        if (!MoshRuntime.isInitialised) MoshRuntime.init(context)
        // "Until 06:00" may have passed while the service was stopped.
        runCatching { ShareUntil.check(MoshRuntime.prefs, System.currentTimeMillis()) }
        // Always read the position: Find and Help need it even while sharing is paused.
        // LocationSharer checks the setting before sending anything.
        sharer.start()
        // 1.9 Looking for: started from what was saved, so it runs in the background and after a reboot.
        looking = MoshLooking.watch(scope, context)
        val heartbeat = MoshStartup.heartbeat(context)
        // Off the main thread: the loop writes files, reads the Keystore and builds packets every minute.
        job = scope.launch(kotlinx.coroutines.Dispatchers.Default) {
            var minutes = 0
            var btWasOn = true
            while (isActive) {
                heartbeat.beat()
                // "Until 06:00" ends here too, so it ends with the phone in a pocket and no new fix.
                runCatching { ShareUntil.check(MoshRuntime.prefs, System.currentTimeMillis()) }
                // Location permission may have been granted after the service started.
                runCatching { sharer.start() }.onFailure { MoshMonitor.event(context, "location_start_failed", e = it) }
                // A failure in one tick must not end the loop: Help repeats depend on it.
                runCatching { MoshRuntime.help.tick() }.onFailure { MoshMonitor.event(context, "tick_failed", e = it) }
                runCatching { AlertProof.tick(context) }.onFailure { MoshMonitor.event(context, "tick_failed", e = it) }
                runCatching { MoshRuntime.store.expireMeeting(); MoshRuntime.meeting.tick() }.onFailure { MoshMonitor.event(context, "tick_failed", e = it) }
                runCatching { AutoGigRunner.tick(context) }.onFailure { MoshMonitor.event(context, "tick_failed", e = it) }
                runCatching { MoshGroups.tick() }.onFailure { MoshMonitor.event(context, "tick_failed", e = it) }
                runCatching { ProfilePhotos.tick() }.onFailure { MoshMonitor.event(context, "tick_failed", e = it) }
                runCatching { MoshInvites.tick(context) }.onFailure { MoshMonitor.event(context, "tick_failed", e = it) }
                runCatching { MoshFindSession.tick(context) }.onFailure { MoshMonitor.event(context, "tick_failed", e = it) }
                runCatching { MoshNearby.tick(context) }.onFailure { MoshMonitor.event(context, "tick_failed", e = it) }
                runCatching { MoshLooking.check(context) }.onFailure { MoshMonitor.event(context, "tick_failed", e = it) }
                runCatching { MoshImprove.tick(context) }.onFailure { MoshMonitor.event(context, "tick_failed", e = it) }
                runCatching { MoshAnnouncements.start(context) }.onFailure { MoshMonitor.event(context, "tick_failed", e = it) }
                runCatching { MoshUpdater.maybeCheck(context) }.onFailure { MoshMonitor.event(context, "update_check_failed", e = it) }
                val btOn = bluetoothOn()
                if (btWasOn && !btOn) MoshMonitor.event(context, "bt_off")
                btWasOn = btOn
                if (minutes % 60 == 0) {
                    MoshMonitor.event(context, "battery_pct", sharerBattery())
                    runCatching { com.bitchat.android.mosh.monitor.Counters.shared.flushTo(MoshMonitor.fieldLog(context)) }
                }
                minutes++
                delay(Heartbeat.BEAT_INTERVAL_MS)
            }
        }
    }

    fun stop() {
        job?.cancel(); job = null
        looking?.cancel(); looking = null
        sharer.stop()
        // Only the minute tick ends At a gig's tail: without it, it would stay on.
        AutoGigRunner.stopped(context)
    }

    private fun bluetoothOn(): Boolean =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter?.isEnabled == true

    private fun sharerBattery(): Int = MoshRuntime.myLocation.value?.batteryPct ?: 0
}

/** On app start: work out whether MoshGrid was stopped or frozen while the user thought it was on. */
object MoshStartup {
    fun heartbeat(context: Context) = Heartbeat(File(context.applicationContext.filesDir, "diagnostics/heartbeat"))
    fun stops(context: Context) = com.bitchat.android.mosh.monitor.StopLog(File(context.applicationContext.filesDir, "diagnostics/last_stop"))

    fun onAppStart(context: Context) {
        val log = stops(context)
        noteGap(context)
        // A stop whose notice was tapped or closed stays quiet.
        val seen = if (MoshRuntime.isInitialised) MoshRuntime.prefs.stopSeen else 0L
        MoshRuntime.reportStop(log.last()?.takeIf { it.lastBeatMs != seen })
    }

    /** Saves the current gap since the last beat as a stop (or grows the saved one). From app start, and from the
     *  15-minute check while the service is down in a process that stayed alive, so the length keeps up. */
    fun noteGap(context: Context) {
        val hb = heartbeat(context)
        val log = stops(context)
        val last = hb.lastBeatMs()
        val gap = hb.gapOnStartMs()
        if (gap != null && last != null) {
            val minutes = gap / 60_000
            val cause = lazy {
                val bootedAt = System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime()
                val updatedAt = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrNull()
                com.bitchat.android.mosh.monitor.stopCause(exitCode(context, last), last, bootedAt, updatedAt)
            }
            if (log.record(last, minutes) { cause.value }) {
                MoshMonitor.event(context, "app_stopped", minutes.toInt())
                if (MoshRuntime.isInitialised && sentryAllowed(MoshRuntime.prefs) && com.bitchat.android.mosh.monitor.shouldReportStop(cause.value)) {
                    com.bitchat.android.mosh.monitor.Monitoring.stopped(cause.value, minutes.toInt())
                }
            }
        }
    }

    private fun exitCode(context: Context, lastBeatMs: Long): Int? {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return null
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager ?: return null
        val exits = runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, 0) }.getOrNull() ?: return null
        return com.bitchat.android.mosh.monitor.exitAfter(exits.map { it.timestamp to it.reason }, lastBeatMs)
    }
}
