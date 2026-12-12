package com.bitchat.android.onboarding

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Centralized permission management for bitchat app
 * Handles all Bluetooth and notification permissions required for the app to function
 */
class PermissionManager(private val context: Context) {

    companion object {
        private const val TAG = "PermissionManager"
        private const val PREFS_NAME = "bitchat_permissions"
        private const val KEY_FIRST_TIME_COMPLETE = "first_time_onboarding_complete"
        private const val KEY_OPTIONAL_PERMISSION_REQUESTED_PREFIX =
            "optional_permission_requested_"
    }

    private val sharedPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun shouldRequireWifiAwarePermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val enabled = try {
            com.bitchat.android.ui.debug.DebugPreferenceManager.getWifiAwareEnabled()
        } catch (_: Exception) {
            false
        }
        if (!enabled) return false

        return try {
            com.bitchat.android.wifiaware.WifiAwareSupport.isSupported(context)
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Runtime permissions for the Wi‑Fi Aware transport, version-gated because neither exists
     * at minSdk 26 — requesting an unknown permission comes back permanently denied.
     *
     * ACCESS_LOCAL_NETWORK is defensive: Android 17 gates local network access, and the
     * transport reaches peers over link-local IPv6 sockets. It is granted separately from
     * NEARBY_WIFI_DEVICES but shares its permission group, so the two prompt only once.
     */
    fun wifiAwarePermissions(): List<String> {
        val permissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
        // API 37 == Android 17; no named VERSION_CODES constant is available yet.
        if (Build.VERSION.SDK_INT >= 37) {
            permissions.add(Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
        return permissions
    }

    /** The Wi-Fi part of "Nearby devices", on phones that can use it. */
    fun nearbyWifi(): List<String> = if (shouldRequireWifiAwarePermission()) wifiAwarePermissions() else emptyList()

    /**
     * Check if this is the first time the user is launching the app
     */
    fun isFirstTimeLaunch(): Boolean {
        return !sharedPrefs.getBoolean(KEY_FIRST_TIME_COMPLETE, false)
    }

    /**
     * Mark the first-time onboarding as complete
     */
    fun markOnboardingComplete() {
        sharedPrefs.edit()
            .putBoolean(KEY_FIRST_TIME_COMPLETE, true)
            .apply()
        Log.d(TAG, "First-time onboarding marked as complete")
    }

    /**
     * Background location permission is required on Android 10+ for background BLE scanning.
     * Must be requested after foreground location permissions are granted.
     */
    fun needsBackgroundLocationPermission(): Boolean {
        // MoshGrid's Google Play build doesn't declare it (Play restricts it; the foreground service
        // has location while it runs), so it can never be granted there: don't ask.
        if (com.bitchat.android.BuildConfig.PLAY_STORE) return false
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    }

    fun getBackgroundLocationPermission(): String? {
        return if (needsBackgroundLocationPermission()) {
            Manifest.permission.ACCESS_BACKGROUND_LOCATION
        } else {
            null
        }
    }

    fun isBackgroundLocationGranted(): Boolean {
        val permission = getBackgroundLocationPermission() ?: return true
        return isPermissionGranted(permission)
    }

    /**
     * Get optional permissions that improve the experience but aren't required.
     * Currently includes POST_NOTIFICATIONS on Android 13+.
     */
    fun getOptionalPermissions(): List<String> {
        val optional = mutableListOf<String>()
        // Notifications on Android 13+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            optional.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        // Wi‑Fi Aware (longer range nearby): asked once at first launch, never required.
        if (shouldRequireWifiAwarePermission()) optional.addAll(wifiAwarePermissions())
        return optional
    }

    /**
     * Optional permissions are prompted once. A denial must not trap returning users in
     * onboarding, while users upgrading to a notification-permission Android version
     * should still receive one contextual request.
     */
    fun getUnrequestedOptionalPermissions(): List<String> {
        return getOptionalPermissions().filter { permission ->
            !isPermissionGranted(permission) &&
                !sharedPrefs.getBoolean(optionalPermissionRequestKey(permission), false)
        }
    }

    fun markOptionalPermissionsRequested(permissions: Collection<String>) {
        if (permissions.isEmpty()) return

        sharedPrefs.edit().apply {
            permissions.forEach { permission ->
                putBoolean(optionalPermissionRequestKey(permission), true)
            }
        }.apply()
    }

    private fun optionalPermissionRequestKey(permission: String): String {
        return KEY_OPTIONAL_PERMISSION_REQUESTED_PREFIX + permission
    }

    /**
     * Check if a specific permission is granted
     */
    fun isPermissionGranted(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }
}
