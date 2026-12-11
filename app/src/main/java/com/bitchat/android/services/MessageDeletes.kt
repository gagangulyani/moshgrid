package com.bitchat.android.services

import android.content.Context
import android.util.Log
import com.bitchat.android.identity.SecureIdentityStateManager
import com.bitchat.android.model.BitchatMessage
import com.bitchat.android.model.BitchatMessageType
import com.bitchat.android.mosh.DeletedMessage
import com.bitchat.android.mosh.MessageDelete
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What a received 1:1 delete does (pure, see [MessageDeletes.onReceived]). */
object DeleteRules {
    enum class Outcome { APPLY, ALREADY, REFUSE, EARLY }

    /**
     * [target]: the message on this phone with the delete's target id (null if none). [deleterConversation]:
     * the chat of whoever sent the delete (from the Noise session or gift-wrap seal, never from the payload).
     * Applied only to a text message that person wrote; [alreadySeen]: the id was here and is gone (deleted).
     * A delete for a message not here yet is kept only when [fromFriend] (a stranger could fill the list).
     */
    fun decide(
        target: BitchatMessage?,
        deleterConversation: String,
        canonical: (String) -> String,
        alreadySeen: Boolean,
        fromFriend: Boolean,
    ): Outcome {
        if (target == null) return when {
            alreadySeen -> Outcome.ALREADY
            fromFriend -> Outcome.EARLY
            else -> Outcome.REFUSE
        }
        val from = target.senderPeerID ?: return Outcome.REFUSE
        if (!canonical(from).equals(deleterConversation, ignoreCase = true)) return Outcome.REFUSE
        if (target.type != BitchatMessageType.Message) return Outcome.REFUSE
        return if (DeletedMessage.isDeleted(target)) Outcome.ALREADY else Outcome.APPLY
    }
}

/**
 * 1:1 "delete for everyone" (docs/MOSH_DELETE.md): my waiting requests ([outbox], sent and retried by
 * [MessageRouter]) and deletes that came before their message ([early]). Both saved encrypted under
 * [SecureDeleteStore.KEY]; wiped by panic and Erase everything ([wipe]).
 */
object MessageDeletes {
    private const val TAG = "MessageDeletes"

    internal var clock: () -> Long = System::currentTimeMillis
    /** Where it is saved; tests swap in their own before [init]. */
    internal var storeFactory: (Context) -> DeleteStore = { ctx -> SecureDeleteStore { SecureIdentityStateManager(ctx) } }
    /** Called after a friend's delete removed a message here: (conversation, message id). Notifications listen. */
    @Volatile var onApplied: ((Context, String, String) -> Unit)? = { ctx, conversation, id ->
        com.bitchat.android.ui.NotificationManager.forgetMessage(ctx, conversation, id)
    }

    val outbox = DeleteOutbox { clock() }
    val early = EarlyDeletes { clock() }
    @Volatile private var store: DeleteStore? = null

    private val _states = MutableStateFlow<Map<String, DeleteOutbox.State>>(emptyMap())
    /** My deleted messages' ids to where their delete is (Waiting / Deleted for / Couldn't reach). */
    val states: StateFlow<Map<String, DeleteOutbox.State>> = _states.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (store != null) return
        val s = runCatching { storeFactory(context.applicationContext) }.getOrNull() ?: return
        store = s
        runCatching { s.load() }.onFailure { Log.w(TAG, "Deletes could not be loaded: ${it.message}") }.getOrNull()?.let {
            outbox.restore(it.outgoing.orEmpty())
            early.restore(it.early.orEmpty())
        }
        AppStateStore.deletedBeforeArrival = { id, conversation -> early.drops(id, conversation) }
        _states.value = outbox.states()
    }

    /** Early deletes are saved at most once per [EARLY_SAVE_GAP_MS]; the rest by one delayed save. */
    private const val EARLY_SAVE_GAP_MS = 5_000L
    private var lastEarlySaveAt = Long.MIN_VALUE / 2
    private var earlySaveJob: kotlinx.coroutines.Job? = null
    private val saveScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)

    @Synchronized
    private fun persistEarly() {
        val now = clock()
        if (now - lastEarlySaveAt >= EARLY_SAVE_GAP_MS) {
            lastEarlySaveAt = now
            persist()
            return
        }
        if (earlySaveJob?.isActive == true) return
        earlySaveJob = saveScope.launch {
            kotlinx.coroutines.delay(EARLY_SAVE_GAP_MS)
            synchronized(this@MessageDeletes) { lastEarlySaveAt = clock(); earlySaveJob = null }
            persist()
        }
    }

    /** Tests: runs the pending delayed save now. */
    internal fun flushForTesting() {
        synchronized(this) { earlySaveJob?.cancel(); earlySaveJob = null }
        persist()
    }

    fun persist() {
        runCatching { store?.save(DeleteBookRecord(outbox.records(), early.records())) }
            .onFailure { Log.w(TAG, "Deletes could not be saved: ${it.message}") }
        _states.value = outbox.states()
    }

    /** I deleted [targetId] for everyone: queue the request (the router sends it). False if already queued. */
    fun queue(deleteId: String, targetId: String, conversationId: String): Boolean =
        outbox.add(deleteId, targetId, conversationId).also { if (it) persist() }

    /** The friend's phone acked [deleteId] (its DELIVERED). */
    fun confirmed(deleteId: String) { if (outbox.confirmed(deleteId)) persist() }

    /**
     * A delete from the person behind [deleterConversation]. Returns true when it should be acked (applied,
     * already applied, or remembered until the message arrives); false when refused (not their message, or
     * not here yet and [fromFriend] is false: only friends' early deletes are kept).
     */
    suspend fun onReceived(context: Context, deleterConversation: String, fromFriend: Boolean, d: MessageDelete): Boolean {
        init(context)
        val target = AppStateStore.findPrivateMessage(d.targetId)
        val outcome = DeleteRules.decide(target, deleterConversation, ContactDirectory::canonicalConversationId,
            AppStateStore.hasSeenMessage(d.targetId), fromFriend)
        val counters = com.bitchat.android.mosh.monitor.Counters.shared
        when (outcome) {
            DeleteRules.Outcome.APPLY -> {
                if (!AppStateStore.replacePrivateMessageContent(d.targetId, DeletedMessage.MARK)) return false
                counters.inc("delete_applied")
                runCatching { onApplied?.invoke(context, deleterConversation, d.targetId) }
            }
            DeleteRules.Outcome.EARLY -> {
                early.remember(d.targetId, deleterConversation)
                persistEarly()
                counters.inc("delete_early")
            }
            DeleteRules.Outcome.ALREADY -> Unit
            DeleteRules.Outcome.REFUSE -> {
                counters.inc("delete_refused")
                return false
            }
        }
        return true
    }

    /**
     * "Turn on" after "Turn off MoshGrid": waiting deletes get the time spent off back (like the outbox,
     * [MessageRouter.extendSavedDeadlines]). Works before anything was loaded in this process.
     */
    @Synchronized
    fun extendSavedDeadlines(context: Context, offMs: Long) {
        if (offMs <= 0) return
        if (store != null) { outbox.extendDeadlines(offMs); persist(); return }
        val s = runCatching { storeFactory(context.applicationContext) }.getOrNull() ?: return
        val saved = s.load()
        // Nothing (or nothing readable) saved: don't overwrite the file.
        if (saved.outgoing.isNullOrEmpty()) return
        s.save(saved.copy(outgoing = saved.outgoing.map { r ->
            if (r.state == DeleteOutbox.State.WAITING.stored) r.copy(expiresAt = r.expiresAt?.plus(offMs)) else r
        }))
    }

    /** Panic wipe / Erase everything: memory and disk, even if nothing was loaded in this process. */
    @Synchronized
    fun wipe(context: Context): Boolean {
        earlySaveJob?.cancel()
        earlySaveJob = null
        outbox.clear()
        early.clear()
        _states.value = emptyMap()
        return store?.clear() ?: SecureDeleteStore.wipe(context)
    }

    internal fun resetForTesting() {
        earlySaveJob?.cancel()
        earlySaveJob = null
        lastEarlySaveAt = Long.MIN_VALUE / 2
        store = null
        outbox.clear()
        early.clear()
        _states.value = emptyMap()
    }
}
