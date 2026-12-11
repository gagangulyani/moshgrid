package com.bitchat.android.services

import android.content.Context
import com.bitchat.android.identity.SecureIdentityStateManager
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName

/**
 * One unconfirmed message as saved on disk. The stored names are fixed by @SerializedName: never
 * rename them (tools/release_gate/check_persisted_names.py, -keep in proguard-rules.pro).
 * Nullable so a damaged or older record is dropped on load instead of crashing ([Outbox.restore]).
 */
data class OutboxRecord(
    @SerializedName("id") val id: String? = null,
    @SerializedName("conversation") val conversationId: String? = null,
    @SerializedName("content") val content: String? = null,
    @SerializedName("nickname") val nickname: String? = null,
    @SerializedName("created_at") val createdAt: Long? = null,
    @SerializedName("expires_at") val expiresAt: Long? = null,
    @SerializedName("first_sent_at") val firstSentAt: Long? = null,
    @SerializedName("sends") val sends: Int? = null
)

/** Where the outbox survives app restarts. */
interface OutboxStore {
    fun load(): List<OutboxRecord>
    fun save(records: List<OutboxRecord>)
    /** True once nothing is left on disk. */
    fun clear(): Boolean
}

/** The outbox in the app's encrypted preferences (it holds message text). */
class SecureOutboxStore(secure: () -> SecureIdentityStateManager) : OutboxStore {
    private val prefs by lazy(secure)
    private val gson = Gson()

    override fun load(): List<OutboxRecord> = runCatching {
        val json = prefs.getSecureValue(KEY) ?: return emptyList()
        gson.fromJson(json, Array<OutboxRecord>::class.java)?.filterNotNull()
    }.getOrNull().orEmpty()

    override fun save(records: List<OutboxRecord>) {
        if (records.isEmpty()) prefs.removeSecureValue(KEY) else prefs.storeSecureValue(KEY, gson.toJson(records))
    }

    override fun clear(): Boolean = prefs.clearSecureValuesSynchronously(KEY)

    companion object {
        const val KEY = "dm_outbox_v1"

        /** Panic wipe / Erase everything: works even when no router was created in this process. */
        fun wipe(context: Context): Boolean =
            SecureIdentityStateManager(context.applicationContext).clearSecureValuesSynchronously(KEY)
    }
}
