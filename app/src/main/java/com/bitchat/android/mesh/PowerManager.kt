package com.bitchat.android.mesh

import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.bitchat.android.services.AppStateStore
import com.bitchat.android.util.AppConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Process-wide source of truth for background and battery-aware scheduling.
 *
 * The manager deliberately exposes policy only. Consumers retain ownership of their hardware and
 * network jobs, so changing profile never implies disconnecting a transport or suspending Tor.
 */
class PowerManager private constructor(context: Context) : LifecycleEventObserver {

    enum class PowerMode {
        PERFORMANCE,
        BALANCED,
        POWER_SAVER,
        ULTRA_LOW_POWER
    }

    enum class BatteryBand { NORMAL, LOW, CRITICAL }

    data class BleSchedule(
        val scanOnMs: Long,
        val scanOffMs: Long,
        val continuousScan: Boolean,
        val maxConnections: Int = 8
    )

    data class WifiAwareSchedule(
        val tcpKeepAliveMs: Long,
        val discoveryKeepAliveMs: Long,
        val connectionMaintenanceMs: Long,
        val discoveryIdleRefreshMs: Long,
        val discoverySessionRefreshMinMs: Long,
        val discoveryStaleMs: Long
    )

    data class NostrSchedule(
        val presenceHeartbeatMinMs: Long,
        val presenceHeartbeatMaxMs: Long,
        val subscriptionValidationMs: Long
    )

    data class RuntimePerformanceProfile(
        val mode: PowerMode,
        val batteryBand: BatteryBand,
        val isBackground: Boolean,
        val isCharging: Boolean,
        val hasDirectPeers: Boolean,
        val ble: BleSchedule,
        val meshAnnouncementIntervalMs: Long,
        val wifiAware: WifiAwareSchedule,
        val nostr: NostrSchedule,
        /** Wake on contact is running ([WakeBoostPolicy]): scan without pauses, announce once when it starts. */
        val wakeBoost: Boolean = false
    )

    companion object {
        private const val TAG = "PowerManager"

        @Volatile
        private var INSTANCE: PowerManager? = null

        fun getInstance(context: Context): PowerManager =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: PowerManager(context.applicationContext).also { INSTANCE = it }
            }

        /**
         * Ends "At a gig" without starting anything: Turn off ([count] = true) and the wipes (false: the
         * diagnostics are being erased too).
         */
        fun endAtAGig(context: Context, count: Boolean) {
            val running = INSTANCE
            if (running != null) running.stopAtAGig(count)
            else {
                if (count && AtAGigStore.load(context) != null) gigEvent(context, "gig_off")
                AtAGigStore.clear(context)
            }
        }

        private fun gigEvent(context: Context, name: String) {
            runCatching { com.bitchat.android.mosh.MoshMonitor.event(context, name) }
        }
    }

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    @Volatile private var batteryLevel = 100
    @Volatile private var isCharging = false
    @Volatile private var isAppInBackground = true
    @Volatile private var hasDirectPeers = false
    @Volatile private var shutdown = false
    private val closeRangeBoost = CloseRangeBoost(onChange = { refreshProfile() })

    private val _atAGigUntil = MutableStateFlow(AtAGigStore.load(appContext))
    /** When "At a gig" ends (wall clock ms), or null while it is off. */
    val atAGigUntil: StateFlow<Long?> = _atAGigUntil.asStateFlow()
    private var gigTimer: kotlinx.coroutines.Job? = null

    enum class WakeTrigger(val counter: String) { ADVERT("wake_boost_advert"), PACKET("wake_boost_packet") }

    private val wake = WakeBoostPolicy()
    private var wakeTimer: kotlinx.coroutines.Job? = null
    @Volatile private var wakeStarts = 0

    /**
     * Wake on contact (W2.2): a friend with no direct link to us was heard ([trigger]: their advert, or a packet of
     * theirs relayed by other phones). Starts a 60 s continuous scan unless [WakeBoostPolicy] says no.
     */
    fun onFriendHeard(peerID: String, trigger: WakeTrigger) {
        if (shutdown) return
        val blocked = WakeBoostPolicy.isBlocked(
            off = com.bitchat.android.mosh.TurnOff.isOff(appContext),
            atAGig = _atAGigUntil.value != null,
            batteryPercent = batteryLevel
        )
        val now = android.os.SystemClock.elapsedRealtime()
        when (wake.onFriendHeard(peerID, now, blocked)) {
            WakeBoostPolicy.Decision.STARTED -> {
                wakeStarts++
                gigEvent(appContext, trigger.counter)
                wakeTimer?.cancel()
                wakeTimer = scope.launch {
                    kotlinx.coroutines.delay(((wake.endsAt() ?: now) - now).coerceAtLeast(0L))
                    refreshProfile()
                }
                refreshProfile()
            }
            WakeBoostPolicy.Decision.HOURLY_CAP -> gigEvent(appContext, "wake_boost_capped")
            else -> Unit
        }
    }

    /** For the debug hook: whether a boost runs, ms left, boosts since the app started. */
    fun wakeState(): Triple<Boolean, Long, Int> {
        val now = android.os.SystemClock.elapsedRealtime()
        val left = if (wake.isActive(now)) (wake.endsAt() ?: now) - now else 0L
        return Triple(left > 0L, left, wakeStarts)
    }

    /**
     * Close-range Find: scan and advertise at full speed while the panel (or a friend's flash) is on
     * screen, so signal readings arrive several times a second. Foreground only; ignored on critical
     * battery. Call the returned function to release; releasing twice is harmless.
     */
    fun acquireCloseRangeBoost(): () -> Unit = closeRangeBoost.acquire()

    private val _profile = MutableStateFlow(
        PowerProfileResolver.resolve(
            batteryLevel = batteryLevel,
            isCharging = isCharging,
            isBackground = isAppInBackground,
            hasDirectPeers = hasDirectPeers,
            closeRangeBoost = closeRangeBoost.active,
            atAGig = _atAGigUntil.value != null
        )
    )
    val profile: StateFlow<RuntimePerformanceProfile> = _profile.asStateFlow()

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                    if (level >= 0 && scale > 0) batteryLevel = (level * 100) / scale

                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL
                    refreshProfile()
                }
                Intent.ACTION_POWER_CONNECTED -> {
                    isCharging = true
                    refreshProfile()
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    isCharging = false
                    refreshProfile()
                }
            }
        }
    }

    init {
        _atAGigUntil.value?.let { scheduleGigEnd(it) }
        registerBatteryReceiver()
        Handler(Looper.getMainLooper()).post {
            try {
                ProcessLifecycleOwner.get().lifecycle.addObserver(this)
                isAppInBackground = !ProcessLifecycleOwner.get().lifecycle.currentState
                    .isAtLeast(Lifecycle.State.STARTED)
                refreshProfile()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to register process lifecycle observer: ${e.message}")
            }
        }
        scope.launch {
            AppStateStore.directPeers
                .collect { peers ->
                    hasDirectPeers = peers.isNotEmpty()
                    wake.linked(peers, android.os.SystemClock.elapsedRealtime())
                        .forEach { _ -> gigEvent(appContext, "wake_linked") }
                    refreshProfile()
                }
        }
    }

    /** Kept for existing callers; initialization is eager and idempotent. */
    fun start() = Unit

    /**
     * Process-level teardown for explicit full application shutdown only.
     * Transport stop/restart paths must not call this.
     */
    fun shutdown() {
        if (shutdown) return
        shutdown = true
        scope.cancel()
        try { appContext.unregisterReceiver(batteryReceiver) } catch (_: Exception) { }
        Handler(Looper.getMainLooper()).post {
            try { ProcessLifecycleOwner.get().lifecycle.removeObserver(this) } catch (_: Exception) { }
        }
    }

    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        when (event) {
            Lifecycle.Event.ON_START -> {
                isAppInBackground = false
                refreshProfile()
            }
            Lifecycle.Event.ON_STOP -> {
                isAppInBackground = true
                refreshProfile()
            }
            else -> Unit
        }
    }

    fun getScanSettings(): ScanSettings {
        val current = profile.value
        val builder = ScanSettings.Builder()
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)

        when (current.mode) {
            PowerMode.PERFORMANCE -> builder
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
                .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
            PowerMode.BALANCED -> builder
                .setScanMode(ScanSettings.SCAN_MODE_BALANCED)
                .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
                .setNumOfMatches(ScanSettings.MATCH_NUM_ONE_ADVERTISEMENT)
            PowerMode.POWER_SAVER,
            PowerMode.ULTRA_LOW_POWER -> builder
                .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
                .setMatchMode(ScanSettings.MATCH_MODE_STICKY)
                .setNumOfMatches(ScanSettings.MATCH_NUM_ONE_ADVERTISEMENT)
        }
        return builder.setReportDelay(0).build()
    }

    fun getAdvertiseSettings(): AdvertiseSettings = when (profile.value.mode) {
        PowerMode.PERFORMANCE -> AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(true).setTimeout(0).build()
        PowerMode.BALANCED -> AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(true).setTimeout(0).build()
        PowerMode.POWER_SAVER -> AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_POWER)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_LOW)
            .setConnectable(true).setTimeout(0).build()
        PowerMode.ULTRA_LOW_POWER -> AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_POWER)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_ULTRA_LOW)
            .setConnectable(true).setTimeout(0).build()
    }

    fun getMaxConnections(): Int = profile.value.ble.maxConnections

    fun getRSSIThreshold(): Int = when (profile.value.mode) {
        PowerMode.PERFORMANCE -> -95
        PowerMode.BALANCED -> -85
        PowerMode.POWER_SAVER -> -75
        PowerMode.ULTRA_LOW_POWER -> -65
    }

    /**
     * Turns "At a gig" on for [AtAGig.DURATION_MS] from now. False (and nothing changes) at or below
     * [AtAGig.END_BATTERY_PERCENT] battery.
     */
    fun startAtAGig(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (shutdown || !AtAGig.canStart(batteryLevel)) return false
        val until = AtAGig.untilFor(nowMs)
        synchronized(this) {
            AtAGigStore.save(appContext, until)
            _atAGigUntil.value = until
        }
        scheduleGigEnd(until)
        gigEvent(appContext, "gig_on")
        refreshProfile()
        return true
    }

    /** Turns "At a gig" off by hand (or Turn off / the wipes, which don't [count]). */
    fun stopAtAGig(count: Boolean = true) {
        val wasOn = synchronized(this) {
            val on = _atAGigUntil.value != null
            AtAGigStore.clear(appContext)
            _atAGigUntil.value = null
            on
        }
        gigTimer?.cancel()
        if (wasOn && count) gigEvent(appContext, "gig_off")
        refreshProfile()
    }

    fun batteryPercent(): Int = batteryLevel

    private fun scheduleGigEnd(untilMs: Long) {
        gigTimer?.cancel()
        gigTimer = scope.launch {
            kotlinx.coroutines.delay((untilMs - System.currentTimeMillis()).coerceAtLeast(0L))
            refreshProfile()
        }
    }

    /** Ends the gig when its time is up or the battery reached 15%. True while it still runs. */
    private fun gigStillOn(): Boolean {
        val end = synchronized(this) {
            val until = _atAGigUntil.value ?: return false
            val end = AtAGig.ended(until, System.currentTimeMillis(), batteryLevel) ?: return true
            AtAGigStore.clear(appContext)
            _atAGigUntil.value = null
            end
        }
        gigTimer?.cancel()
        gigEvent(appContext, if (end == AtAGig.End.BATTERY) "gig_ended_battery" else "gig_ended_time")
        return false
    }

    fun shouldUseDutyCycle(): Boolean = !profile.value.ble.continuousScan

    fun getPowerInfo(): String = profile.value.let { current ->
        buildString {
            appendLine("=== Power Manager Status ===")
            appendLine("Current Mode: ${current.mode}")
            appendLine("Battery Band: ${current.batteryBand} ($batteryLevel%)")
            appendLine("Is Charging: ${current.isCharging}")
            appendLine("App In Background: ${current.isBackground}")
            appendLine("Has Direct Peers: ${current.hasDirectPeers}")
            appendLine("At a gig until: ${_atAGigUntil.value ?: "off"}")
            appendLine("Wake boost: ${current.wakeBoost}")
            appendLine("BLE Scan: ${current.ble.scanOnMs}ms ON / ${current.ble.scanOffMs}ms OFF")
            appendLine("Max Connections: ${current.ble.maxConnections}")
        }
    }

    private fun refreshProfile() {
        if (shutdown) return
        val next = PowerProfileResolver.resolve(
            batteryLevel = batteryLevel,
            isCharging = isCharging,
            isBackground = isAppInBackground,
            hasDirectPeers = hasDirectPeers,
            closeRangeBoost = closeRangeBoost.active,
            atAGig = gigStillOn(),
            wakeBoost = wake.isActive(android.os.SystemClock.elapsedRealtime())
        )
        if (_profile.value != next) {
            Log.i(
                TAG,
                "Profile changed: mode=${next.mode}, battery=${next.batteryBand}, " +
                    "background=${next.isBackground}, directPeers=${next.hasDirectPeers}"
            )
            _profile.value = next
        }
    }

    private fun registerBatteryReceiver() {
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_BATTERY_CHANGED)
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
            }
            appContext.registerReceiver(batteryReceiver, filter)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register battery receiver: ${e.message}")
        }
    }
}

/**
 * Pure policy resolver so cadence and battery-boundary behavior can be tested without Android.
 */
internal object PowerProfileResolver {
    fun resolve(
        batteryLevel: Int,
        isCharging: Boolean,
        isBackground: Boolean,
        hasDirectPeers: Boolean,
        closeRangeBoost: Boolean = false,
        atAGig: Boolean = false,
        wakeBoost: Boolean = false
    ): PowerManager.RuntimePerformanceProfile {
        val batteryBand = when {
            batteryLevel <= AppConstants.Power.CRITICAL_BATTERY_PERCENT ->
                PowerManager.BatteryBand.CRITICAL
            batteryLevel <= AppConstants.Power.LOW_BATTERY_PERCENT ->
                PowerManager.BatteryBand.LOW
            else -> PowerManager.BatteryBand.NORMAL
        }

        val mode = when {
            isBackground && batteryBand == PowerManager.BatteryBand.CRITICAL ->
                PowerManager.PowerMode.ULTRA_LOW_POWER
            isBackground -> PowerManager.PowerMode.POWER_SAVER
            isCharging -> PowerManager.PowerMode.PERFORMANCE
            closeRangeBoost && batteryBand != PowerManager.BatteryBand.CRITICAL ->
                PowerManager.PowerMode.PERFORMANCE
            batteryBand == PowerManager.BatteryBand.CRITICAL ->
                PowerManager.PowerMode.ULTRA_LOW_POWER
            batteryBand == PowerManager.BatteryBand.LOW ->
                PowerManager.PowerMode.POWER_SAVER
            else -> PowerManager.PowerMode.BALANCED
        }

        val ble = when {
            // At a gig or wake on contact: one filtered scan that never pauses; the scan mode stays the mode's own.
            atAGig || wakeBoost ->
                PowerManager.BleSchedule(Long.MAX_VALUE, 0L, true)
            isBackground && hasDirectPeers ->
                PowerManager.BleSchedule(
                    scanOnMs = 1_000L,
                    scanOffMs = 29_000L,
                    continuousScan = false
                )
            isBackground ->
                PowerManager.BleSchedule(
                    scanOnMs = 1_000L,
                    scanOffMs = 59_000L,
                    continuousScan = false
                )
            mode == PowerManager.PowerMode.PERFORMANCE ->
                PowerManager.BleSchedule(Long.MAX_VALUE, 0L, true)
            mode == PowerManager.PowerMode.BALANCED ->
                PowerManager.BleSchedule(8_000L, 2_000L, false)
            mode == PowerManager.PowerMode.POWER_SAVER ->
                PowerManager.BleSchedule(2_000L, 28_000L, false)
            else ->
                PowerManager.BleSchedule(1_000L, 29_000L, false)
        }

        val announcementInterval = when {
            atAGig -> AtAGig.ANNOUNCE_INTERVAL_MS
            isBackground && batteryBand == PowerManager.BatteryBand.NORMAL -> 60_000L
            isBackground && batteryBand == PowerManager.BatteryBand.LOW -> 120_000L
            isBackground -> 300_000L
            mode == PowerManager.PowerMode.POWER_SAVER -> 60_000L
            mode == PowerManager.PowerMode.ULTRA_LOW_POWER -> 120_000L
            else -> 30_000L
        }

        val wifi = when {
            isBackground && batteryBand == PowerManager.BatteryBand.NORMAL ->
                wifi(10, 60, 60, 5, 5, 10)
            isBackground && batteryBand == PowerManager.BatteryBand.LOW ->
                wifi(20, 120, 120, 10, 10, 15)
            isBackground ->
                wifi(30, 180, 180, 15, 15, 20)
            mode == PowerManager.PowerMode.PERFORMANCE ->
                PowerManager.WifiAwareSchedule(2_000L, 20_000L, 15_000L, 120_000L, 90_000L, 300_000L)
            mode == PowerManager.PowerMode.BALANCED ->
                PowerManager.WifiAwareSchedule(5_000L, 30_000L, 30_000L, 180_000L, 120_000L, 300_000L)
            mode == PowerManager.PowerMode.POWER_SAVER ->
                PowerManager.WifiAwareSchedule(10_000L, 60_000L, 60_000L, 300_000L, 180_000L, 600_000L)
            else ->
                PowerManager.WifiAwareSchedule(15_000L, 90_000L, 90_000L, 600_000L, 300_000L, 900_000L)
        }

        val nostr = when {
            isBackground && batteryBand == PowerManager.BatteryBand.NORMAL ->
                PowerManager.NostrSchedule(300_000L, 330_000L, 300_000L)
            isBackground && batteryBand == PowerManager.BatteryBand.LOW ->
                PowerManager.NostrSchedule(600_000L, 660_000L, 600_000L)
            isBackground ->
                PowerManager.NostrSchedule(900_000L, 990_000L, 900_000L)
            mode == PowerManager.PowerMode.POWER_SAVER ->
                PowerManager.NostrSchedule(120_000L, 132_000L, 60_000L)
            mode == PowerManager.PowerMode.ULTRA_LOW_POWER ->
                PowerManager.NostrSchedule(300_000L, 330_000L, 120_000L)
            else ->
                PowerManager.NostrSchedule(40_000L, 80_000L, 30_000L)
        }

        return PowerManager.RuntimePerformanceProfile(
            mode = mode,
            batteryBand = batteryBand,
            isBackground = isBackground,
            isCharging = isCharging,
            hasDirectPeers = hasDirectPeers,
            ble = ble,
            meshAnnouncementIntervalMs = announcementInterval,
            wifiAware = wifi,
            nostr = nostr,
            wakeBoost = wakeBoost
        )
    }

    private fun wifi(
        tcpSeconds: Long,
        discoverySeconds: Long,
        maintenanceSeconds: Long,
        idleMinutes: Long,
        minRefreshMinutes: Long,
        staleMinutes: Long
    ) = PowerManager.WifiAwareSchedule(
        tcpKeepAliveMs = tcpSeconds * 1_000L,
        discoveryKeepAliveMs = discoverySeconds * 1_000L,
        connectionMaintenanceMs = maintenanceSeconds * 1_000L,
        discoveryIdleRefreshMs = idleMinutes * 60_000L,
        discoverySessionRefreshMinMs = minRefreshMinutes * 60_000L,
        discoveryStaleMs = staleMinutes * 60_000L
    )
}

/**
 * Reference count for the close-range boost; [onChange] runs when it turns on or off. The boost
 * stays on [holdMs] after the last release, so flickering in and out of close range does not
 * restart scanning each time (Android allows 5 scan starts per 30 s).
 */
internal class CloseRangeBoost(
    private val holdMs: Long = HOLD_MS,
    private val schedule: (Long, () -> Unit) -> Unit = { ms, run ->
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(run, ms)
    },
    private val onChange: () -> Unit = {},
) {
    private var holders = 0
    private var on = false
    val active: Boolean get() = synchronized(this) { on }

    fun acquire(): () -> Unit {
        val changed = synchronized(this) { holders++; if (on) false else { on = true; true } }
        if (changed) onChange()
        val released = java.util.concurrent.atomic.AtomicBoolean(false)
        return {
            if (released.compareAndSet(false, true)) {
                synchronized(this) { holders-- }
                schedule(holdMs) {
                    val off = synchronized(this) { if (holders == 0 && on) { on = false; true } else false }
                    if (off) onChange()
                }
            }
        }
    }

    companion object { const val HOLD_MS = 15_000L }
}
