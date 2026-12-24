package com.bitchat.android.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.bitchat.android.MainActivity
import com.bitchat.android.R
import com.bitchat.android.mesh.BluetoothMeshService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

class MeshForegroundService : Service() {

    companion object {
        private const val CHANNEL_ID = "bitchat_mesh_service"
        private const val NOTIFICATION_ID = 10001
        private const val RESUME_CHANNEL_ID = "mosh_resume_location"
        private const val RESUME_NOTIFICATION_ID = 10002

        const val ACTION_START = "com.bitchat.android.service.START"
        const val ACTION_STOP = "com.bitchat.android.service.STOP"
        const val ACTION_QUIT = "com.bitchat.android.service.QUIT"
        const val ACTION_UPDATE_NOTIFICATION = "com.bitchat.android.service.UPDATE_NOTIFICATION"

        /** True from onCreate to onDestroy. Same process as the app, so a freshly woken process reads false. */
        @Volatile var running = false
            private set

        /** Returns true when the service start request was accepted. */
        fun start(context: Context): Boolean {
            // Turned off by the person: nothing starts it again until they tap "Turn on" (boot, update, replies).
            if (com.bitchat.android.mosh.TurnOff.isOff(context)) return false
            val intent = Intent(context, MeshForegroundService::class.java).apply { action = ACTION_START }

            // Only launch as an FGS when onStartCommand can promote immediately.
            val shouldStartForeground = shouldStartAsForeground(context)

            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (shouldStartForeground) {
                    try {
                        context.startForegroundService(intent)
                        true
                    } catch (e: IllegalStateException) {
                        // Android refuses a foreground start from the background (for example a
                        // BOOT_COMPLETED replayed when a stopped app is next started). That must
                        // not crash the app; the next activity start or tick retries.
                        Log.w("MeshForegroundService", "Foreground start refused: ${e.javaClass.simpleName}")
                        // With the exception: its type and stack say which start-up path Android refused.
                        com.bitchat.android.mosh.MoshMonitor.event(context, "service_start_blocked", e = e)
                        false
                    } catch (_: SecurityException) {
                        Log.i("MeshForegroundService", "Foreground service permission no longer available")
                        false
                    }
                } else {
                    android.util.Log.i(
                        "MeshForegroundService",
                        "Not starting service on API>=26 (shouldStartForeground=$shouldStartForeground)"
                    )
                    false
                }
            } else {
                if (MeshServicePreferences.isBackgroundEnabled(true)) {
                    context.startService(intent)
                    true
                } else {
                    android.util.Log.i("MeshForegroundService", "Background disabled; not starting service (pre-O)")
                    false
                }
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, MeshForegroundService::class.java).apply { action = ACTION_STOP }
            context.startService(intent)
        }

        private fun shouldStartAsForeground(context: Context): Boolean {
            return MeshServicePreferences.isBackgroundEnabled(true) && mayRun(context)
        }

        /**
         * 1.8.1: it runs once setup is done, whatever Android was allowed: without Bluetooth, Alerts and messages still
         * travel over the internet, and an Alert promises repeats. Android accepts the connectedDevice type without the
         * Bluetooth permission because the manifest has CHANGE_NETWORK_STATE.
         */
        internal fun mayRun(context: Context): Boolean =
            (com.bitchat.android.mosh.MoshRuntime.isInitialised && com.bitchat.android.mosh.MoshRuntime.prefs.onboardingDone) ||
                hasBluetoothPermissionsStatic(context)

        private fun hasBluetoothPermissionsStatic(ctx: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.BLUETOOTH_ADVERTISE) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
                androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
                androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.BLUETOOTH_SCAN) == android.content.pm.PackageManager.PERMISSION_GRANTED
            } else {
                val fine = androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
                val coarse = androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
                fine || coarse
            }
        }

    }

    private lateinit var notificationManager: NotificationManagerCompat
    private lateinit var peerAvailabilityNotifier: PeerAvailabilityNotifier
    private var updateJob: Job? = null
    private val meshService: BluetoothMeshService?
        get() = MeshServiceHolder.meshService
    private val unifiedMeshService: com.bitchat.android.mesh.MeshService?
        get() = MeshServiceHolder.unifiedMeshService
    private val serviceJob = Job()
    // Service lifecycle callbacks and notification state are main-thread confined.
    private val scope = CoroutineScope(Dispatchers.Main.immediate + serviceJob)
    private var isInForeground: Boolean = false
    /** False when Android left location out of the foreground type (a start from the background, after a reboot or update). */
    private var hasLocationType: Boolean = false
    private val moshTicker by lazy { com.bitchat.android.mosh.MoshTicker(applicationContext, scope) }
    private var isShuttingDown: Boolean = false
    private var lastNotifiedPeerCount: Int? = null
    private var lastNote: com.bitchat.android.mosh.NoteCopy.Note? = null
    private var lookingJob: kotlinx.coroutines.Job? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        com.bitchat.android.mosh.Watchdog.arm(applicationContext)
        // Running again: a "MoshGrid is off" notice is no longer true. Then, back after a stop with nobody looking: say so once.
        com.bitchat.android.mosh.StopAlert.clear(applicationContext)
        com.bitchat.android.mosh.StopAlert.maybeTell(applicationContext, com.bitchat.android.mosh.StopAlert.Kind.WAS_OFF)
        notificationManager = NotificationManagerCompat.from(this)
        peerAvailabilityNotifier = PeerAvailabilityNotifier(
            context = applicationContext,
            scope = scope,
            isAppCurrentlyInBackground = {
                !ProcessLifecycleOwner.get()
                    .lifecycle
                    .currentState
                    .isAtLeast(Lifecycle.State.STARTED)
            }
        )
        createChannel()

        // An alert left over from before it was turned off goes away now.
        if (!com.bitchat.android.mosh.MoshFeatures.NEARBY_PEOPLE_ALERT) peerAvailabilityNotifier.clear()

        // Notification content is driven by peer-state changes, not a permanent timer.
        updateJob = scope.launch {
            com.bitchat.android.services.AppStateStore.peers
                .map { peers -> peers.distinct().size }
                .distinctUntilChanged()
                .collect { peerCount ->
                    if (com.bitchat.android.mosh.MoshFeatures.NEARBY_PEOPLE_ALERT) peerAvailabilityNotifier.onPeerCountChanged(
                        peerCount = peerCount,
                        isAppInBackground = !ProcessLifecycleOwner.get()
                            .lifecycle
                            .currentState
                            .isAtLeast(Lifecycle.State.STARTED)
                    )
                    if (isInForeground) updateNotification(force = false)
                }
        }
        // 1.9 (8.3): "Looking for Jo" on this notification while it is on.
        lookingJob = scope.launch {
            launch { com.bitchat.android.mosh.MoshLooking.entries.collect { if (isInForeground) updateNotification(force = false) } }
            // "N friends can see you" also changes with a pause, a new or removed friend and sharing on or off, which have no
            // stream of their own: look again every 30 s (the notification is only rebuilt when its words change).
            while (true) { kotlinx.coroutines.delay(30_000); if (isInForeground) updateNotification(force = false) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (isShuttingDown && intent?.action == ACTION_START) {
            AppShutdownCoordinator.cancelPendingShutdown()
            isShuttingDown = false
        }
        if (isShuttingDown && intent?.action != ACTION_QUIT) {
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_STOP -> {
                // Stop FGS and mesh cleanly
                stopTickerCleanly()
                updateJob?.cancel(); lookingJob?.cancel()
                updateJob = null
                try { com.bitchat.android.services.MessageRouter.tryGetInstance()?.stopOutboxScheduler() } catch (_: Exception) { }
                try { unifiedMeshService?.stopServices() ?: meshService?.stopServices() } catch (_: Exception) { }
                try { MeshServiceHolder.clear() } catch (_: Exception) { }
                try { stopForeground(true) } catch (_: Exception) { }
                clearMeshNotifications()
                isInForeground = false
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_QUIT -> {
                isShuttingDown = true
                stopTickerCleanly()
                updateJob?.cancel(); lookingJob?.cancel()
                updateJob = null
                try { stopForeground(true) } catch (_: Exception) { }
                clearMeshNotifications()
                isInForeground = false
                // Fully stop all background activity, stop Tor (without changing setting), then kill the app
                AppShutdownCoordinator.requestFullShutdownAndKill(
                    app = application,
                    mesh = unifiedMeshService,
                    notificationManager = notificationManager,
                    stopForeground = {
                        try { stopForeground(true) } catch (_: Exception) { }
                        isInForeground = false
                    },
                    stopService = { stopSelf() }
                )
                return START_NOT_STICKY
            }
            ACTION_UPDATE_NOTIFICATION -> {
                if (isInForeground) {
                    updateNotification(force = true)
                }
            }
            else -> { /* ACTION_START or null */ }
        }

        // ACTION_START comes from startForegroundService() on supported Android versions.
        // Android still expects promotion if the background preference changed during dispatch.
        val foregroundLaunch = intent?.action == ACTION_START
        // Promote before constructing transports, loading identity storage, or starting
        // mesh work. Android's foreground deadline includes time spent in onCreate().
        if (!isInForeground && (foregroundLaunch || canRunInBackground())) {
            val count = getUnifiedActivePeerCount()
            val notification = buildNotification(count)
            if (!startForegroundCompat(notification)) {
                stopSelf(startId)
                return START_NOT_STICKY
            }
            isInForeground = true
            lastNotifiedPeerCount = count
        } else if (isInForeground && !hasLocationType && Build.VERSION.SDK_INT >= 34 && hasLocationPermission()) {
            // Started from the background (after a reboot or an update), Android allowed no location access.
            // The app is open now, so ask again; otherwise friends stop getting this phone's location.
            startForegroundCompat(buildNotification(getUnifiedActivePeerCount()))
        }

        if (!isInForeground || !canRunInBackground()) {
            if (isInForeground) stopForeground(true)
            isInForeground = false
            clearMeshNotifications()
            stopSelf(startId)
            return START_NOT_STICKY
        }

        ensureMeshStarted()
        // MoshGrid: share location with friends and keep the heartbeat while the mesh runs
        // (after promotion: Android's foreground deadline includes onCreate()).
        try {
            moshTicker.start()
        } catch (e: Exception) {
            Log.e("MeshForegroundService", "Failed to start MoshGrid ticker: ${e.javaClass.simpleName}")
        }
        return START_STICKY
    }

    // Turned off: a start straight to the service (the resume-location notification) promotes, then stops.
    private fun canRunInBackground(): Boolean =
        !com.bitchat.android.mosh.TurnOff.isOff(this) &&
            MeshServicePreferences.isBackgroundEnabled(true) && mayRun(this)

    private fun ensureMeshStarted() {
        if (isShuttingDown) return
        try {
            com.bitchat.android.wifiaware.WifiAwareController.startIfPossible()
        } catch (e: Exception) {
            android.util.Log.e("MeshForegroundService", "Failed to ensure Wi-Fi Aware transport: ${e.message}")
        }

        try {
            android.util.Log.d("MeshForegroundService", "Ensuring mesh service is started")
            val service = MeshServiceHolder.getUnifiedOrCreate(applicationContext)
            service.startServices()
            // Unconfirmed messages saved before a restart are retried without waiting for the chat screen.
            runCatching { com.bitchat.android.services.MessageRouter.getInstance(applicationContext, service) }
            // MoshGrid battery rule: rest Wi-Fi Aware while Bluetooth is on and sees no MoshGrid phone.
            com.bitchat.android.wifiaware.WifiAwareController.watchBluetooth(service.nearbyMoshPhones) {
                val adapterOn = runCatching {
                    getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter?.isEnabled == true
                }.getOrDefault(false)
                adapterOn && (!com.bitchat.android.mosh.MoshRuntime.isInitialised || com.bitchat.android.mosh.MoshRuntime.prefs.bluetooth)
            }
        } catch (e: Exception) {
            android.util.Log.e("MeshForegroundService", "Failed to start mesh service: ${e.message}")
        }
    }

    private fun updateNotification(force: Boolean) {
        if (isShuttingDown) {
            clearMeshNotifications()
            return
        }
        val count = getUnifiedActivePeerCount()
        if (MeshServicePreferences.isBackgroundEnabled(true) && mayRun(this)) {
            // 1.9: the words are about friends, not phones nearby, so they are what decides a new notification.
            val note = serviceNote()
            if (lastNotifiedPeerCount != count || lastNote != note) {
                startForegroundCompat(buildNotification(count))
                lastNotifiedPeerCount = count
            }
        } else if (force) {
            // If disabled and forced, make sure to remove any prior foreground state
            try { stopForeground(false) } catch (_: Exception) { }
            clearMeshNotifications()
            isInForeground = false
            lastNotifiedPeerCount = null
        }
    }

    private fun clearMeshNotifications() {
        notificationManager.cancel(NOTIFICATION_ID)
        peerAvailabilityNotifier.clear()
    }

    private fun getUnifiedActivePeerCount(): Int {
        return try {
            unifiedMeshService?.getActivePeerCount() ?: meshService?.getActivePeerCount() ?: 0
        } catch (_: Exception) {
            0
        }
    }

    private fun buildNotification(activePeers: Int): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        )

        // Action: Turn off. Opens MoshGrid on the "Turn off MoshGrid?" sheet, so it is never by accident
        // and Help that is on gets its own question.
        val quitIntent = Intent(this, MainActivity::class.java)
            .putExtra(com.bitchat.android.mosh.TurnOff.EXTRA_ASK_TURN_OFF, true)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val quitPendingIntent = PendingIntent.getActivity(
            this, 1, quitIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        )

        // Board Shade: "MoshGrid is on" / "3 friends can see you" (the phones nearby, [activePeers], aren't friends).
        val note = serviceNote().also { lastNote = it }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(note.title)
            .setContentText(note.text)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(NotificationCompat.Builder(this, CHANNEL_ID).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(note.publicTitle).build())
            .setSmallIcon(R.drawable.ic_notification)   // a full-colour icon shows as a grey square in the status bar
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(pendingIntent)
            // Add an action button that appears when notification is expanded
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.notification_action_turn_off),
                quitPendingIntent
            )
            .build()
    }

    /** Friends who get where I am: mutual, not paused, with sharing on. */
    private fun serviceNote(): com.bitchat.android.mosh.NoteCopy.Note {
        val rt = com.bitchat.android.mosh.MoshRuntime
        if (!rt.isInitialised) return com.bitchat.android.mosh.NoteCopy.service(0, sharing = true)
        val paused = rt.prefs.pausedFriends
        return com.bitchat.android.mosh.NoteCopy.service(rt.mutualFriends().count { it.peerID !in paused }, rt.prefs.shareLocation,
            com.bitchat.android.mosh.MoshLooking.names())
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.mesh_service_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.mesh_service_channel_desc)
                setShowBadge(false)
            }
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(channel)
        }
    }

    private fun hasLocationPermission(): Boolean {
        val fine = androidx.core.content.ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val coarse = androidx.core.content.ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    private fun startForegroundCompat(notification: Notification): Boolean = try {
        if (Build.VERSION.SDK_INT >= 34) {
            val type = if (hasLocationPermission()) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            }
            try {
                startForeground(NOTIFICATION_ID, notification, type)
                hasLocationType = type and ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION != 0
                if (hasLocationType) NotificationManagerCompat.from(this).cancel(RESUME_NOTIFICATION_ID)
            } catch (e: SecurityException) {
                // Fallback for cases where "While In Use" permission exists but background start is restricted
                if (type and ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION != 0) {
                    Log.i("MeshForegroundService", "Location foreground type unavailable; trying connected device")
                    startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
                    hasLocationType = false
                    askToResumeLocation()
                } else {
                    throw e
                }
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        true
    } catch (_: SecurityException) {
        Log.i("MeshForegroundService", "Foreground promotion permission no longer available")
        false
    } catch (_: IllegalStateException) {
        Log.i("MeshForegroundService", "Foreground promotion deferred by system")
        false
    }

    /**
     * Started from the background (after a restart or an update), Android gave the service no location
     * access. Tapping this notification restarts it from a notification, which Android does allow,
     * so friends see this phone again without the app having to be opened.
     */
    private fun askToResumeLocation() {
        runCatching {
            val sharing = com.bitchat.android.mosh.MoshRuntime.isInitialised && com.bitchat.android.mosh.MoshRuntime.prefs.shareLocation
            if (!sharing) return
            if (Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(
                    this, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
            val nm = getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(RESUME_CHANNEL_ID) == null) {
                nm.createNotificationChannel(NotificationChannel(RESUME_CHANNEL_ID, "Location sharing", NotificationManager.IMPORTANCE_DEFAULT))
            }
            val resume = PendingIntent.getForegroundService(this, RESUME_NOTIFICATION_ID,
                Intent(this, MeshForegroundService::class.java).setAction(ACTION_START),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            NotificationManagerCompat.from(this).notify(RESUME_NOTIFICATION_ID, NotificationCompat.Builder(this, RESUME_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(com.bitchat.android.mosh.NoteCopy.resumeLocation().title)
                .setContentText(com.bitchat.android.mosh.NoteCopy.resumeLocation().text)
                .setContentIntent(resume).setAutoCancel(true).build())
        }.onFailure { com.bitchat.android.mosh.MoshMonitor.failed("notify_failed", it) }
    }

    /** The person stopped MoshGrid on purpose: no heartbeat gap to report on the next start. */
    private fun stopTickerCleanly() {
        moshTicker.stop()
        com.bitchat.android.mosh.MoshStartup.heartbeat(applicationContext).clear()
    }

    override fun onDestroy() {
        running = false
        moshTicker.stop()
        updateJob?.cancel(); lookingJob?.cancel()
        updateJob = null
        // Cancel the service coroutine scope to prevent leaks
        try { serviceJob.cancel() } catch (_: Exception) { }
        // Best-effort ensure we are not marked foreground
        if (isInForeground) {
            try { stopForeground(true) } catch (_: Exception) { }
            isInForeground = false
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
