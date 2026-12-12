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

    fun start() {
        if (job != null) return
        if (!MoshRuntime.isInitialised) MoshRuntime.init(context)
        // Always read the position: Find and Help need it even while sharing is paused.
        // LocationSharer checks the setting before sending anything.
        sharer.start()
        val heartbeat = MoshStartup.heartbeat(context)
        // Off the main thread: the loop writes files, reads the Keystore and builds packets every minute.
        job = scope.launch(kotlinx.coroutines.Dispatchers.Default) {
            var minutes = 0
            var btWasOn = true
            while (isActive) {
                heartbeat.beat()
                // Location permission may have been granted after the service started.
                runCatching { sharer.start() }.onFailure { MoshMonitor.event(context, "location_start_failed", e = it) }
                // A failure in one tick must not end the loop: Help repeats depend on it.
                runCatching { MoshRuntime.help.tick() }.onFailure { MoshMonitor.event(context, "tick_failed", e = it) }
                runCatching { AlertProof.tick(context) }.onFailure { MoshMonitor.event(context, "tick_failed", e = it) }
                runCatching { MoshRuntime.store.expireMeeting(); MoshRuntime.meeting.tick() }.onFailure { MoshMonitor.event(context, "tick_failed", e = it) }
                runCatching { MoshGroups.tick() }.onFailure { MoshMonitor.event(context, "tick_failed", e = it) }
                runCatching { ProfilePhotos.tick() }.onFailure { MoshMonitor.event(context, "tick_failed", e = it) }
                runCatching { MoshInvites.tick(context) }.onFailure { MoshMonitor.event(context, "tick_failed", e = it) }
                runCatching { MoshFindSession.tick(context) }.onFailure { MoshMonitor.event(context, "tick_failed", e = it) }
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
        sharer.stop()
    }

    private fun bluetoothOn(): Boolean =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter?.isEnabled == true

    private fun sharerBattery(): Int = MoshRuntime.myLocation.value?.batteryPct ?: 0
}

data class StopNotice(val stoppedAtMs: Long, val unreachableMinutes: Long, val reason: String,
                      val cause: com.bitchat.android.mosh.monitor.StopCause = com.bitchat.android.mosh.monitor.StopCause.UNKNOWN)

/** On app start: work out whether MoshGrid was stopped or frozen while the user thought it was on. */
object MoshStartup {
    fun heartbeat(context: Context) = Heartbeat(File(context.applicationContext.filesDir, "diagnostics/heartbeat"))

    fun onAppStart(context: Context) {
        val hb = heartbeat(context)
        val last = hb.lastBeatMs()
        val gap = hb.gapOnStartMs() ?: return
        val reason = lastExitReason(context)
        val minutes = gap / 60_000
        val bootedAt = System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime()
        val cause = com.bitchat.android.mosh.monitor.stopCause(lastExitCode(context), last, bootedAt)
        MoshRuntime.reportStop(StopNotice(last ?: 0L, minutes, reason, cause))
        MoshMonitor.event(context, "app_stopped", minutes.toInt())
        if (MoshRuntime.isInitialised && sentryAllowed(MoshRuntime.prefs) && com.bitchat.android.mosh.monitor.shouldReportStop(cause)) {
            com.bitchat.android.mosh.monitor.Monitoring.stopped(cause, minutes.toInt())
        }
    }

    private fun lastExitCode(context: Context): Int? {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return null
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager ?: return null
        return runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, 1).firstOrNull()?.reason }.getOrNull()
    }

    private fun lastExitReason(context: Context): String {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return "unknown"
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager ?: return "unknown"
        val info = runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, 1).firstOrNull() }.getOrNull()
        return info?.let { com.bitchat.android.mosh.monitor.describeExit(it.reason) } ?: "unknown"
    }
}
