package com.bitchat.android.services

import android.content.Context
import com.bitchat.android.identity.SecureIdentityStateManager
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName

/**
 * One of my "delete for everyone" requests as saved on disk. The stored names are fixed by @SerializedName:
 * never rename them (tools/release_gate/check_persisted_names.py, -keep in proguard-rules.pro). Nullable so
 * a damaged record is dropped on load instead of crashing ([DeleteOutbox.restore]).
 */
data class DeleteRecord(
    @SerializedName("delete_id") val deleteId: String? = null,
    @SerializedName("target_id") val targetId: String? = null,
    @SerializedName("conversation") val conversationId: String? = null,
    @SerializedName("created_at") val createdAt: Long? = null,
    @SerializedName("expires_at") val expiresAt: Long? = null,
    @SerializedName("sends") val sends: Int? = null,
    @SerializedName("state") val state: String? = null
)

/** A delete that arrived before its message (see [EarlyDeletes]). Same naming rules as [DeleteRecord]. */
data class EarlyDeleteRecord(
    @SerializedName("target_id") val targetId: String? = null,
    @SerializedName("conversation") val conversationId: String? = null,
    @SerializedName("at") val atMs: Long? = null
)

/** Everything [MessageDeletes] keeps. */
data class DeleteBookRecord(
    @SerializedName("outgoing") val outgoing: List<DeleteRecord>? = null,
    @SerializedName("early") val early: List<EarlyDeleteRecord>? = null
)

interface DeleteStore {
    fun load(): DeleteBookRecord
    fun save(record: DeleteBookRecord)
    /** True once nothing is left on disk. */
    fun clear(): Boolean
}

/** In the app's encrypted preferences, next to the outbox (it names chats and message ids). */
class SecureDeleteStore(secure: () -> SecureIdentityStateManager) : DeleteStore {
    private val prefs by lazy(secure)
    private val gson = Gson()

    override fun load(): DeleteBookRecord = runCatching {
        prefs.getSecureValue(KEY)?.let { gson.fromJson(it, DeleteBookRecord::class.java) }
    }.getOrNull() ?: DeleteBookRecord()

    override fun save(record: DeleteBookRecord) {
        if (record.outgoing.isNullOrEmpty() && record.early.isNullOrEmpty()) prefs.removeSecureValue(KEY)
        else prefs.storeSecureValue(KEY, gson.toJson(record))
    }

    override fun clear(): Boolean = prefs.clearSecureValuesSynchronously(KEY)

    companion object {
        const val KEY = "dm_deletes_v1"

        /** Panic wipe / Erase everything: works even when nothing was loaded in this process. */
        fun wipe(context: Context): Boolean =
            SecureIdentityStateManager(context.applicationContext).clearSecureValuesSynchronously(KEY)
    }
}
