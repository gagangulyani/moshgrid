package com.bitchat.android

import android.app.Application
import com.bitchat.android.nostr.RelayDirectory
import com.bitchat.android.ui.theme.ThemePreferenceManager

/**
 * Main application class for bitchat Android
 */
class BitchatApplication : Application() {

    override fun onCreate() {
        super.onCreate()

        // The crash screen's own process: none of MoshGrid's start-up, so a crash there can't repeat here.
        if (com.bitchat.android.mosh.monitor.CrashCatcher.isCrashProcess()) return
        // First, so a crash anywhere in start-up below is kept and shown (1.7.10).
        com.bitchat.android.mosh.monitor.CrashCatcher.install(this, BuildConfig.VERSION_NAME)
        // "Turn off MoshGrid" (1.8): read before anything else. While off, local data loads below but no radio,
        // relay or service starts, whatever started this process (boot, update, a tile, a notification).
        val turnedOff = com.bitchat.android.mosh.TurnOff.isOff(this)

        // MoshGrid runtime (friends, state, sending) and opt-in monitoring. Favorites must exist
        // first; MoshRuntime reads them lazily, so init order only matters for Monitoring.
        // A new start-up: what failed in the last one is no longer current.
        com.bitchat.android.mosh.monitor.CrashCatcher.noteStartup(this, BuildConfig.VERSION_NAME, null)
        try {
            com.bitchat.android.mosh.MoshMonitor.init(this)
            com.bitchat.android.mosh.MoshRuntime.init(this)
            com.bitchat.android.mosh.monitor.Monitoring.init(this, com.bitchat.android.mosh.MoshRuntime.prefs)
            com.bitchat.android.mosh.MoshStartup.onAppStart(this)
            com.bitchat.android.mosh.MoshUpdater.watchUse()
        } catch (e: Exception) {
            android.util.Log.e("MoshGrid", "MoshGrid init failed: ${e.javaClass.simpleName}")
            // Kept for the crash screen (1.7.11): a start-up failure like this one is what made Chats crash in 1.7.9.
            com.bitchat.android.mosh.monitor.CrashCatcher.noteStartup(this, BuildConfig.VERSION_NAME, e)
            com.bitchat.android.mosh.MoshMonitor.failed("moshgrid_init_failed", e)
        }

        // Start the single process-wide power policy before transport components are constructed.
        com.bitchat.android.mesh.PowerManager.getInstance(this).start()

        // Initialize relay directory (loads assets/nostr_relays.csv)
        RelayDirectory.initialize(this)

        // Initialize LocationNotesManager dependencies early so sheet subscriptions can start immediately
        try { com.bitchat.android.nostr.LocationNotesInitializer.initialize(this) } catch (_: Exception) { }

        // Initialize favorites persistence early so MessageRouter/NostrTransport can use it on startup
        try {
            com.bitchat.android.favorites.FavoritesPersistenceService.initialize(this)
        } catch (_: Exception) { }

        // Restore private conversations before background transports can deliver new messages.
        // AppStateStore merges any in-flight arrivals by message ID, so startup cannot replace
        // newer transport state with an older database snapshot.
        try {
            com.bitchat.android.services.AppStateStore.initializeConversationPersistence(this)
        } catch (_: Exception) { }

        // Warm up Nostr identity to ensure npub is available for favorite notifications
        try {
            com.bitchat.android.nostr.NostrIdentityBridge.getCurrentNostrIdentity(this)
        } catch (_: Exception) { }

        // Restore the spam filter toggle before transports start admitting public messages
        com.bitchat.android.spam.SpamFilterPreferences.init(this)

        // Initialize theme preference
        ThemePreferenceManager.init(this)

        // Initialize chat UI mode (matrix transcript vs bubbles)
        com.bitchat.android.ui.theme.ChatUiModeManager.init(this)

        // Initialize debug preference manager (persists debug toggles)
        try { com.bitchat.android.ui.debug.DebugPreferenceManager.init(this) } catch (_: Exception) { }

        // Initialize Geohash Registries for persistence
        try {
            com.bitchat.android.nostr.GeohashAliasRegistry.initialize(this)
            com.bitchat.android.nostr.GeohashConversationRegistry.initialize(this)
        } catch (_: Exception) { }

        // Initialize mesh service preferences
        try { com.bitchat.android.service.MeshServicePreferences.init(this) } catch (_: Exception) { }

        if (!turnedOff) startRadios(this)

        // TorManager already initialized above
    }

    companion object {
        /** Wi-Fi Aware, the relays and the mesh service: skipped at app start while turned off, run by "Turn on". */
        fun startRadios(app: Application) {
            // Initialize Wi‑Fi Aware controller with persisted default
            try {
                val enabled = com.bitchat.android.ui.debug.DebugPreferenceManager.getWifiAwareEnabled()
                com.bitchat.android.wifiaware.WifiAwareController.initialize(app, enabled)
            } catch (_: Exception) { }

            // Own relay connectivity, selected-channel subscriptions, and presence scheduling at the
            // process level so closing the Activity does not disconnect Nostr.
            try { com.bitchat.android.nostr.NostrBackgroundRuntime.initialize(app) } catch (_: Exception) { }

            // Proactively start the foreground service to keep mesh alive
            try { com.bitchat.android.service.MeshForegroundService.start(app) } catch (_: Exception) { }
        }
    }
}
