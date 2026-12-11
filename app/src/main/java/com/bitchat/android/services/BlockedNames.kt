package com.bitchat.android.services

import android.content.Context
import com.bitchat.android.identity.SecureIdentityStateManager
import org.json.JSONObject

/**
 * Names of the people I blocked (1.8, W5.4), so "Blocked" in Preferences can list them for Unblock. The block itself
 * stays in DataManager's "blocked_users" (key fingerprints, no names); blocking also removes the friend, so their
 * name would be gone. Encrypted prefs, key blocked_names_v1 (JSON object fingerprint -> name, not Gson); wiped by
 * panic and Erase everything. People blocked before 1.8 have no name here.
 */
class BlockedNames(private val prefs: SecureIdentityStateManager) {
    fun all(): Map<String, String> = runCatching {
        val o = JSONObject(prefs.getSecureValue(KEY) ?: return emptyMap())
        buildMap { o.keys().forEach { k -> o.optString(k).takeIf { it.isNotBlank() }?.let { put(k, it) } } }
    }.getOrDefault(emptyMap())

    fun put(fingerprint: String, name: String) = save(all() + (fingerprint.lowercase() to name))

    fun remove(fingerprint: String) = save(all() - fingerprint.lowercase())

    fun clear(): Boolean = prefs.clearSecureValuesSynchronously(KEY)

    private fun save(m: Map<String, String>) {
        if (m.isEmpty()) prefs.removeSecureValue(KEY)
        else prefs.storeSecureValue(KEY, JSONObject().apply { m.forEach { (k, v) -> put(k, v) } }.toString())
    }

    companion object {
        const val KEY = "blocked_names_v1"
        const val UNKNOWN = "Someone you blocked"

        fun of(context: Context) = BlockedNames(SecureIdentityStateManager(context.applicationContext))

        /** Every blocked fingerprint with its name (or [UNKNOWN]): named first, by name. */
        fun rows(blocked: Set<String>, names: Map<String, String>): List<Pair<String, String>> =
            blocked.map { fp -> fp to (names[fp.lowercase()] ?: UNKNOWN) }
                .sortedWith(compareBy<Pair<String, String>> { it.second == UNKNOWN }.thenBy { it.second.lowercase() })
    }
}
