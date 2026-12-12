package com.bitchat.android.mosh

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What a friend's phone said about my alert. */
enum class AlertAnswer { REACHED_QUIET, REACHED, COMING }

/** [atMs] is when they said it. */
data class AlertSaid(val answer: AlertAnswer, val atMs: Long)

/**
 * Proof for alerts (1.8.1): a friend's phone says it got the alert, and the friend can say "On my way".
 * Both are [Ring] messages with the alert's id as the ring id, so nothing new goes over the air and phones
 * on 1.6 to 1.8.0 ignore them (they match no ring). See docs/MOSH_RING.md.
 */
object AlertProof {
    private val _said = MutableStateFlow<Map<String, AlertSaid>>(emptyMap())
    /** Who said what about my alert, by peerID. Not saved: phones say it again with every repeat. */
    val said: StateFlow<Map<String, AlertSaid>> = _said.asStateFlow()
    private var saidFor: String? = null

    /** Alerts I said "On my way" to: friend to the alert's id and when. Saved: it is said again with every repeat. */
    private val coming = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()
    private val confirmedAt = HashMap<String, Long>()
    private var prefs: android.content.SharedPreferences? = null

    @Synchronized
    fun init(p: android.content.SharedPreferences) {
        prefs = p
        (p.getString(K_COMING, "") ?: "").lines().map { it.split(" ", limit = 3) }.filter { it.size == 3 }
            .forEach { (peer, at, id) -> at.toLongOrNull()?.let { coming[peer] = id to it } }
    }

    private fun saveComing() {
        prefs?.edit()?.putString(K_COMING, coming.entries.joinToString("\n") { (peer, c) -> "$peer ${c.second} ${c.first}" })?.apply()
    }

    fun answerOf(r: Ring): AlertAnswer? = when {
        r.kind == Ring.RECEIVED -> if (r.reply == Ring.RECEIVED_QUIET) AlertAnswer.REACHED_QUIET else AlertAnswer.REACHED
        r.kind == Ring.ANSWERED && r.reply == Ring.REPLY_ON_MY_WAY -> AlertAnswer.COMING
        else -> null
    }

    /** "On the way" stays, with when they first said it; a late "reached" never takes it back. */
    fun merge(old: AlertSaid?, new: AlertSaid): AlertSaid = if (old?.answer == AlertAnswer.COMING) old else new

    /** True when [r] was about an alert (mine, or one of theirs that ended), so it is not a ring. */
    @Synchronized
    fun onReceived(context: Context, from: String, r: Ring): Boolean {
        if (r.groupId.isNotEmpty() || MoshRuntime.friends.status(from) != FriendStatus.FRIEND) return false
        if (r.ringId == MoshRuntime.help.activeAlertId) {
            val answer = answerOf(r) ?: return true
            if (saidFor != r.ringId) { saidFor = r.ringId; _said.value = emptyMap() }
            val new = AlertSaid(answer, minOf(r.atMs, System.currentTimeMillis()))
            _said.value = _said.value + (from to merge(_said.value[from], new))
            return true
        }
        if (r.kind == Ring.STOP && MoshRuntime.store.endHelp(from, r.ringId)) {
            HelpNotifier.endedWithoutOk(context, from)
            return true
        }
        return false
    }

    /** What friends said about the alert that is on now. */
    fun current(): Map<String, AlertSaid> = if (saidFor != null && saidFor == MoshRuntime.help.activeAlertId) _said.value else emptyMap()

    /** A friend's alert arrived, or again: tell their phone it reached this one. */
    @Synchronized
    fun confirm(context: Context, from: String, alert: HelpAlert) {
        val now = System.currentTimeMillis()
        // The same alert comes over Bluetooth and the internet; one answer is enough.
        if (now - (confirmedAt[from + alert.alertId] ?: 0L) in 0 until CONFIRM_EVERY_MS) return
        confirmedAt[from + alert.alertId] = now
        if (confirmedAt.size > 100) confirmedAt.entries.removeAll { now - it.value > CONFIRM_EVERY_MS }
        val mine = coming[from]?.takeIf { it.first == alert.alertId }
        MoshRuntime.sender.send(
            if (mine != null) Ring(alert.alertId, Ring.ANSWERED, Ring.REASON_NONE, Ring.REPLY_ON_MY_WAY, "", mine.second)
            else Ring(alert.alertId, Ring.RECEIVED, Ring.REASON_NONE,
                if (HelpNotifier.canAlert(context)) Ring.RECEIVED_LOUD else Ring.RECEIVED_QUIET, "", now), from)
    }

    /** No lock: [HelpNotifier] asks this while holding its own. */
    fun isComing(peer: String): Boolean =
        coming[peer]?.first.let { it != null && it == MoshRuntime.store.activeHelp.value[peer]?.alertId }

    /** "On my way" to [peer]'s alert. False when it is over, or is no longer alert [alertId]. */
    @Synchronized
    fun sayComing(context: Context, peer: String, alertId: String? = null): Boolean {
        val alert = MoshRuntime.store.activeHelp.value[peer]?.takeIf { alertId == null || it.alertId == alertId } ?: return false
        if (coming[peer]?.first != alert.alertId) {
            val live = MoshRuntime.store.activeHelp.value
            coming.keys.retainAll { live.containsKey(it) }
            coming[peer] = alert.alertId to System.currentTimeMillis()
            saveComing()
            confirmedAt.remove(peer + alert.alertId)
            confirm(context, peer, alert)
            MoshMonitor.event(context, "alert_coming")
        }
        HelpNotifier.quiet(context, peer)
        return true
    }

    /** With each tick: ask once after an hour, and say when my alert ran out. */
    fun tick(context: Context) {
        HelpNotifier.showMine(context, when {
            MoshRuntime.help.takeRanOut() -> HelpNotifier.Mine.RAN_OUT
            MoshRuntime.help.stillNeedDue -> HelpNotifier.Mine.STILL_NEED
            else -> null
        }, on = MoshRuntime.help.activeAlertId != null)
    }

    @Synchronized
    fun wipe() { coming.clear(); saveComing(); confirmedAt.clear(); saidFor = null; _said.value = emptyMap() }

    private const val K_COMING = "alert_coming"
    const val CONFIRM_EVERY_MS = 50_000L
}

/** "On my way" on an alert's notification. Not exported: only MoshGrid's own notifications can call it. */
class AlertActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val peer = intent.getStringExtra(HelpNotifier.EXTRA_PEER) ?: return
        if (TurnOff.isOff(context)) return  // turned off: nothing goes out
        if (!AlertProof.sayComing(context, peer, intent.getStringExtra(HelpNotifier.EXTRA_ALERT)))
            android.widget.Toast.makeText(context, "That alert has ended.", android.widget.Toast.LENGTH_LONG).show()
    }
}
