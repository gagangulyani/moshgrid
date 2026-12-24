package com.bitchat.android.mosh

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.bitchat.android.MainActivity
import com.bitchat.android.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "Tell me when Jo is nearby" (task 6.8, boards ProfileNearby, NearbyIn, NearbyShade). Local only: it reads which
 * friends Bluetooth is already connected to, once a minute from [MoshTicker]; no extra scanning and nothing is sent.
 * Rules are in [NearbyWatch]. The notification is quiet and private: the lock screen shows only "A friend is nearby".
 * Discovery-adjacent: check on two physical phones (Mesh Lab) before release.
 */
object MoshNearby {
    private const val CHANNEL_ID = "mosh_nearby"
    const val ACTION_NOT_NOW = "com.bitchat.android.mosh.NEARBY_NOT_NOW"
    const val EXTRA_ID = "id"

    private val watch = NearbyWatch(System::currentTimeMillis)
    private val _strip = MutableStateFlow<String?>(null)
    /** The friend (peer id) the Find strip shows as nearby, until opened or out of range. */
    val strip: StateFlow<String?> = _strip.asStateFlow()

    fun tick(context: Context) {
        if (!MoshRuntime.isInitialised) return
        val prefs = MoshRuntime.prefs
        val watched = prefs.nearbyWatch
        if (watched.isEmpty() || !prefs.bluetooth) { watch.clear(); _strip.value = null; return }
        val friends = MoshRuntime.friends.friends().filter { it.status == FriendStatus.FRIEND && it.noiseKeyHex.lowercase() in watched }
        val mesh = com.bitchat.android.service.MeshServiceHolder.getOrCreate(context.applicationContext)
        val inRange = friends.filter { runCatching { mesh.getPeerInfo(it.peerID)?.isConnected == true }.getOrDefault(false) }
        // Finding them, or Looking for them (its own ring says they're back): no "Jo is nearby" on top.
        val looking = MoshFindSession.finding().toSet() + friends.filter { MoshLooking.isLooking(it.peerID) }.map { it.peerID }
        val keyOf = friends.associate { it.noiseKeyHex.lowercase() to it }
        val told = watch.tick(inRange.map { it.noiseKeyHex.lowercase() }.toSet(), keyOf.keys,
            friends.filter { it.peerID in looking }.map { it.noiseKeyHex.lowercase() }.toSet())
        if (_strip.value != null && inRange.none { it.peerID == _strip.value }) _strip.value = null
        told.mapNotNull { keyOf[it] }.forEach { f -> _strip.value = f.peerID; notify(context, f.peerID, f.displayName) }
    }

    fun dismissStrip() { _strip.value = null }

    fun forget(context: Context, friend: Friend) {
        MoshRuntime.prefs.setNearbyWatch(friend.noiseKeyHex, false)
        if (_strip.value == friend.peerID) _strip.value = null
        runCatching { NotificationManagerCompat.from(context).cancel(id(friend.peerID)) }
    }

    fun wipe() { watch.clear(); _strip.value = null }

    internal fun id(peerID: String) = 0x4E000 + (peerID.hashCode() and 0xFFF)

    /** Plan 6.8: quiet. Android can't lower a channel's importance once it has shipped. */
    internal fun channel(context: Context): String {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Friends nearby", NotificationManager.IMPORTANCE_LOW))
        return CHANNEL_ID
    }

    /** "Jo is back" (Looking for) takes the place of "Jo is nearby": one note per friend. */
    fun cancelNote(context: Context, peerID: String) {
        runCatching { NotificationManagerCompat.from(context).cancel(id(peerID)) }
    }

    private fun notify(context: Context, peerID: String, name: String) {
        if (android.os.Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        runCatching {
            channel(context)
            val id = id(peerID)
            val find = PendingIntent.getActivity(context, id,
                Intent(context, MainActivity::class.java).putExtra(HelpNotifier.EXTRA_OPEN_FIND, peerID)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val notNow = PendingIntent.getBroadcast(context, id,
                Intent(context, NearbyActionReceiver::class.java).setAction(ACTION_NOT_NOW).putExtra(EXTRA_ID, id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val n = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("$name is nearby")
                .setContentText("Connected over Bluetooth")
                .setContentIntent(find)
                .addAction(0, "Find $name", find)
                .addAction(0, "Not now", notNow)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(NotificationCompat.Builder(context, CHANNEL_ID).setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle("A friend is nearby").build())
                .build()
            NotificationManagerCompat.from(context).notify(id, n)
        }.onFailure { MoshMonitor.failed("notify_failed", it) }
    }
}

/** "Not now" on the nearby notification: takes it away. Not exported. */
class NearbyActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != MoshNearby.ACTION_NOT_NOW) return
        runCatching { NotificationManagerCompat.from(context).cancel(intent.getIntExtra(MoshNearby.EXTRA_ID, 0)) }
        MoshNearby.dismissStrip()
    }
}
