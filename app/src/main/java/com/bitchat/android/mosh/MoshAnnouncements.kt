package com.bitchat.android.mosh

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.bitchat.android.MainActivity
import com.bitchat.android.R
import com.bitchat.android.service.MeshServiceHolder
import com.bitchat.android.model.NoisePayload
import com.bitchat.android.model.NoisePayloadType
import com.bitchat.android.nostr.DefaultNostrRelays
import com.bitchat.android.nostr.NostrEvent
import com.bitchat.android.nostr.NostrFilter
import com.bitchat.android.nostr.NostrRelayManager
import com.google.gson.Gson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Announcements at runtime (1.6): read from MoshGrid's own relay, shown once (notification + a dot on the bell),
 * and passed on over Bluetooth to nearby MoshGrid phones. Rules and checks: [Announcements].
 */
object MoshAnnouncements {
    /** The maker's key; debug builds may set a test key (E2E). */
    @Volatile var makerKey: String = com.bitchat.android.BuildConfig.MAKER_PUBKEY

    private val _current = MutableStateFlow<Announcements.Announcement?>(null)
    /** The newest announcement not opened yet: lights the bell on Chats. */
    val current: StateFlow<Announcements.Announcement?> = _current.asStateFlow()

    private val _history = MutableStateFlow<List<Announcements.Announcement>>(emptyList())
    /** Every announcement this phone got, newest first: "From MoshGrid" on the Notifications page. */
    val history: StateFlow<List<Announcements.Announcement>> = _history.asStateFlow()
    @Volatile private var historyLoaded = false

    /** Reads the saved history once (call from the UI). */
    fun loadHistory(context: Context) {
        if (historyLoaded) return
        historyLoaded = true
        _history.value = AnnouncementHistory.decode(prefsOf(context).getString("history", null))
    }

    private fun prefsOf(context: Context) = context.applicationContext.getSharedPreferences("moshgrid_announcements", Context.MODE_PRIVATE)

    private val gson = Gson()
    private val seen = LinkedHashSet<String>()
    @Volatile private var subscription: String? = null

    /** Listen on the own relay (call once Nostr is up). Off when no maker key is built in. */
    fun start(context: Context) {
        // Called on every tick: subscribes once Internet is on (a subscription made while it is off is dropped).
        if (makerKey.isBlank() || subscription != null) return
        if (!MoshRuntime.isInitialised || !nostrAllowed(MoshRuntime.prefs)) return
        val app = context.applicationContext
        val filter = NostrFilter.Builder().authors(makerKey.lowercase()).kinds(Announcements.KIND).tag("d", Announcements.D_TAG).limit(1).build()
        subscription = NostrRelayManager.getInstance(app).subscribe(filter, handler = { ev -> handle(app, ev, hops = 0) },
            targetRelayUrls = listOf(DefaultNostrRelays.own()))
    }

    /** Wire format over Bluetooth: one byte of hops, then the signed event as JSON. */
    fun onMesh(context: Context, data: ByteArray) {
        if (data.size < 2 || data.size > 4096) return
        val ev = runCatching { gson.fromJson(String(data, 1, data.size - 1, Charsets.UTF_8), NostrEvent::class.java) }.getOrNull() ?: return
        handle(context.applicationContext, ev, hops = data[0].toInt() and 0xFF)
    }

    @Synchronized
    private fun handle(app: Context, ev: NostrEvent, hops: Int) {
        val a = Announcements.parse(ev, makerKey, System.currentTimeMillis() / 1000) ?: return
        if (!seen.add(a.id)) return
        val prefs = prefsOf(app)
        loadHistory(app)
        _history.value = AnnouncementHistory.add(_history.value, a)
        prefs.edit().putString("history", AnnouncementHistory.encode(_history.value)).apply()
        if (prefs.getString("dismissed", null) != a.id) _current.value = a
        if (prefs.getString("notified", null) != a.id) {
            prefs.edit().putString("notified", a.id).apply()
            notify(app, a)
        }
        if (Announcements.shouldPassOn(hops)) passOn(app, ev, hops + 1)
    }

    private fun passOn(app: Context, ev: NostrEvent, hops: Int) = runCatching {
        if (!MoshRuntime.isInitialised || !MoshRuntime.prefs.bluetooth) return@runCatching
        val json = gson.toJson(ev).toByteArray(Charsets.UTF_8)
        val payload = NoisePayload(NoisePayloadType.ANNOUNCE, byteArrayOf(hops.toByte()) + json)
        val mesh = MeshServiceHolder.getUnifiedOrCreate(app)
        com.bitchat.android.services.AppStateStore.peers.value.forEach { peer -> mesh.sendMoshPayload(payload, peer) }
    }.onFailure { MoshMonitor.failed("announce_pass_on_failed", it) }

    fun dismiss(context: Context) {
        val a = _current.value ?: return
        context.getSharedPreferences("moshgrid_announcements", Context.MODE_PRIVATE).edit().putString("dismissed", a.id).apply()
        _current.value = null
    }

    private fun notify(app: Context, a: Announcements.Announcement) {
        if (android.os.Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(
                app, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        runCatching {
            val nm = app.getSystemService(NotificationManager::class.java)
            if (nm?.getNotificationChannel(CHANNEL_ID) == null)
                nm?.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Announcements from MoshGrid", NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(app, NOTIFICATION_ID, Intent(app, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            // Short (board Shade, R12): the whole note is one tap away, on the News page.
            val copy = NoteCopy.news(MessageMarkup.preview(a.text).lineSequence().first())
            NotificationManagerCompat.from(app).notify(NOTIFICATION_ID, NotificationCompat.Builder(app, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification).setContentTitle(copy.title).setContentText(copy.text)
                .setContentIntent(open).setAutoCancel(true).build())
        }.onFailure { MoshMonitor.failed("notify_failed", it) }
    }

    /** Debug/test only. */
    @Synchronized internal fun resetForTest() { seen.clear(); _current.value = null; subscription = null; _history.value = emptyList(); historyLoaded = false }

    private const val CHANNEL_ID = "mosh_announcements"
    private const val NOTIFICATION_ID = 0x41_4E_4E
}
