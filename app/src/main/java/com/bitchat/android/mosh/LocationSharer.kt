package com.bitchat.android.mosh

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Looper
import android.util.Log

/**
 * Shares this phone's location with friends while sharing is on. Runs inside the mesh foreground
 * service (typed `location`), so it keeps going with the screen off. Uses the platform
 * LocationManager, not Play Services, to stay GPL-clean. Locations are never logged.
 */
class LocationSharer(private val context: Context) : LocationListener {
    private var lastSent: LocationUpdate? = null
    @Volatile private var running = false
    private var deniedLogged = false

    // 1.7.5 battery: ask less often while the phone is still ([LocationCadence]).
    private val sensors = context.getSystemService(Context.SENSOR_SERVICE) as? android.hardware.SensorManager
    private val motion = sensors?.getDefaultSensor(android.hardware.Sensor.TYPE_SIGNIFICANT_MOTION)
    private val cadence = LocationCadence(motionSensor = motion != null, startedAtMs = System.currentTimeMillis())
    private var intervalMs = 0L
    /** Android keeps the accuracy that was allowed when updates were asked for, so a later yes to precise needs a new request. */
    private var askedPrecise = false
    private fun precise() = context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
    private val motionListener = object : android.hardware.TriggerEventListener() {
        override fun onTrigger(event: android.hardware.TriggerEvent?) {
            cadence.onMotion(System.currentTimeMillis())
            armMotion()   // a trigger sensor fires once; ask again
            retune()
        }
    }

    private fun armMotion() { runCatching { if (motion != null) sensors?.requestTriggerSensor(motionListener, motion) } }

    private fun wantedIntervalMs(): Long = cadence.intervalMs(System.currentTimeMillis(),
        helpOn = MoshRuntime.isInitialised && MoshRuntime.help.activeAlertId != null,
        beingFound = System.currentTimeMillis() < fastUntilMs, findOpen = findOpenCount > 0)

    /** Re-asks Android at the right pace when it changed (moving, still, Help, a friend finding me). */
    @SuppressLint("MissingPermission")
    @Synchronized
    fun retune() {
        if (!running) return
        val want = wantedIntervalMs()
        if (want == intervalMs && askedPrecise == precise()) return
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        try {
            lm.removeUpdates(this)
            request(lm, want)
        } catch (_: SecurityException) { running = false }
    }

    @SuppressLint("MissingPermission")
    private fun request(lm: LocationManager, every: Long) {
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            if (lm.allProviders.contains(provider)) {
                lm.requestLocationUpdates(provider, every, 0f, this, Looper.getMainLooper())
            }
        }
        intervalMs = every
        askedPrecise = precise()
    }

    /** Safe to call again and again: the ticker retries every minute until permission is granted, and retunes. */
    @SuppressLint("MissingPermission")
    @Synchronized
    fun start() {
        instance = this
        if (running) { retune(); return }
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        try {
            request(lm, wantedIntervalMs())
            armMotion()
            running = true
            deniedLogged = false
            // A fresh fix can take minutes in a crowd. Start from the newest position Android already has
            // (its real age is kept, so Help widens its circle) instead of "location unknown".
            val now = System.currentTimeMillis()
            freshestRecent(
                listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
                    .filter { lm.allProviders.contains(it) }
                    .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
                    .map { it.time to it },
                now,
            )?.let { onLocationChanged(it) }
        } catch (e: SecurityException) {
            if (!deniedLogged) {
                Log.w(TAG, "Location permission missing; sharing paused")
                MoshMonitor.event(context, "permission_revoked")
                deniedLogged = true
            }
        }
    }

    @Synchronized
    fun stop() {
        if (!running) return
        (context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager)?.removeUpdates(this)
        runCatching { if (motion != null) sensors?.cancelTriggerSensor(motionListener, motion) }
        running = false
        intervalMs = 0L
    }

    override fun onLocationChanged(location: Location) {
        val now = System.currentTimeMillis()
        val update = LocationUpdate(
            lat = location.latitude,
            lon = location.longitude,
            accuracyM = if (location.hasAccuracy()) location.accuracy else 50f,
            // When the fix was taken, not when it reached us: a cached fix must not look fresh.
            takenAtMs = location.time.takeIf { it in 1..now } ?: now,
            batteryPct = batteryPct(),
        )
        // A coarse network fix must not replace a better GPS fix from the last 30 seconds.
        MoshRuntime.myLocation.value?.let { cur ->
            if (update.accuracyM > cur.accuracyM && update.takenAtMs - cur.takenAtMs < 30_000L) return
        }
        // Always: my own position feeds Help, Find and staying put, also once "Until 06:00" has passed.
        MoshRuntime.updateMyLocation(update)
        if (!MoshRuntime.isInitialised) return
        val prefs = MoshRuntime.prefs
        ShareUntil.check(prefs, now)
        val routes = runCatching { routes(prefs.shareLocation, MoshFindSession.seekers(), MoshFindSession.finding(), prefs.pausedFriends) }.getOrNull() ?: return
        runCatching { routes.direct.forEach { MoshRuntime.sender.send(update, it, search = true) } }
        if (!routes.friends) return
        if (shouldSend(lastSent, update, now)) {
            lastSent = update
            MoshRuntime.sendToFriends(update)
        }
    }

    @Deprecated("Required on API < 29")
    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {
        // One provider (for example network location) can be off while GPS works: only record a real outage.
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        if (!androidx.core.location.LocationManagerCompat.isLocationEnabled(lm)) MoshMonitor.event(context, "location_off")
    }

    private fun batteryPct(): Int {
        val intent: Intent? = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else 0
    }

    /** Who a fix goes to straight away ([direct]), and whether it also goes to every friend ([friends]). */
    data class Routes(val direct: Set<String>, val friends: Boolean)

    companion object {
        private const val TAG = "LocationSharer"

        /**
         * A friend finding me, and I said I'd stay put (1.7.5): every fix goes to them straight away, sharing or not.
         * I'm finding a friend (1.7.7): my fixes go to them straight away too, so their lit-up screen shows where I am, but
         * only with sharing on and not to a paused friend: they get my location anyway, just more often while I look.
         */
        fun routes(share: Boolean, seekers: Collection<String>, finding: Collection<String>, paused: Set<String>): Routes =
            Routes(seekers.toSet() + if (share) finding.toSet() - seekers.toSet() - paused else emptySet(), friends = share)
        const val UPDATE_INTERVAL_MS = LocationCadence.MOVING_MS

        @Volatile private var instance: LocationSharer? = null
        /** Until when a friend is finding me and I said I'd stay put: fixes every few seconds (1.7.5). */
        @Volatile var fastUntilMs: Long = 0L
            private set

        fun beFoundUntil(untilMs: Long) { fastUntilMs = untilMs; instance?.retune() }

        @Volatile private var findOpenCount = 0

        /** The Find page is on screen (or not): fixes every few seconds while it is, so I move on the compass. */
        @Synchronized fun findOpen(open: Boolean) {
            findOpenCount = (findOpenCount + if (open) 1 else -1).coerceAtLeast(0)
            instance?.retune()
        }

        /** My Help went on or off: change pace now, not at the next minute's tick. */
        fun retuneNow() { instance?.retune() }
    }
}
