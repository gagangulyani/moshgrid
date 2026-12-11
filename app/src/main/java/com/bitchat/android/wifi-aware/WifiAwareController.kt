package com.bitchat.android.wifiaware

import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import androidx.annotation.VisibleForTesting
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * WifiAwareController manages lifecycle and debug surfacing for the WifiAwareMeshService.
 * It starts/stops the service based on debug preferences and exposes simple flows for UI.
 */
object WifiAwareController {
    private const val TAG = "WifiAwareController"
    private const val MAX_RESTART_ATTEMPTS = 15
    private const val RESTART_RETRY_DELAY_MS = 2_000L

    private var service: WifiAwareMeshService? = null
    private var appContext: Context? = null
    private val lifecycleLock = Any()
    private var starting = false
    private val restartInFlight = AtomicBoolean(false)
    private val restartRequested = AtomicBoolean(false)
    // Monotonic. A deadline rather than a delay, so a request coalesced into a running loop
    // still holds that loop back; the latest deadline requested wins.
    private val restartNotBeforeMs = AtomicLong(Long.MIN_VALUE)
    private var awareReceiverRegistered = false
    private var lastBlockedReason: String? = null

    /**
     * How many hotspot sessions currently need the radio.
     *
     * Wi-Fi Aware (NAN) and Wi-Fi Direct (P2P) cannot hold interfaces at the same time on
     * common chipsets — the HAL fails to create the P2P iface and every createGroup is
     * answered with BUSY. A non-zero count also blocks [startIfPossible], so a resume or
     * mesh-service restart cannot bring Aware back while a hotspot is up.
     *
     * A count rather than a flag because teardown is asynchronous and sessions can
     * overlap. Callers receive a once-releasable [HotspotLease], so one session cannot
     * accidentally consume another session's hold.
     */
    private val hotspotHolds = AtomicInteger(0)

    /** True while any hotspot session still needs the radio. */
    @VisibleForTesting
    internal fun isHeldForHotspot(): Boolean = hotspotHolds.get() > 0

    /**
     * MoshGrid battery rest: true while Bluetooth is on and has seen no MoshGrid phone for a
     * while ([WifiAwareIdlePolicy]). Separate from the hotspot hold; either keeps Aware down.
     * Never changes the user's on/off choice.
     */
    @Volatile private var idlePaused = false
    private val _resting = MutableStateFlow(false)
    val resting: StateFlow<Boolean> = _resting.asStateFlow()

    internal fun isIdlePaused(): Boolean = idlePaused

    /** What the battery rule wants; an accepted Find session ([acquireFindHold]) overrides it. */
    @Volatile private var idleWanted = false
    private val findHolds = AtomicInteger(0)

    fun setIdlePaused(paused: Boolean) {
        idleWanted = paused
        applyRest()
    }

    /**
     * Close-range Find (design §3.6b): while a session is accepted, Wi-Fi Aware stays up even if
     * Bluetooth sees nobody. Find takes a hold; it never flips the user's switch.
     */
    fun acquireFindHold(): AutoCloseable {
        findHolds.incrementAndGet()
        applyRest()
        val closed = AtomicBoolean(false)
        return AutoCloseable {
            if (closed.compareAndSet(false, true)) {
                // The Find session ended: friends given up on get a fresh start next time.
                if (findHolds.decrementAndGet() == 0) clearRangingStates()
                applyRest()
            }
        }
    }

    @VisibleForTesting
    internal fun resetFindHoldsForTest() { findHolds.set(0); idleWanted = false; clearRangingStates(); applyRest() }

    @Synchronized
    private fun applyRest() {
        val paused = idleWanted && findHolds.get() == 0
        if (idlePaused == paused) return
        idlePaused = paused
        _resting.value = paused
        if (paused) {
            Log.i(TAG, "No MoshGrid phone near over Bluetooth; resting Wi-Fi Aware discovery")
            stop()
        } else {
            Log.i(TAG, "MoshGrid phone near (or Bluetooth off); resuming Wi-Fi Aware")
            restartIfStillEnabled()
        }
    }

    @Volatile private var watchingBluetooth = false

    /**
     * Rests Wi-Fi Aware while Bluetooth is on and sees no MoshGrid phone. [nearby] is how many
     * MoshGrid phones Bluetooth is connected to; [bluetoothOn] is read too, because a radio
     * toggle alone does not change [nearby]. Starting counts as "just seen", so Bluetooth gets
     * [WifiAwareIdlePolicy.GRACE_MS] to find someone before Aware rests.
     */
    fun watchBluetooth(nearby: StateFlow<Int>, bluetoothOn: () -> Boolean) {
        synchronized(lifecycleLock) { if (watchingBluetooth) return; watchingBluetooth = true }
        var lastSeenMs: Long = System.currentTimeMillis()
        fun evaluate() {
            val now = System.currentTimeMillis()
            val n = nearby.value
            if (n > 0) lastSeenMs = now
            val on = runCatching(bluetoothOn).getOrDefault(true)
            appContext?.let { refreshCapabilityHints(it) }
            setIdlePaused(!WifiAwareIdlePolicy.shouldRun(on, n, _connectedPeers.value.size, lastSeenMs, now))
        }
        scope.launch { nearby.collect { evaluate() } }
        scope.launch { while (true) { kotlinx.coroutines.delay(30_000); evaluate() } }
    }

    private fun heldForHotspot(): Boolean = isHeldForHotspot() || idlePaused

    private val rangingLock = Any()

    /**
     * Kill switch for close-range Find's Wi-Fi RTT. While false, [rangeTo] emits nothing and
     * never measures, and the responder can't be turned on. Off by default.
     */
    @Volatile var rangingEnabled: Boolean = false
        private set

    fun setRangingEnabled(enabled: Boolean): Unit = synchronized(rangingLock) {
        if (rangingEnabled == enabled) return
        if (!enabled) {
            // Leave nothing answering: the responder goes off before the switch does.
            if (rangingResponder) {
                rangingResponder = false
                applyResponder(false)
            }
            rangingEnabled = false
            clearRangingStates()
        } else {
            rangingEnabled = true
            syncResponder()
        }
        appContext?.let { refreshCapabilityHints(it) }
    }

    /**
     * Whether this phone answers Wi-Fi RTT ranging from friends (the publisher's
     * setRangingEnabled). Off except during an accepted close-range Find session,
     * and never while [rangingEnabled] is false or the phone has no Wi-Fi RTT.
     */
    @Volatile var rangingResponder: Boolean = false
        private set

    /** Whether this phone has Wi-Fi RTT. A seam for tests. */
    @VisibleForTesting
    internal var rttFeature: () -> Boolean = ::defaultRttFeature
    private fun defaultRttFeature(): Boolean = appContext?.let(RttSupport::hasFeature) == true

    private var responderHolds = 0  // guarded by rangingLock

    /**
     * Close-range Find: answer friends' Wi-Fi RTT ranging while any accepted Find session holds
     * this. The responder is on only while a hold is open, [rangingEnabled] is true and the phone
     * has Wi-Fi RTT. Close the hold when the session ends or expires; closing twice is harmless.
     */
    fun acquireRangingResponder(): AutoCloseable {
        synchronized(rangingLock) { responderHolds++; syncResponder() }
        val closed = AtomicBoolean(false)
        return AutoCloseable {
            if (closed.compareAndSet(false, true)) {
                synchronized(rangingLock) { responderHolds--; syncResponder() }
            }
        }
    }

    /** Must hold rangingLock. Changes the responder only while the switch is on. */
    private fun syncResponder() {
        if (!rangingEnabled) return
        val want = responderHolds > 0 && rttFeature()
        if (rangingResponder == want) return
        rangingResponder = want
        applyResponder(want)
    }

    private fun applyResponder(enabled: Boolean) {
        runCatching { synchronized(lifecycleLock) { service }?.updateRangingResponder(enabled) }
            .onFailure { Log.w(TAG, "Couldn't update ranging responder: ${it.javaClass.simpleName}") }
    }

    private val _rangingStates = MutableStateFlow<Map<String, RangingState>>(emptyMap())
    /** How ranging to each friend is going, by peer ID. Cleared when the Find session ends. */
    val rangingStates: StateFlow<Map<String, RangingState>> = _rangingStates.asStateFlow()
    private val rangingFailures = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun rangingState(peerID: String): RangingState = _rangingStates.value[peerID] ?: RangingState.Trying

    private fun setRangingState(peerID: String, state: RangingState) =
        _rangingStates.update { it + (peerID to state) }

    private fun clearRangingStates() {
        rangingFailures.clear()
        _rangingStates.value = emptyMap()
    }

    /** One ranging try. A seam for tests. */
    @VisibleForTesting
    internal var rangeAttempt: suspend (String) -> RangeAttempt = { rangeOnce(it) }

    @VisibleForTesting
    internal fun resetRangingSeamsForTest() {
        synchronized(rangingLock) { responderHolds = 0 }
        rttFeature = ::defaultRttFeature
        rangeAttempt = { rangeOnce(it) }
        clearRangingStates()
    }

    // Android times a request to a Wi-Fi Aware peer out after about 10 s.
    private const val RANGE_TIMEOUT_MS = 11_000L

    /**
     * Distance to [peerID] over Wi-Fi RTT while collected (close-range Find, foreground only),
     * one sample about every [RangeBackoff.INTERVAL_MS]. Emits null when this friend can't be
     * ranged right now: no live Wi-Fi Aware discovery with them, no RTT on this phone, or a failed
     * reading. Failing friends are retried more slowly ([RangeBackoff]); after
     * [RangeBackoff.GIVE_UP_FAILURES] failures in a row the flow emits a last null and ends, and
     * the friend stays [RangingState.GaveUp] until the Find session ends.
     * Emits nothing, and ends, while [rangingEnabled] is false.
     */
    fun rangeTo(peerID: String): kotlinx.coroutines.flow.Flow<RangeSample?> = kotlinx.coroutines.flow.flow {
        while (rangingEnabled) {  // also ends when the collector is cancelled (delay throws)
            if (rangingState(peerID) == RangingState.GaveUp) {
                emit(null)
                return@flow
            }
            val attempt = rangeAttempt(peerID)
            if (!rangingEnabled) return@flow  // switched off mid-try: drop the reading
            val failures = when (attempt) {
                is RangeAttempt.Measured -> 0
                RangeAttempt.Failed -> (rangingFailures[peerID] ?: 0) + 1
                RangeAttempt.NoHandle, RangeAttempt.Unsupported -> rangingFailures[peerID] ?: 0
            }
            rangingFailures[peerID] = failures
            val gap = RangeBackoff.gapMs(failures)
            setRangingState(peerID, when {
                gap == null -> RangingState.GaveUp
                attempt is RangeAttempt.Measured -> RangingState.Working
                attempt == RangeAttempt.Unsupported -> RangingState.Unsupported
                else -> RangingState.Trying
            })
            emit((attempt as? RangeAttempt.Measured)?.sample)
            delay(gap ?: return@flow)
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private suspend fun rangeOnce(peerID: String): RangeAttempt {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.P) return RangeAttempt.Unsupported
        val ctx = appContext ?: return RangeAttempt.Unsupported
        val handle = synchronized(lifecycleLock) { service }?.rangingHandle(peerID) ?: return RangeAttempt.NoHandle
        if (!RttSupport.evaluate(ctx).usable) return RangeAttempt.Unsupported
        val rtt = ctx.getSystemService(android.net.wifi.rtt.WifiRttManager::class.java) ?: return RangeAttempt.Unsupported
        val request = android.net.wifi.rtt.RangingRequest.Builder().addWifiAwarePeer(handle).build()
        if (!rangingEnabled) return RangeAttempt.Unsupported  // last check before the radio
        val sample = kotlinx.coroutines.withTimeoutOrNull(RANGE_TIMEOUT_MS) {
            kotlinx.coroutines.suspendCancellableCoroutine { cont ->
                fun done(sample: RangeSample?) { if (cont.isActive) cont.resumeWith(Result.success(sample)) }
                try {
                    rtt.startRanging(request, ctx.mainExecutor, object : android.net.wifi.rtt.RangingResultCallback() {
                        override fun onRangingResults(results: List<android.net.wifi.rtt.RangingResult>) {
                            val r = results.firstOrNull()
                            // The other getters throw on a failed result, so check the status first.
                            done(r?.takeIf { it.status == android.net.wifi.rtt.RangingResult.STATUS_SUCCESS }
                                ?.let { RangeSample.of(it.status, it.distanceMm, it.distanceStdDevMm, it.rangingTimestampMillis) })
                        }
                        override fun onRangingFailure(code: Int) = done(null)
                    })
                } catch (e: SecurityException) {
                    // The device test for design §3.6a watches for this: ranging refused with neverForLocation.
                    Log.w(TAG, "Wi-Fi RTT refused: permission")
                    runCatching { com.bitchat.android.mosh.MoshMonitor.event(ctx, "rtt_permission_denied") }
                    done(null)
                } catch (e: Exception) {
                    Log.w(TAG, "Wi-Fi RTT failed: ${e.javaClass.simpleName}")
                    done(null)
                }
            }
        }
        return sample?.let { RangeAttempt.Measured(it) } ?: RangeAttempt.Failed
    }

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _supported = MutableStateFlow(false)
    val supported: StateFlow<Boolean> = _supported.asStateFlow()

    private val _available = MutableStateFlow(false)
    val available: StateFlow<Boolean> = _available.asStateFlow()

    private val _supportStatus = MutableStateFlow<WifiAwareSupport.Status?>(null)
    val supportStatus: StateFlow<WifiAwareSupport.Status?> = _supportStatus.asStateFlow()

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    // Simple debug surfacing
    private val _connectedPeers = MutableStateFlow<Map<String, String>>(emptyMap()) // peerID -> ip
    val connectedPeers: StateFlow<Map<String, String>> = _connectedPeers.asStateFlow()

    private val _knownPeers = MutableStateFlow<Map<String, String>>(emptyMap()) // peerID -> nickname
    val knownPeers: StateFlow<Map<String, String>> = _knownPeers.asStateFlow()

    private val _discoveredPeers = MutableStateFlow<Set<String>>(emptySet())
    val discoveredPeers: StateFlow<Set<String>> = _discoveredPeers.asStateFlow()

    fun initialize(context: Context, enabledByDefault: Boolean) {
        appContext = context.applicationContext
        val status = refreshSupportStatus(appContext!!)
        if (status.supported) {
            registerAwareStateReceiver(appContext!!)
        } else {
            Log.i(TAG, "Wi-Fi Aware unsupported: ${status.reason}")
        }
        setEnabled(enabledByDefault)
        // Wi-Fi distance stays off ([rangingEnabled] defaults to false) until a two-phone test works (1.8, plan W6.2).
        // The 1.7.x "Precise distance (test)" switch is gone; its saved choice (mosh_find/precise_distance) is ignored.
    }

    internal fun publishDebugSnapshot(
        connected: Map<String, String>,
        known: Map<String, String>,
        discovered: Set<String>
    ) {
        _connectedPeers.value = connected
        _knownPeers.value = known
        _discoveredPeers.value = discovered
    }

    private fun clearDebugSnapshot() {
        publishDebugSnapshot(emptyMap(), emptyMap(), emptySet())
    }

    fun setEnabled(value: Boolean) {
        _enabled.value = value
        appContext?.let { refreshCapabilityHints(it) }
        if (value) startIfPossible() else stop()
    }

    /**
     * A session-scoped claim on the Wi-Fi radio.
     *
     * Closing the same lease twice is a no-op; raw decrements are intentionally not
     * exposed because lifecycle retries and duplicate teardown calls must not release a
     * different hotspot session's hold.
     */
    class HotspotLease internal constructor(
        private val releaseAction: () -> Unit
    ) : AutoCloseable {
        private val released = AtomicBoolean(false)

        override fun close() {
            if (released.compareAndSet(false, true)) {
                releaseAction()
            }
        }
    }

    /**
     * Releases the Wi-Fi radio so a Wi-Fi Direct hotspot can create its P2P interface,
     * and prevents Aware restarting until the returned lease is closed.
     *
     * Counted because a second share can start while the first is still cleaning up.
     */
    fun acquireHotspotLease(): HotspotLease {
        if (hotspotHolds.getAndIncrement() == 0) {
            Log.i(TAG, "Holding Wi-Fi Aware down so the hotspot can use the radio")
            stop()
        }
        return HotspotLease(::releaseHotspotLease)
    }

    private fun releaseHotspotLease() {
        var remaining: Int
        while (true) {
            val current = hotspotHolds.get()
            if (current == 0) return
            remaining = current - 1
            if (hotspotHolds.compareAndSet(current, remaining)) break
        }

        if (remaining != 0) {
            Log.d(TAG, "Hotspot finished, but $remaining other hold(s) remain")
            return
        }

        Log.i(TAG, "Hotspot finished; restoring Wi-Fi Aware if enabled")
        restartIfStillEnabled()
    }

    @VisibleForTesting
    internal fun resetHotspotLeasesForTest() {
        hotspotHolds.set(0)
    }

    fun startIfPossible() {
        val reusableService = synchronized(lifecycleLock) {
            if (!_enabled.value) return
            if (heldForHotspot()) {
                Log.d(TAG, "Not starting Wi-Fi Aware: held down for the hotspot")
                return
            }
            val existing = service
            if (existing?.isRunning() == true) {
                _running.value = true
                return
            }
            if (starting) return
            starting = true
            existing
        }

        val ctx = appContext ?: run {
            synchronized(lifecycleLock) { starting = false }
            return
        }

        val status = refreshSupportStatus(ctx)
        if (!status.supported) {
            val reason = status.reason ?: "not supported"
            Log.w(TAG, "Wi‑Fi Aware unsupported; not starting ($reason)")
            addBlockedDebugMessage("unsupported:$reason", "Wi-Fi Aware not supported on this device ($reason)")
            synchronized(lifecycleLock) { starting = false }
            return
        }

        val awareManager = WifiAwareSupport.getManager(ctx)
        if (awareManager == null || !status.available) {
            Log.w(TAG, "Wi-Fi Aware is not currently available; not starting")
            addBlockedDebugMessage("unavailable", "Wi-Fi Aware is not available right now")
            synchronized(lifecycleLock) { starting = false }
            return
        }

        // Check system location setting: WifiAwareManager.attach() throws SecurityException if disabled
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager
        val locationEnabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lm?.isLocationEnabled == true
        } else {
            @Suppress("DEPRECATION")
            lm?.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) == true ||
            lm?.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER) == true
        }

        if (!locationEnabled) {
            Log.w(TAG, "Location services are disabled; Wi-Fi Aware cannot start.")
            addBlockedDebugMessage("location-disabled", "Enable Location Services to start Wi-Fi Aware")
            synchronized(lifecycleLock) { starting = false }
            return
        }

        // Android 13+: require NEARBY_WIFI_DEVICES runtime permission
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.NEARBY_WIFI_DEVICES) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!granted) {
                Log.w(TAG, "Missing NEARBY_WIFI_DEVICES permission; not starting Wi‑Fi Aware")
                addBlockedDebugMessage("missing-nearby-wifi", "Grant Nearby Wi-Fi Devices to start Wi-Fi Aware")
                synchronized(lifecycleLock) { starting = false }
                return
            }
        }
        if (!_enabled.value || heldForHotspot()) {
            synchronized(lifecycleLock) { starting = false }
            return
        }
        try {
            val startedService = reusableService ?: run {
                Log.i(TAG, "Instantiating WifiAwareMeshService...")
                WifiAwareMeshService(ctx)
            }
            startedService.startServices()

            // Test the hold inside the same lock that publishes the service, and that
            // stop() takes. Testing it outside leaves a window where acquiring a lease
            // sets the flag and stop() finds nothing published yet, and this block then
            // publishes anyway — resurrecting NAN while the hotspot owns the radio.
            // Ordering holds because acquireHotspotLease() increments before calling
            // stop(): either we see the flag here, or stop() sees our published service.
            //
            // stop() withdraws an instance by clearing `service`. A reused instance it took
            // during this attempt is being torn down and must not be published again.
            var retainedForRetry = false
            val published = synchronized(lifecycleLock) {
                val withdrawn = reusableService != null && service !== reusableService
                val canPublish = !heldForHotspot() && !withdrawn && startedService.isRunning()
                if (canPublish) {
                    service = startedService
                    _running.value = true
                } else {
                    if (heldForHotspot() && service === startedService) service = null
                    // A reused instance can defer its start while recovery cleanup finishes.
                    // Keep it for the next attempt: it was never shut down, so replacing it
                    // would orphan it next to a second instance.
                    retainedForRetry = service === startedService
                    _running.value = false
                }
                canPublish
            }

            if (published) {
                try { com.bitchat.android.service.MeshServiceHolder.unifiedMeshService?.refreshDelegates() } catch (_: Exception) { }
                clearBlockedDebugMessage()
                try { com.bitchat.android.ui.debug.DebugSettingsManager.getInstance().addDebugMessage(com.bitchat.android.ui.debug.DebugMessage.SystemMessage("Wi‑Fi Aware started")) } catch (_: Exception) {}
            } else {
                // stopServices() can block, so keep it out of the lock.
                val heldForHotspot = heldForHotspot()
                if (!retainedForRetry) {
                    try { startedService.stopServices() } catch (_: Exception) { }
                }
                if (heldForHotspot) {
                    Log.i(TAG, "Abandoned Wi-Fi Aware start: hotspot claimed the radio")
                }
                val detail = if (heldForHotspot) "held down for the hotspot" else "did not start"
                try { com.bitchat.android.ui.debug.DebugSettingsManager.getInstance().addDebugMessage(com.bitchat.android.ui.debug.DebugMessage.SystemMessage("Wi‑Fi Aware $detail")) } catch (_: Exception) {}
            }
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to start WifiAwareMeshService", e)
            _running.value = false
            try { com.bitchat.android.ui.debug.DebugSettingsManager.getInstance().addDebugMessage(com.bitchat.android.ui.debug.DebugMessage.SystemMessage("Wi‑Fi Aware failed to start: ${e.message}")) } catch (_: Exception) {}
        } finally {
            synchronized(lifecycleLock) { starting = false }
        }
    }

    fun stop() {
        val stopped = synchronized(lifecycleLock) {
            val current = service
            service = null
            starting = false
            _running.value = false
            current
        }
        try { stopped?.stopServices() } catch (_: Exception) { }
        try { com.bitchat.android.services.AppStateStore.clearTransportPeers("WIFI") } catch (_: Exception) { }
        clearDebugSnapshot()
        try { com.bitchat.android.ui.debug.DebugSettingsManager.getInstance().addDebugMessage(com.bitchat.android.ui.debug.DebugMessage.SystemMessage("Wi‑Fi Aware stopped")) } catch (_: Exception) {}
    }

    internal fun onServiceStopped(stoppedService: WifiAwareMeshService) {
        synchronized(lifecycleLock) {
            if (service !== stoppedService) return
            service = null
            _running.value = false
            try { com.bitchat.android.services.AppStateStore.clearTransportPeers("WIFI") } catch (_: Exception) { }
            clearDebugSnapshot()
        }
    }

    /**
     * Records that the published service lost its sessions but was not shut down.
     *
     * Unlike [onServiceStopped] this keeps the reference: the instance still owns its scope
     * and core, and [startIfPossible] resumes it. Clearing [running] is what lets
     * [restartIfStillEnabled] act.
     */
    internal fun onServiceInterrupted(interruptedService: WifiAwareMeshService) {
        synchronized(lifecycleLock) {
            if (service !== interruptedService) return
            _running.value = false
            clearDebugSnapshot()
        }
    }

    /**
     * Schedules a restart of the Wi-Fi Aware transport. Concurrent requests are coalesced into
     * a single in-flight loop that retries with backoff. This is important because a single fixed
     * delay can land while the service is still tearing down (recoveryInProgress), in which case
     * startServices() defers and we must try again rather than give up.
     */
    internal fun restartIfStillEnabled(delayMs: Long = 0L) {
        // Record the request before coalescing. A request that arrives while a loop is
        // already running — the final lease closing during a loop that has been
        // burning attempts against the hold — would otherwise be dropped, and the old
        // loop would exhaust MAX_RESTART_ATTEMPTS without ever seeing the cleared hold,
        // leaving Aware down despite the user's setting.
        restartNotBeforeMs.accumulateAndGet(monotonicNowMs() + delayMs) { current, requested ->
            maxOf(current, requested)
        }
        restartRequested.set(true)

        if (!restartInFlight.compareAndSet(false, true)) {
            Log.d(TAG, "Restart already in flight; coalescing request")
            return
        }
        scope.launch {
            try {
                awaitRestartDeadline()
                do {
                    // Consume the request before working, so anything arriving during
                    // the attempts below schedules another pass.
                    restartRequested.set(false)
                    var attempt = 0
                    while (_enabled.value && !_running.value && attempt < MAX_RESTART_ATTEMPTS) {
                        // A failure answered during the previous attempt may have moved this.
                        awaitRestartDeadline()
                        if (!_enabled.value || _running.value) break
                        val ctx = appContext
                        if (ctx != null && !refreshSupportStatus(ctx).supported) break
                        startIfPossible()
                        if (_running.value) break
                        attempt++
                        delay(RESTART_RETRY_DELAY_MS)
                    }
                } while (restartRequested.get() && _enabled.value && !_running.value)
            } finally {
                restartInFlight.set(false)
            }

            // A request landing between the loop exiting and the flag clearing finds
            // restartInFlight still set and returns; pick it up here. Terminates because
            // each pass consumes the flag before doing any work.
            if (restartRequested.get() && _enabled.value && !_running.value) {
                restartIfStillEnabled()
            }
        }
    }

    private fun monotonicNowMs(): Long = System.nanoTime() / 1_000_000L

    /** Re-reads the deadline after each wait, since a coalesced request can extend it. */
    private suspend fun awaitRestartDeadline() {
        while (true) {
            val remainingMs = restartNotBeforeMs.get().let { deadline ->
                val now = monotonicNowMs()
                if (deadline <= now) 0L else deadline - now
            }
            if (remainingMs == 0L) return
            delay(remainingMs)
        }
    }

    /**
     * Listens for system Wi-Fi Aware availability changes. Aware can flip off/on at runtime
     * (Wi-Fi toggling, hotspot/SoftAP, location changes); without this we would only recover on
     * an unrelated trigger.
     */
    private fun registerAwareStateReceiver(ctx: Context) {
        if (awareReceiverRegistered) return
        if (!refreshSupportStatus(ctx).supported) return
        try {
            ctx.registerReceiver(object : android.content.BroadcastReceiver() {
                override fun onReceive(c: Context?, intent: android.content.Intent?) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                        intent?.action == android.net.wifi.rtt.WifiRttManager.ACTION_WIFI_RTT_STATE_CHANGED
                    ) {
                        refreshCapabilityHints(ctx)  // only the rtt bit can have changed
                        return
                    }
                    val status = refreshSupportStatus(ctx)
                    Log.i(TAG, "Wi-Fi Aware availability changed: supported=${status.supported} available=${status.available} enabled=${_enabled.value} running=${_running.value}")
                    if (status.available) {
                        if (_enabled.value) restartIfStillEnabled(500)
                    } else if (_running.value) {
                        // Aware went away; tear down cleanly so we can re-attach when it returns.
                        // Note: this does not change the enabled preference.
                        stop()
                    }
                }
            }, awareStateFilter())
            awareReceiverRegistered = true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register Wi-Fi Aware state receiver: ${e.message}")
        }
    }

    /** Advertise the rtt capability only while the switch is on and this phone's Wi-Fi RTT works. */
    @VisibleForTesting
    internal fun rttHint(switchOn: Boolean, rtt: RttSupport.Status): Boolean = switchOn && rtt.feature && rtt.available

    /** Wi-Fi Aware availability, plus Wi-Fi RTT availability so the rtt capability bit stays true. */
    @VisibleForTesting
    internal fun awareStateFilter(): android.content.IntentFilter =
        android.content.IntentFilter(android.net.wifi.aware.WifiAwareManager.ACTION_WIFI_AWARE_STATE_CHANGED).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                addAction(android.net.wifi.rtt.WifiRttManager.ACTION_WIFI_RTT_STATE_CHANGED)
            }
        }

    private fun refreshSupportStatus(ctx: Context): WifiAwareSupport.Status {
        val status = WifiAwareSupport.evaluate(ctx)
        _supported.value = status.supported
        _available.value = status.available
        _supportStatus.value = status
        refreshCapabilityHints(ctx, status)
        return status
    }

    /**
     * Announcement hints (PeerCapabilities.MOSH_WIFI_AWARE / MOSH_WIFI_RTT): what this phone can do
     * right now, from a runtime probe (no phone list exists). Refreshed on Aware state changes, on
     * the switch, and every 30 s with the Bluetooth watch.
     */
    private fun refreshCapabilityHints(ctx: Context, status: WifiAwareSupport.Status = WifiAwareSupport.evaluate(ctx)) {
        runCatching {
            val permitted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.NEARBY_WIFI_DEVICES) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            val aware = status.supported && status.available && _enabled.value && permitted
            val rtt = rttHint(rangingEnabled, RttSupport.evaluate(ctx))
            com.bitchat.android.model.PeerCapabilities.setRuntimeHints(aware, rtt)
        }
    }

    private fun addBlockedDebugMessage(key: String, message: String) {
        if (lastBlockedReason == key) return
        lastBlockedReason = key
        try {
            com.bitchat.android.ui.debug.DebugSettingsManager.getInstance()
                .addDebugMessage(com.bitchat.android.ui.debug.DebugMessage.SystemMessage(message))
        } catch (_: Exception) { }
    }

    private fun clearBlockedDebugMessage() {
        lastBlockedReason = null
    }

    fun getService(): WifiAwareMeshService? = service
}
