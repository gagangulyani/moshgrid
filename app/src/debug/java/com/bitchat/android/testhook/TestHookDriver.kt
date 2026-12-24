package com.bitchat.android.testhook

import android.content.Context
import kotlinx.coroutines.launch
import android.content.Intent
import android.util.Log
import com.bitchat.android.favorites.FavoritesPersistenceService
import com.bitchat.android.features.file.FileUtils
import com.bitchat.android.features.voice.LiveVoiceEvent
import com.bitchat.android.features.voice.LiveVoiceManager
import com.bitchat.android.features.voice.LiveVoicePreferences
import com.bitchat.android.features.voice.LiveVoiceScope
import com.bitchat.android.features.voice.LiveVoiceTarget
import com.bitchat.android.features.voice.LiveVoiceCapture
import com.bitchat.android.identity.SecureIdentityStateManager
import com.bitchat.android.mesh.MeshService
import com.bitchat.android.mesh.PrivateMediaPreparation
import com.bitchat.android.mesh.TransferProgressManager
import com.bitchat.android.model.BitchatFilePacket
import com.bitchat.android.model.RoutedPacket
import com.bitchat.android.noise.NoiseSession
import com.bitchat.android.protocol.BitchatPacket
import com.bitchat.android.service.MeshForegroundService
import com.bitchat.android.service.MeshServiceHolder
import com.bitchat.android.service.TransportBridgeService
import com.bitchat.android.services.AppStateStore
import com.bitchat.android.ui.DataManager
import com.bitchat.android.ui.PrivateMediaRecipientResolver
import com.bitchat.android.util.AppConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Headless engine behind [TestHookReceiver]. Drives the public [MeshService] API and
 * observes state via [AppStateStore] flows (never touches the single-slot mesh delegate).
 */
object TestHookDriver {
    private val fieldWatches = HashMap<String, () -> Unit>()

    private const val TAG = TestHookReceiver.TAG

    private const val DEFAULT_SCAN_TIMEOUT_MS = 30_000L
    private const val DEFAULT_CONNECT_TIMEOUT_MS = 30_000L
    private const val DEFAULT_HANDSHAKE_TIMEOUT_MS = 30_000L
    private const val DEFAULT_RECV_TIMEOUT_MS = 60_000L
    private const val DEFAULT_FILE_TIMEOUT_MS = 180_000L

    suspend fun execute(context: Context, cmd: String, intent: Intent): JSONObject {
        Log.d(TAG, "execute cmd=$cmd")
        val result = when (cmd) {
            "ping" -> ok(cmd).put("pong", true).put("package", context.packageName)
            "start" -> start(context)
            "stop" -> stop(context)
            "whoami" -> whoami(context)
            "set_nickname" -> setNickname(context, intent.requiredString("name"))
            "scan" -> scan(context, intent)
            "peers" -> peers(context)
            "connect" -> connect(intent.requiredString("peer"), intent)
            "handshake" -> handshake(context, intent.requiredString("peer"), intent)
            "session" -> session(context, intent.requiredString("peer"))
            "announce" -> announce(context)
            "broadcast_msg" -> broadcastMsg(context, intent.requiredString("content"), intent.getStringExtra("channel"))
            "dm_send" -> dmSend(context, intent.requiredString("peer"), intent.requiredString("content"), intent.getStringExtra("msg_id"))
            "dm_recv" -> dmRecv(context, intent)
            // Instant: is a message containing [contains] already in this phone's chats? (E2E polls this
            // instead of opening the chat screen every few seconds.)
            "dm_has" -> {
                val contains = intent.requiredString("contains")
                val found = AppStateStore.privateMessages.value.values.flatten().filter { it.content.contains(contains) }
                ok("dm_has").put("has", found.isNotEmpty()).put("count", found.size).put("msg_id", found.lastOrNull()?.id ?: "")
            }
            // Debug only (1.8 E2E): is message [msg_id] here, and is it deleted for everyone?
            "dm_deleted" -> {
                val id = intent.requiredString("msg_id")
                val m = AppStateStore.privateMessages.value.values.flatten().firstOrNull { it.id == id }
                ok("dm_deleted").put("present", m != null).put("deleted", m != null && com.bitchat.android.mosh.DeletedMessage.isDeleted(m))
                    .put("seen", AppStateStore.hasSeenMessage(id))
            }
            // Debug only (1.8 E2E): "Delete for everyone" for any id, even one this phone never showed (a delete that
            // gets to the friend before its message). Same router call as the long-press action.
            "dm_delete_for_everyone" -> {
                val conv = com.bitchat.android.services.ContactDirectory.canonicalConversationId(intent.requiredString("peer"))
                val router = com.bitchat.android.services.MessageRouter.tryGetInstance()
                if (router == null) err("dm_delete_for_everyone", "no router")
                else ok("dm_delete_for_everyone").put("queued", router.deleteForEveryone(intent.requiredString("msg_id"), conv))
            }
            // Debug only (1.8 E2E): where my delete for [msg_id] is: WAITING, DONE, GAVE_UP or "".
            "delete_state" -> ok("delete_state")
                .put("state", com.bitchat.android.services.MessageDeletes.states.value[intent.requiredString("msg_id")]?.name ?: "")
            // Debug only (1.8 E2E): send a text with a chosen id through the router (best path, retried until acked),
            // without adding it to this phone's chat: a late or early copy of a message.
            "dm_send_routed" -> {
                val router = com.bitchat.android.services.MessageRouter.tryGetInstance()
                if (router == null) err("dm_send_routed", "no router") else {
                    val id = intent.requiredString("msg_id")
                    val route = router.sendPrivate(intent.requiredString("content"), intent.requiredString("peer"), "", id)
                    ok("dm_send_routed").put("msg_id", id).put("route", route.name)
                }
            }
            // Debug only (1.8 E2E): "Send again" on my message containing [contains], through the same router call
            // as the status panel's button (same id, through the outbox).
            "dm_send_again" -> {
                val conv = com.bitchat.android.services.ContactDirectory.canonicalConversationId(intent.requiredString("peer"))
                val contains = intent.requiredString("contains")
                val m = AppStateStore.privateMessages.value[conv].orEmpty().lastOrNull { it.content.contains(contains) }
                val router = com.bitchat.android.services.MessageRouter.tryGetInstance()
                if (m == null || router == null) err("dm_send_again", if (m == null) "no such message" else "no router") else {
                    val route = router.sendAgain(m.id, conv, m.content, m.recipientNickname ?: "")
                    ok("dm_send_again").put("msg_id", m.id).put("route", route.name)
                }
            }
            // Debug only (1.8 E2E): how many of my messages wait in the outbox for a receipt.
            "outbox" -> {
                val router = com.bitchat.android.services.MessageRouter.tryGetInstance()
                if (router == null) err("outbox", "no router") else ok("outbox").put("size", router.outbox.size)
            }
            // Saved street maps (debug only; E2E uses a small synthetic box in open ocean).
            "maps_save" -> withContext(Dispatchers.Main) {
                com.bitchat.android.mosh.OfflineMaps.ensure(context)
                val box = com.bitchat.android.mosh.GeoBox(intent.requiredString("south").toDouble(), intent.requiredString("west").toDouble(),
                    intent.requiredString("north").toDouble(), intent.requiredString("east").toDouble())
                ok("maps_save").put("started", com.bitchat.android.mosh.OfflineMaps.save(context, intent.getStringExtra("name") ?: "Test map", box) { })
            }
            "maps_list" -> withContext(Dispatchers.Main) {
                com.bitchat.android.mosh.OfflineMaps.ensure(context)
                val list = org.json.JSONArray()
                com.bitchat.android.mosh.OfflineMaps.maps.value.forEach { m ->
                    list.put(JSONObject().put("id", m.id).put("name", m.name).put("percent", m.percent ?: JSONObject.NULL)
                        .put("light_ready", m.lightReady).put("needs_update", m.needsUpdate))
                }
                ok("maps_list").put("maps", list)
            }
            "maps_refresh" -> withContext(Dispatchers.Main) {
                com.bitchat.android.mosh.OfflineMaps.ensure(context); com.bitchat.android.mosh.OfflineMaps.refresh(context); ok("maps_refresh")
            }
            "msg_recv" -> msgRecv(context, intent)
            "favorite_set" -> favoriteSet(
                context,
                intent.requiredString("peer"),
                intent.getBooleanExtra("enabled", true)
            )
            "favorite_status" -> favoriteStatus(context, intent.requiredString("peer"))
            // MoshGrid (debug only): make a peer a friend, send friend-only payloads, read state.
            "mosh_befriend" -> moshBefriend(context, intent.requiredString("peer"), intent.getStringExtra("name") ?: "Test friend", intent.getBooleanExtra("exchange_key", false) || intent.getStringExtra("exchange_key") == "true")
            "mosh_send" -> {
                extraLat = intent.getStringExtra("lat")?.toDoubleOrNull(); extraLon = intent.getStringExtra("lon")?.toDoubleOrNull()
                extraBattery = intent.getStringExtra("battery")?.toIntOrNull()
                moshSend(context, intent.requiredString("peer"), intent.requiredString("kind"), intent.getStringExtra("token") ?: "t")
            }
            "mosh_state" -> moshState(context, intent.requiredString("peer"))
            // Website screenshots in both themes (debug only).
            "theme" -> {
                val pref = when (intent.getStringExtra("value")) {
                    "light" -> com.bitchat.android.ui.theme.ThemePreference.Light
                    "system" -> com.bitchat.android.ui.theme.ThemePreference.System
                    else -> com.bitchat.android.ui.theme.ThemePreference.Dark
                }
                com.bitchat.android.ui.theme.ThemePreferenceManager.set(context, pref)
                ok("theme").put("value", pref.name)
            }
            "mosh_demo" -> moshDemo(context, intent.getStringExtra("lat")?.toDoubleOrNull() ?: 0.5, intent.getStringExtra("lon")?.toDoubleOrNull() ?: 0.25, intent.getStringExtra("help") == "true", intent.getStringExtra("meeting"),
                intent.getStringExtra("count")?.toIntOrNull() ?: 0, intent.getStringExtra("meeting_by"))
            "mosh_help" -> moshHelp(context, intent.requiredString("action"))
            // Debug only: move my synthetic position (metres north/east of the public venue point) for screen recordings.
            // Debug only: drive the demo group for screen recordings (sent, receipts, a reply).
            "mosh_group" -> {
                val g = com.bitchat.android.mosh.MoshGroups
                val grp = g.store.group("demo-group")
                val me = g.myKeyHex()
                if (grp == null || me == null) err("mosh_group", "no demo group") else {
                    val who = intent.getStringExtra("who").orEmpty()
                    val member = grp.roster.members.firstOrNull { it.name == who }
                    val mine = grp.messages.lastOrNull { it.fromKeyHex == me }
                    val now = System.currentTimeMillis()
                    when (intent.getStringExtra("action")) {
                        "sent" -> mine?.status?.keys?.forEach { k -> g.store.markSent(grp.id, mine.id, k, now, overInternet = false) }
                        "delivered", "read" -> if (member != null && mine != null) g.store.applyReceipt(member.noiseKeyHex,
                            com.bitchat.android.mosh.GroupReceipt(grp.id, mine.id, intent.getStringExtra("action") == "read", now))
                        "reply" -> if (member != null) g.store.applyMessage(member.noiseKeyHex, com.bitchat.android.mosh.GroupMessage(
                            grp.id, java.util.UUID.randomUUID().toString().take(12), 0, intent.getStringExtra("text").orEmpty(), now), now)
                    }
                    ok("mosh_group")
                }
            }
            // Debug only: a synthetic person (random keys, made-up name) uses my invite link, for UI checks.
            "mosh_invite" -> {
                com.bitchat.android.mosh.MoshRuntime.init(context)
                val link = com.bitchat.android.mosh.MoshInvites.myLink(context)
                if (link == null) err("mosh_invite", "keys not ready") else {
                    val rnd = java.security.SecureRandom()
                    fun hex() = ByteArray(32).also { rnd.nextBytes(it) }.joinToString("") { "%02x".format(it) }
                    val nostr = hex()
                    com.bitchat.android.mosh.MoshInvites.onReceived(context, nostr, com.bitchat.android.mosh.FriendInvite(
                        com.bitchat.android.mosh.FriendInvite.REQUEST, link.token, hex(), nostr,
                        intent.getStringExtra("name") ?: "Maya", System.currentTimeMillis()))
                    ok("mosh_invite").put("link", link.url())
                }
            }
            // Debug only: a synthetic person (random keys, made-up name) who scanned my code tells me over
            // Bluetooth that they added me, as the real flow does; "nameless" first sends an older app's note.
            "mosh_added" -> {
                com.bitchat.android.mosh.MoshRuntime.init(context)
                val rnd = java.security.SecureRandom()
                fun hex() = ByteArray(32).also { rnd.nextBytes(it) }.joinToString("") { "%02x".format(it) }
                // "noise"/"nostr" reuse an earlier fake person; added=false sends only the nameless note.
                val noise = intent.getStringExtra("noise") ?: hex(); val nostr = intent.getStringExtra("nostr") ?: hex()
                if (intent.getStringExtra("nameless") == "true") com.bitchat.android.mosh.MoshInvites.onFavoritedNearby(context, noise, nostr)
                if (intent.getStringExtra("added") != "false") com.bitchat.android.mosh.MoshInvites.onMeshInvite(context, noise, com.bitchat.android.mosh.FriendInvite(
                    com.bitchat.android.mosh.FriendInvite.ADDED, com.bitchat.android.mosh.FriendInvite.NO_TOKEN, noise, nostr,
                    intent.getStringExtra("name") ?: "Maya", System.currentTimeMillis()))
                ok("mosh_added").put("noise", noise).put("nostr", nostr).put("requests", com.bitchat.android.mosh.MoshInvites.requests.value.size)
            }
            // Debug only (1.5.0 E2E): a synthetic JPEG carrying GPS EXIF at a made-up point (0.5, 0.25),
            // to prove the photo that leaves the phone has none.
            "make_test_jpeg" -> {
                val f = java.io.File(context.cacheDir, "e2e_photo.jpg")
                val bmp = android.graphics.Bitmap.createBitmap(2400, 1600, android.graphics.Bitmap.Config.ARGB_8888)
                val c = android.graphics.Canvas(bmp); val paint = android.graphics.Paint()
                for (i in 0 until 40) { paint.color = (0xFF000000.toInt() or (i * 6151 and 0xFFFFFF)); c.drawRect(i * 60f, 0f, i * 60f + 60f, 1600f, paint) }
                java.io.FileOutputStream(f).use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, it) }
                androidx.exifinterface.media.ExifInterface(f.absolutePath).apply { setLatLong(0.5, 0.25); saveAttributes() }
                ok("make_test_jpeg").put("path", f.absolutePath).put("gps", androidx.exifinterface.media.ExifInterface(f.absolutePath).latLong != null)
            }
            // Debug only: send a photo (path on this phone) to a friend through the app's own path
            // (compress, then Bluetooth or the relay). Reports what was produced.
            "chat_send_image" -> {
                val vm = com.bitchat.android.ui.ChatViewModel.currentRef?.get()
                val out = com.bitchat.android.features.media.ImageUtils.downscalePathAndSaveToAppFiles(context, intent.requiredString("path"))
                if (vm == null || out == null) err("chat_send_image", "no chat model or compress failed") else {
                    val bytes = java.io.File(out).readBytes()
                    vm.sendImageNote(intent.requiredString("peer"), null, out)
                    ok("chat_send_image").put("bytes", bytes.size)
                        .put("webp", bytes.size > 12 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" && String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP")
                        .put("gps", androidx.exifinterface.media.ExifInterface(out).latLong != null)
                }
            }
            "chat_send_voice" -> {
                val vm = com.bitchat.android.ui.ChatViewModel.currentRef?.get()
                if (vm == null) err("chat_send_voice", "no chat model") else {
                    vm.sendVoiceNote(intent.requiredString("peer"), null, intent.requiredString("path"))
                    ok("chat_send_voice")
                }
            }
            // Debug only: the private messages with a peer: type, delivery status, file facts.
            "chat_media" -> {
                val conv = com.bitchat.android.services.ContactDirectory.canonicalConversationId(intent.requiredString("peer"))
                val list = com.bitchat.android.services.AppStateStore.privateMessages.value[conv].orEmpty()
                val arr = org.json.JSONArray()
                list.forEach { m ->
                    val o = org.json.JSONObject().put("id", m.id).put("type", m.type.name).put("status", m.deliveryStatus?.javaClass?.simpleName ?: "")
                    if (m.type != com.bitchat.android.model.BitchatMessageType.Message) {
                        val f = java.io.File(m.content)
                        o.put("bytes", if (f.exists()) f.length() else -1)
                        if (m.type == com.bitchat.android.model.BitchatMessageType.Image && f.exists())
                            o.put("gps", androidx.exifinterface.media.ExifInterface(f.absolutePath).latLong != null)
                    }
                    arr.put(o)
                }
                ok("chat_media").put("messages", arr)
            }
            // Debug only (1.6 E2E): my friend QR text, and feeding a scanned QR text through the app's add path
            // (the emulator camera can't film a real code).
            "mosh_short_link" -> {
                // What 1.6 to 1.8.0 shared: the app no longer makes these but still opens them.
                val u = com.bitchat.android.mosh.MoshInvites.myLink(context)?.let { link ->
                    com.bitchat.android.nostr.NostrIdentityBridge.getCurrentNostrIdentity(context)?.let { me ->
                        val code = com.bitchat.android.mosh.ShortLinks.newCode()
                        com.bitchat.android.nostr.NostrRelayManager.getInstance(context).sendEvent(
                            me.signEvent(com.bitchat.android.mosh.ShortLinks.unsignedEvent(code, link, System.currentTimeMillis() / 1000, me.publicKeyHex)),
                            relayUrls = listOf(com.bitchat.android.nostr.DefaultNostrRelays.own()))
                        com.bitchat.android.mosh.ShortLinks.url(code)
                    }
                }
                if (u == null) err("mosh_short_link", "no short link (internet off or keys not ready)") else ok("mosh_short_link").put("link", u)
            }
            // Debug only (smart-network E2E): the paths a private message to this friend would try now, in order.
            "route_state" -> {
                val router = com.bitchat.android.services.MessageRouter.tryGetInstance()
                if (router == null) err("route_state", "no router") else {
                    val peer = intent.requiredString("peer")
                    val res = com.bitchat.android.services.ContactDirectory.resolve(peer)
                    val meshTarget = res.meshPeerID ?: peer.takeIf { com.bitchat.android.services.ContactIdentityResolver.isMeshPeerId(it) }
                    val snap = router.linkSnapshot(meshTarget, res.noiseKeyHex ?: peer)
                    val plan = com.bitchat.android.services.PathChooser.plan(snap)
                    ok("route_state")
                        .put("order", org.json.JSONArray(plan.order.map { it.name }))
                        .put("together", plan.together)
                        .put("ble_ready", snap.bleReady).put("ble_seen_ago_ms", snap.bleSeenAgoMs ?: JSONObject.NULL)
                        .put("ble_direct", snap.bleDirect)
                        .put("internet_up", snap.internetUp).put("internet_answering", snap.internetAnswering)
                        .put("nostr_reachable", snap.nostrReachable)
                }
            }
            // Debug only (smart-network E2E): what "Send invite link" hands the share sheet, built by the same code
            // as the buttons but captured instead of opening the chooser. Reports the type, the text, and the picture
            // (PNG bytes and the link its QR holds).
            "invite_share" -> {
                com.bitchat.android.mosh.MoshRuntime.init(context)
                var started: Intent? = null
                val capture = object : android.content.ContextWrapper(context.applicationContext) {
                    override fun startActivity(intent: Intent?) { started = intent }
                }
                com.bitchat.android.ui.mosh.shareMyInvite(capture)
                @Suppress("DEPRECATION")
                val send = started?.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (send == null) err("invite_share", "no share intent (keys not ready?)") else {
                    @Suppress("DEPRECATION")
                    val stream = send.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
                    val bytes = stream?.let { u -> runCatching { context.contentResolver.openInputStream(u)?.use { it.readBytes() } }.getOrNull() }
                    val png = bytes != null && bytes.size > 8 && bytes.copyOfRange(0, 8).contentEquals(
                        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
                    val qr = bytes?.let { b -> runCatching {
                        val bmp = android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size)
                        val px = IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }
                        com.google.zxing.qrcode.QRCodeReader().decode(com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(
                            com.google.zxing.RGBLuminanceSource(bmp.width, bmp.height, px)))).text
                    }.getOrNull() }
                    ok("invite_share")
                        .put("chooser", started?.action ?: "")
                        .put("type", send.type ?: "")
                        .put("text", send.getStringExtra(Intent.EXTRA_TEXT) ?: "")
                        .put("has_stream", stream != null)
                        .put("grants_read", send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0 && send.clipData != null)
                        .put("png", png).put("bytes", bytes?.size ?: 0)
                        .put("qr", qr ?: "")
                }
            }
            // Debug only (1.6 E2E): two synthetic peers' Help alerts at made-up points, then their cancels.
            "fake_help_two" -> {
                val now = System.currentTimeMillis()
                val peers = listOf("e2e0000000000001", "e2e0000000000002")
                peers.forEachIndexed { i, p ->
                    val change = if (intent.getStringExtra("clear") == "true")
                        com.bitchat.android.mosh.MoshRuntime.store.apply(p, com.bitchat.android.mosh.HelpCancel("e2e-help-$i", now))
                    else com.bitchat.android.mosh.MoshRuntime.store.apply(p,
                        com.bitchat.android.mosh.HelpAlert("e2e-help-$i", 0.5 + i * 0.0005, 0.25, 6f, "E2E note $i", now - i * 60_000L))
                    change.toString()
                }
                ok("fake_help_two").put("active", com.bitchat.android.mosh.MoshRuntime.store.activeHelp.value.size)
            }
            // Debug only (1.6 E2E): a throwaway test maker key signs an announcement and sends it to the relay; the
            // phone that runs "trust" uses that key instead of the built-in one. Never in release builds.
            "announce_test" -> {
                val app = context.applicationContext
                val prefs = app.getSharedPreferences("e2e_maker", Context.MODE_PRIVATE)
                val key = prefs.getString("priv", null)?.let { priv -> com.bitchat.android.nostr.NostrIdentity(priv, prefs.getString("pub", "")!!, "", 0) }
                when (intent.getStringExtra("action")) {
                    "make" -> {
                        val id = com.bitchat.android.nostr.NostrIdentity.generate()
                        prefs.edit().putString("priv", id.privateKeyHex).putString("pub", id.publicKeyHex).apply()
                        ok("announce_test").put("pub", id.publicKeyHex)
                    }
                    "trust" -> { com.bitchat.android.mosh.MoshAnnouncements.makerKey = intent.requiredString("pub")
                        com.bitchat.android.mosh.MoshAnnouncements.resetForTest(); com.bitchat.android.mosh.MoshAnnouncements.start(app); ok("announce_test") }
                    "send" -> if (key == null) err("announce_test", "no key") else {
                        val now = System.currentTimeMillis() / 1000
                        val ev = key.signEvent(com.bitchat.android.mosh.Announcements.unsignedEvent(java.util.UUID.randomUUID().toString().take(12),
                            intent.requiredString("text"), null, now, now + 3600, key.publicKeyHex))
                        com.bitchat.android.nostr.NostrRelayManager.getInstance(app).sendEvent(ev, listOf(com.bitchat.android.nostr.DefaultNostrRelays.own()))
                        ok("announce_test")
                    }
                    else -> ok("announce_test").put("current", com.bitchat.android.mosh.MoshAnnouncements.current.value?.text ?: "")
                }
            }
            "my_qr" -> {
                val nick = context.getSharedPreferences("bitchat_prefs", Context.MODE_PRIVATE).getString("nickname", null) ?: "anon"
                val npub = com.bitchat.android.nostr.NostrIdentityBridge.getCurrentNostrIdentity(context)?.npub
                val qr = com.bitchat.android.services.VerificationService.buildMyQRString(nick, npub)
                if (qr == null) err("my_qr", "no QR") else ok("my_qr").put("qr", qr)
            }
            "scan_qr" -> {
                val qr = com.bitchat.android.services.VerificationService.verifyScannedQR(intent.requiredString("qr"))
                val vm = com.bitchat.android.ui.ChatViewModel.currentRef?.get()
                if (qr == null || vm == null) err("scan_qr", "bad QR or no chat model") else {
                    // Diagnostic: is the scanned phone still listed as a Bluetooth peer (the in-person path)?
                    val listed = vm.connectedPeers.value.any { pid ->
                        vm.meshServiceFacade.getPeerInfo(pid)?.noisePublicKey?.joinToString("") { "%02x".format(it) }.equals(qr.noiseKeyHex, ignoreCase = true) }
                    ok("scan_qr").put("listed_nearby", listed).put("added", vm.addFriendFromQr(qr))
                }
            }
            "ring" -> {
                val r = com.bitchat.android.mosh.MoshRings.ring(context, intent.requiredString("peer"))
                ok("ring").put("result", r.toString())
            }
            "ring_state" -> {
                val nm = context.getSystemService(android.app.NotificationManager::class.java)
                val ringing = nm?.activeNotifications?.any { it.id == com.bitchat.android.mosh.MoshRings.NOTIFICATION_ID } == true
                val out = com.bitchat.android.mosh.MoshRings.outgoing.value[intent.getStringExtra("peer") ?: ""]
                ok("ring_state").put("ringing", ringing).put("answered", out?.answeredReply ?: -9)
                    .put("received", out?.receivedMs != null).put("quiet", out?.quiet == true)
                    .put("line", out?.let { o -> com.bitchat.android.mosh.RingBook.statusLine("X", o.startedMs, System.currentTimeMillis(), o.receivedMs, o.quiet,
                        o.answeredReply, o.stopped, com.bitchat.android.mosh.MoshRings.confirms(intent.getStringExtra("peer") ?: "")) } ?: "")
            }
            // Debug only (screenshots): made-up Bluetooth readings for the demo friend [name], getting stronger
            // for [seconds], so the close-range Find panel can be shown. Nothing is sent anywhere.
            "close_demo" -> {
                val name = intent.getStringExtra("name") ?: "Priya"
                val peer = com.bitchat.android.mosh.MoshRuntime.friends.friends().firstOrNull { it.displayName == name }?.peerID
                if (peer == null) err("close_demo", "no demo friend $name") else {
                    val seconds = intent.getStringExtra("seconds")?.toIntOrNull() ?: 90
                    // Signal ramps from [from] to [to] dBm (defaults: Close to Next to you).
                    val from = intent.getStringExtra("from")?.toIntOrNull() ?: -72
                    val to = intent.getStringExtra("to")?.toIntOrNull() ?: -58
                    val unwatch = com.bitchat.android.mosh.CloseRangeSignal.watch(peer)
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
                        val steps = seconds * 5
                        for (i in 0 until steps) {
                            val rssi = from + ((to - from) * i / steps.coerceAtLeast(1))
                            com.bitchat.android.mosh.CloseRangeSignal.onScan(peer, rssi, null, android.os.SystemClock.elapsedRealtime())
                            kotlinx.coroutines.delay(200)
                        }
                        unwatch()
                    }
                    ok("close_demo").put("peer", peer)
                }
            }
            // Screenshots of the signal-driven Finding page: a direction (an emulator can't turn) and their light's state.
            "close_dir_demo" -> {
                val name = intent.getStringExtra("name") ?: "Priya"
                val peer = com.bitchat.android.mosh.MoshRuntime.friends.friends().firstOrNull { it.displayName == name }?.peerID
                if (peer == null) err("close_dir_demo", "no demo friend $name") else {
                    com.bitchat.android.mosh.CloseRangeSignal.directionForDemo(peer, intent.getStringExtra("deg")?.toDoubleOrNull() ?: 325.0,
                        android.os.SystemClock.elapsedRealtime())
                    ok("close_dir_demo")
                }
            }
            // Emulator test of direction: made-up readings for the demo friend [name] standing at compass bearing
            // [peak], as a body would shadow them: [base] dBm ± 10 with the phone's real heading (turn the emulator's
            // compass to sweep). Advertised at -7 dBm. Nothing is sent anywhere.
            "close_turn_demo" -> {
                val name = intent.getStringExtra("name") ?: "Priya"
                val peer = com.bitchat.android.mosh.MoshRuntime.friends.friends().firstOrNull { it.displayName == name }?.peerID
                if (peer == null) err("close_turn_demo", "no demo friend $name") else {
                    val peak = intent.getStringExtra("peak")?.toDoubleOrNull() ?: 150.0
                    val base = intent.getStringExtra("base")?.toDoubleOrNull() ?: -74.0
                    val seconds = intent.getStringExtra("seconds")?.toIntOrNull() ?: 60
                    val everyMs = intent.getStringExtra("every_ms")?.toLongOrNull() ?: 250L
                    val unwatch = com.bitchat.android.mosh.CloseRangeSignal.watch(peer)
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
                        val end = android.os.SystemClock.elapsedRealtime() + seconds * 1000L
                        while (android.os.SystemClock.elapsedRealtime() < end) {
                            val h = com.bitchat.android.mosh.CloseRangeSignal.lastHeadingForDemo()
                            val rssi = base + (if (h == null) 0.0 else 10 * Math.cos(Math.toRadians(h - peak)))
                            com.bitchat.android.mosh.CloseRangeSignal.onScan(peer, rssi.toInt(), -7, android.os.SystemClock.elapsedRealtime())
                            kotlinx.coroutines.delay(everyMs)
                        }
                        unwatch()
                    }
                    ok("close_turn_demo").put("peer", peer)
                }
            }
            // Emulator test of direction: turn the (stand-in) compass a full circle over [seconds], [turns] times, then stop.
            "compass_turn" -> {
                val seconds = intent.getStringExtra("seconds")?.toDoubleOrNull() ?: 30.0
                val turns = intent.getStringExtra("turns")?.toIntOrNull() ?: 1
                val endAt = intent.getStringExtra("end")?.toDoubleOrNull() ?: 0.0
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
                    val steps = (seconds * 20).toInt()
                    repeat(turns) { repeat(steps) { i -> com.bitchat.android.mosh.CompassDemo.heading.value = 360.0 * i / steps; kotlinx.coroutines.delay(50) } }
                    com.bitchat.android.mosh.CompassDemo.heading.value = endAt
                }
                ok("compass_turn")
            }
            "compass_set" -> {
                com.bitchat.android.mosh.CompassDemo.heading.value = intent.getStringExtra("deg")?.toDoubleOrNull()
                ok("compass_set")
            }
            // Emulator test of the walk direction (plan revision 6 A): walk [legs] ("heading:seconds,..."), the stand-in
            // compass pointing the way I walk, the accelerometer shaking like steps, and readings from a friend standing
            // at [fx],[fy] metres (synthetic) from where the walk starts: −62 dBm at 1 m, n 2.5, body shadow ±8 dB.
            "walk_demo" -> {
                val name = intent.getStringExtra("name") ?: "Priya"
                val peer = com.bitchat.android.mosh.MoshRuntime.friends.friends().firstOrNull { it.displayName == name }?.peerID
                if (peer == null) err("walk_demo", "no demo friend $name") else {
                    val fx = intent.getStringExtra("fx")?.toDoubleOrNull() ?: 4.0
                    val fy = intent.getStringExtra("fy")?.toDoubleOrNull() ?: 14.0
                    val legs = (intent.getStringExtra("legs") ?: "0:8,90:8,200:7").split(",").map { it.split(":").let { (h, t) -> h.toDouble() to t.toDouble() } }
                    val unwatch = com.bitchat.android.mosh.CloseRangeSignal.watch(peer)
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
                        // Position follows real time (the app's path does too), so both walk the same distance.
                        var x = 0.0; var y = 0.0; var lastRead = 0L
                        fun read(now: Long, h: Double) {
                            if (now - lastRead < 250) return
                            lastRead = now
                            val b = (Math.toDegrees(Math.atan2(fx - x, fy - y)) + 360) % 360
                            val rssi = -62 - 25 * Math.log10(Math.hypot(fx - x, fy - y).coerceAtLeast(0.5)) + 8 * Math.cos(Math.toRadians(b - h))
                            com.bitchat.android.mosh.CloseRangeSignal.onScan(peer, rssi.toInt(), -7, now)
                        }
                        for ((h, seconds) in legs) {
                            com.bitchat.android.mosh.CompassDemo.heading.value = h
                            val start = android.os.SystemClock.elapsedRealtime(); var prev = start
                            while (true) {
                                val now = android.os.SystemClock.elapsedRealtime()
                                if (now - start >= seconds * 1000) break
                                com.bitchat.android.mosh.CloseRangeSignal.onAccel(now, 9.81 + 2.5 * Math.sin(2 * Math.PI * 2.0 * now / 1000.0))
                                val m = com.bitchat.android.mosh.WalkPath.SPEED_MPS * (now - prev) / 1000.0; prev = now
                                x += m * Math.sin(Math.toRadians(h)); y += m * Math.cos(Math.toRadians(h))
                                read(now, h)
                                kotlinx.coroutines.delay(25)
                            }
                        }
                        val h = legs.last().first
                        val b = (Math.toDegrees(Math.atan2(fx - x, fy - y)) + 360) % 360
                        android.util.Log.i("TestHook", "walk_demo done; true bearing %.0f".format(b))
                        // Then stand still facing the same way for 20 s, signal still coming.
                        val end = android.os.SystemClock.elapsedRealtime() + 20_000
                        while (android.os.SystemClock.elapsedRealtime() < end) {
                            val now = android.os.SystemClock.elapsedRealtime()
                            com.bitchat.android.mosh.CloseRangeSignal.onAccel(now, 9.81)
                            read(now, h); kotlinx.coroutines.delay(25)
                        }
                        unwatch()
                    }
                    ok("walk_demo").put("peer", peer)
                }
            }
            // Field test: which ranging hardware this phone reports (plan revision 6 D). Feature flags only.
            "caps" -> {
                val pm = context.packageManager
                val rtt = com.bitchat.android.wifiaware.RttSupport.evaluate(context)
                ok("caps").put("wifi_aware", pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_WIFI_AWARE))
                    .put("wifi_rtt", pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_WIFI_RTT))
                    .put("rtt_reason", rtt.reason?.name ?: JSONObject.NULL)
                    .put("uwb", pm.hasSystemFeature("android.hardware.uwb"))
                    .put("ble_channel_sounding", pm.hasSystemFeature("android.hardware.bluetooth_le.channel_sounding"))
                    .put("sdk", android.os.Build.VERSION.SDK_INT)
            }
            "close_heading" -> ok("close_heading").put("heading", com.bitchat.android.mosh.CloseRangeSignal.lastHeadingForDemo() ?: JSONObject.NULL)
            // Field test: watch any nearby MoshGrid phone (say the tester's other phone on the real app, not a friend
            // here) so close_trace reports its signal. Held until close_unwatch_all.
            "close_watch" -> {
                val peer = intent.getStringExtra("peer")
                if (peer.isNullOrBlank()) err("close_watch", "peer missing") else {
                    synchronized(fieldWatches) { if (peer !in fieldWatches) fieldWatches[peer] = com.bitchat.android.mosh.CloseRangeSignal.watch(peer) }
                    ok("close_watch").put("watching", fieldWatches.size)
                }
            }
            // Field test away from the computer: a spoken walk recorded on the phone (FieldRecorder).
            "field_record_start" -> ok("field_record_start").put("session", FieldRecorder.start(context,
                if (intent.getStringExtra("script") == "full") FieldScript.FULL else FieldScript.CHECK))
            "field_record_stop" -> { FieldRecorder.stop(); ok("field_record_stop") }
            "field_record_status" -> ok("field_record_status").put("running", FieldRecorder.isRunning())
                .put("step", FieldRecorder.currentStep ?: JSONObject.NULL)
                .put("sessions", org.json.JSONArray(FieldRecorder.dir(context).list()?.sorted() ?: emptyList<String>()))
            "close_unwatch_all" -> { synchronized(fieldWatches) { fieldWatches.values.forEach { it() }; fieldWatches.clear() }; ok("close_unwatch_all") }
            // Field test (two real phones): what close-range Find sees for each watched friend. Stays on the phone.
            "close_trace" -> {
                val out = ok("close_trace")
                com.bitchat.android.mosh.CloseRangeSignal.trace(android.os.SystemClock.elapsedRealtime()).forEach { (peer, m) ->
                    out.put(peer.take(8), JSONObject(m.mapValues { (_, v) -> if (v is List<*>) org.json.JSONArray(v) else v ?: JSONObject.NULL }))
                }
                out
            }
            "light_demo" -> {
                val name = intent.getStringExtra("name") ?: "Priya"
                val peer = com.bitchat.android.mosh.MoshRuntime.friends.friends().firstOrNull { it.displayName == name }?.peerID
                if (peer == null) err("light_demo", "no demo friend $name") else {
                    val st = intent.getStringExtra("state")?.let { v -> com.bitchat.android.mosh.MoshFlash.OutState.entries.firstOrNull { it.name == v } }
                    com.bitchat.android.mosh.MoshFlash.outgoingForDemo(peer, st)
                    ok("light_demo")
                }
            }
            "flash_demo" -> {
                val on = intent.getStringExtra("on") != "false"
                com.bitchat.android.mosh.MoshFlash.showForDemo(if (on) com.bitchat.android.mosh.MoshFlash.Active(
                    "0000000000000000", intent.getStringExtra("name") ?: "Ana", "demo",
                    intent.getStringExtra("color")?.toIntOrNull() ?: com.bitchat.android.mosh.FindFlash.PINK) else null)
                ok("flash_demo")
            }
            // Close-range Find: ask a friend to flash, see the state on both phones, accept, stop.
            "flash_ask" -> {
                val sent = com.bitchat.android.mosh.MoshFlash.ask(context, intent.requiredString("peer"),
                    intent.getStringExtra("color")?.toIntOrNull() ?: com.bitchat.android.mosh.FindFlash.PINK)
                ok("flash_ask").put("sent", sent)
            }
            "flash_state" -> {
                val peer = intent.getStringExtra("peer") ?: ""
                val nm = context.getSystemService(android.app.NotificationManager::class.java)
                val asked = nm?.activeNotifications?.any { it.notification.channelId in setOf(com.bitchat.android.mosh.MoshFlash.CHANNEL_ID, com.bitchat.android.mosh.MoshFlash.CALL_CHANNEL_ID) } == true
                val active = com.bitchat.android.mosh.MoshFlash.active.value
                ok("flash_state").put("asked", asked).put("flashing_here", active != null)
                    .put("out", com.bitchat.android.mosh.MoshFlash.outgoing.value[peer]?.state?.name ?: "")
            }
            "flash_accept" -> ok("flash_accept").put("accepted", com.bitchat.android.mosh.MoshFlash.accept(context, intent.requiredString("peer"), null))
            "flash_stop" -> { com.bitchat.android.mosh.MoshFlash.endMine(); ok("flash_stop") }
            // 1.9 Phase 8 (sc_looking_for): Looking for a friend, its state, and a shorter quiet rule.
            "looking_start" -> ok("looking_start").put("started", com.bitchat.android.mosh.MoshLooking.start(context, intent.requiredString("peer")))
            "looking_stop" -> { com.bitchat.android.mosh.MoshLooking.stop(context, intent.requiredString("peer")); ok("looking_stop") }
            "looking_state" -> {
                val peer = intent.getStringExtra("peer").orEmpty()
                com.bitchat.android.mosh.MoshLooking.check(context)
                val found = com.bitchat.android.mosh.MoshLooking.ringing.value[peer]
                ok("looking_state").put("looking", com.bitchat.android.mosh.MoshLooking.isLooking(peer))
                    .put("count", com.bitchat.android.mosh.MoshLooking.entries.value.size)
                    .put("ringing", found != null).put("route", found?.route?.name ?: "")
                    .put("saved", com.bitchat.android.mosh.MoshRuntime.prefs.lookingFor.size)
            }
            "quiet_ms" -> { com.bitchat.android.mosh.MoshLooking.quietMs = intent.getStringExtra("ms")?.toLongOrNull() ?: com.bitchat.android.mosh.LookingFor.QUIET_MS
                ok("quiet_ms").put("ms", com.bitchat.android.mosh.MoshLooking.quietMs) }
            // 1.7.5 search session: answer a friend's "stay put" ask, and what each side sees.
            "session_answer" -> {
                com.bitchat.android.mosh.MoshFindSession.answerForTest(context, intent.requiredString("peer"), intent.getStringExtra("stay") != "false")
                ok("session_answer")
            }
            "session_state" -> {
                val peer = intent.getStringExtra("peer")
                val m = peer?.let { com.bitchat.android.mosh.MoshFindSession.mine.value[it] }
                ok("session_state").put("being_found", com.bitchat.android.mosh.MoshFindSession.beingFoundUntilForTest() > System.currentTimeMillis())
                    .put("seekers", com.bitchat.android.mosh.MoshFindSession.seekers().size)
                    .put("mine", m?.state ?: -1)
                    // 1.8: their phone said it showed the alert; how many start copies went; still finding them.
                    .put("reached", (m?.reachedAtMs ?: 0L) > 0L)
                    .put("sends", m?.sends ?: 0)
                    .put("finding", peer != null && peer in com.bitchat.android.mosh.MoshFindSession.finding())
                    // 1.8 (W3.4): my search's id (Ring again makes a new one) and their ask waiting here.
                    .put("session", m?.sessionId ?: "")
                    .put("pending_ask", peer?.let { com.bitchat.android.mosh.MoshFindSession.pendingAsk(it) } ?: "")
            }
            // 1.8.1: "Tell <name> I'm coming", where the button isn't on screen (both phones at the same spot).
            "session_start" -> {
                com.bitchat.android.mosh.MoshFindSession.startSeeking(intent.requiredString("peer"))
                ok("session_start")
            }
            // 1.8: the next [count] start copies are dropped before sending (a lost first ask).
            "session_drop_starts" -> {
                com.bitchat.android.mosh.MoshFindSession.dropStartsForTest = intent.getStringExtra("count")?.toIntOrNull() ?: 1
                ok("session_drop_starts")
            }
            // 1.8: Stop on "Finding <name>" (every search, or just [peer]'s).
            "session_stop" -> {
                val peer = intent.getStringExtra("peer")
                (if (peer != null) listOf(peer) else com.bitchat.android.mosh.MoshFindSession.finding())
                    .forEach { com.bitchat.android.mosh.MoshFindSession.stopSeeking(context, it) }
                ok("session_stop")
            }
            "ring_answer" -> {
                com.bitchat.android.mosh.MoshRings.answer(context, intent.getStringExtra("reply")?.toIntOrNull() ?: com.bitchat.android.mosh.Ring.REPLY_ON_MY_WAY)
                ok("ring_answer")
            }
            // Debug only: my real invite link, so a second test phone can open it.
            // Debug only: install cache/update/MoshGrid-<version_code>.apk (copied in by the test) through
            // the app's own updater, to check whether Android asks the person to confirm.
            "self_update" -> {
                val vc = intent.requiredString("version_code").toInt()
                val sha = intent.requiredString("sha256")
                com.bitchat.android.mosh.MoshUpdater.install(context.applicationContext,
                    com.bitchat.android.mosh.AvailableUpdate(vc, "test", "", sha))
                ok("self_update").put("state", com.bitchat.android.mosh.MoshUpdater.state.value.toString())
            }
            // 1.8.1: show the update banner and page in [state] (idle, available, downloading, ready, installing, confirm, failed).
            "update_show" -> {
                val u = com.bitchat.android.mosh.AvailableUpdate(99999, "9.9.9", "http://127.0.0.1:9/none.apk", "00",
                    listOf("Notifications page", "Menus with icons"))
                com.bitchat.android.mosh.MoshUpdater.showForTest(when (intent.requiredString("state")) {
                    "available" -> com.bitchat.android.mosh.MoshUpdater.State.Available(u)
                    "downloading" -> com.bitchat.android.mosh.MoshUpdater.State.Downloading(u, 42)
                    "ready" -> com.bitchat.android.mosh.MoshUpdater.State.Ready(u)
                    "installing" -> com.bitchat.android.mosh.MoshUpdater.State.Installing(u)
                    "confirm" -> com.bitchat.android.mosh.MoshUpdater.State.NeedsConfirm(u)
                    "failed" -> com.bitchat.android.mosh.MoshUpdater.State.Failed(u, "The download was damaged. Try again.")
                    else -> com.bitchat.android.mosh.MoshUpdater.State.Idle
                })
                ok("update_show").put("state", com.bitchat.android.mosh.MoshUpdater.state.value.toString())
            }
            "mosh_link" -> {
                com.bitchat.android.mosh.MoshRuntime.init(context)
                val link = com.bitchat.android.mosh.MoshInvites.myLink(context)
                if (link == null) err("mosh_link", "keys not ready") else ok("mosh_link").put("link", link.url())
            }
            // Debug only (1.9): the MoshPrefs keys 1.9 adds, for the wipe check.
            "mosh_prefs" -> {
                com.bitchat.android.mosh.MoshRuntime.init(context)
                val p = com.bitchat.android.mosh.MoshRuntime.prefs
                // 1.9 (5.2): share_until=six sets "Until 06:00", for sc_wipe.
                if (intent.getStringExtra("share_until") == "six") com.bitchat.android.mosh.ShareUntil.untilSix(p, System.currentTimeMillis())
                ok("mosh_prefs").put("meet_audience", p.meetAudience?.size ?: -1)
                    .put("auto_gig_day", p.autoGigDay).put("auto_gig_used_ms", p.autoGigUsedMs)
                    .put("share_until_ms", p.shareUntilMs)
                    .put("nearby_watch", p.nearbyWatch.size)
                    .put("looking_for", p.lookingFor.size)
            }
            "mosh_me" -> {
                val lat0 = 0.5; val lon0 = 0.25  // synthetic test point
                val n = intent.getStringExtra("n")?.toDoubleOrNull() ?: 0.0
                val e = intent.getStringExtra("e")?.toDoubleOrNull() ?: 0.0
                // "ago": minutes old (1.9 board MeetWait: Meet me here with a fix that is too old).
                val ago = intent.getStringExtra("ago")?.toLongOrNull() ?: 0L
                com.bitchat.android.mosh.MoshRuntime.updateMyLocation(com.bitchat.android.mosh.LocationUpdate(
                    lat0 + n / 111_320.0, lon0 + e / (111_320.0 * Math.cos(Math.toRadians(lat0))), 4f, System.currentTimeMillis() - ago * 60_000L, 80))
                ok("mosh_me")
            }
            "improve_endpoint" -> {
                com.bitchat.android.mosh.MoshImprove.endpoint = intent.getStringExtra("url") ?: com.bitchat.android.mosh.MoshImprove.ENDPOINT
                ok("improve_endpoint").put("url", com.bitchat.android.mosh.MoshImprove.endpoint)
            }
            "improve_send_now" -> {
                com.bitchat.android.mosh.MoshRuntime.init(context)
                val prefs = com.bitchat.android.mosh.MoshRuntime.prefs
                if (prefs.improveSendAtMs != 0L) prefs.improveSendAtMs = 1L
                Thread { com.bitchat.android.mosh.MoshImprove.tick(context) }.start()
                ok("improve_send_now")
            }
            "improve_legacy" -> {  // a phone that said yes in 1.7.5 (keep only, never asked about sending)
                com.bitchat.android.mosh.MoshRuntime.init(context)
                val prefs = com.bitchat.android.mosh.MoshRuntime.prefs
                prefs.improveOptIn = true; prefs.improveSend = false; prefs.improveSendAsked = false
                prefs.improveUnsent = emptyList(); prefs.improveSendAtMs = 0L
                ok("improve_legacy")
            }
            "improve_state" -> {
                com.bitchat.android.mosh.MoshRuntime.init(context)
                val prefs = com.bitchat.android.mosh.MoshRuntime.prefs
                ok("improve_state").put("opt_in", prefs.improveOptIn).put("send", prefs.improveSend)
                    .put("asked", prefs.improveSendAsked).put("kept", prefs.findResultLines.size)
                    .put("unsent", prefs.improveUnsent.size).put("send_at", prefs.improveSendAtMs)
            }
            "test_relay" -> testRelay(context, intent.getStringExtra("url").orEmpty())
            "net" -> net(context)
            // Debug only (1.8 E2E): "At a gig" state and the Bluetooth schedule it sets.
            "power" -> {
                val pm = com.bitchat.android.mesh.PowerManager.getInstance(context.applicationContext)
                // 1.9 (2.8): At a gig is automatic. "gig=off" ends its 10-minute tail now (the release test can't wait).
                // "meetup=hide": Hide for me on the meet-up an earlier scenario left (12 h), which keeps a gig reason.
                if (intent.getStringExtra("meetup") == "hide") runCatching { com.bitchat.android.mosh.MoshRuntime.store.hideMeeting() }
                if (intent.getStringExtra("gig") == "off") com.bitchat.android.mosh.AutoGigRunner.endTailForTest(context)
                else com.bitchat.android.mosh.AutoGigRunner.tick(context)
                val profile = pm.profile.value
                val (why, gig) = com.bitchat.android.mosh.AutoGigRunner.debugState()
                ok("power").put("at_a_gig", pm.atAGig.value)
                    .put("gig_find", why?.findOnScreen == true).put("gig_my_help", why?.myHelp == true)
                    .put("gig_friend_help", why?.friendHelpNear == true).put("gig_meetup", why?.meetupNear == true)
                    .put("gig_used_ms", gig?.usedMs ?: 0L)
                    .put("continuous_scan", profile.ble.continuousScan)
                    .put("announce_ms", profile.meshAnnouncementIntervalMs)
                    .put("background", profile.isBackground)
                    .also { val (on, left, starts) = pm.wakeState()
                        it.put("wake_on", on).put("wake_left_ms", left).put("wake_starts", starts) }
            }
            // Debug only (1.8, plan W6.2): Wi-Fi distance has no switch and is off; the two-phone RTT test turns it
            // on here (in memory, until the app restarts). Extra "on": true/false; omitted, only reports.
            "ranging" -> {
                val aware = com.bitchat.android.wifiaware.WifiAwareController
                if (intent.hasExtra("on")) aware.setRangingEnabled(intent.getBooleanExtra("on", false) || intent.getStringExtra("on") == "true")
                ok("ranging").put("on", aware.rangingEnabled)
            }
            "verification_set" -> verificationSet(
                context,
                intent.requiredString("peer"),
                intent.getBooleanExtra("enabled", true)
            )
            "verification_status" -> verificationStatus(context, intent.requiredString("peer"))
            "file_send" -> fileSend(context, intent)
            "file_recv" -> fileRecv(context, intent)
            "file_cancel" -> fileCancel(context, intent.requiredString("transfer_id"))
            "ptt_send" -> pttSend(context, intent)
            "ptt_recv" -> pttRecv(context, intent)
            "raw_send" -> rawSend(context, intent)
            "ble" -> setBle(intent.getBooleanExtra("enabled", true))
            "inject_peers" -> injectPeers(intent.getStringExtra("peers"))
            "state" -> state(context)
            "clear_results" -> clearResults(context)
            else -> err(cmd, "unknown command: $cmd")
        }
        return result.put("cmd", cmd)
    }

    // MARK: - Lifecycle

    private fun start(context: Context): JSONObject {
        MeshForegroundService.start(context)
        val mesh = mesh(context)
        mesh.startServices()
        return ok("start").put("peer_id", mesh.myPeerID)
    }

    private fun stop(context: Context): JSONObject {
        try {
            MeshServiceHolder.unifiedMeshService?.stopServices()
        } catch (e: Exception) {
            Log.w(TAG, "stopServices failed: ${e.message}")
        }
        MeshForegroundService.stop(context)
        return ok("stop")
    }

    // MARK: - Identity

    private fun whoami(context: Context): JSONObject {
        val mesh = mesh(context)
        return ok("whoami")
            .put("peer_id", mesh.myPeerID)
            .put("identity_fingerprint", mesh.getIdentityFingerprint())
            .put("noise_public_key", mesh.getStaticNoisePublicKey()?.toHex())
            .put("nickname", AppStateStore.nickname.value)
    }

    private fun setNickname(context: Context, name: String): JSONObject {
        DataManager(context).saveNickname(name)
        AppStateStore.setNickname(name)
        mesh(context).sendBroadcastAnnounce()
        return ok("set_nickname").put("nickname", name)
    }

    // MARK: - Discovery / connection

    private suspend fun scan(context: Context, intent: Intent): JSONObject {
        val timeoutMs = intent.getLongExtra("timeout_ms", DEFAULT_SCAN_TIMEOUT_MS)
        val minPeers = intent.getIntExtra("min_peers", 1)
        val mesh = mesh(context)
        val found = withTimeoutOrNull(timeoutMs) {
            AppStateStore.peers.first { it.size >= minPeers }
        }
        val peerIds = found ?: AppStateStore.peers.value
        return ok("scan")
            .put("reached_min_peers", found != null)
            .put("peers", peerInfosJson(mesh, peerIds))
    }

    private fun peers(context: Context): JSONObject {
        val mesh = mesh(context)
        return ok("peers").put("peers", peerInfosJson(mesh, AppStateStore.peers.value))
    }

    /**
     * Debug-only state injection for testing peer-list consumers such as notifications.
     * A blank or missing comma-separated value restores the empty state.
     */
    private fun injectPeers(commaSeparatedPeers: String?): JSONObject {
        val peers = commaSeparatedPeers
            .orEmpty()
            .split(',')
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()
        AppStateStore.setPeers(peers)
        return ok("inject_peers").put("peers", JSONArray(peers))
    }

    private suspend fun connect(peerID: String, intent: Intent): JSONObject {
        val timeoutMs = intent.getLongExtra("timeout_ms", DEFAULT_CONNECT_TIMEOUT_MS)
        val ble = MeshServiceHolder.meshService ?: return err("connect", "BLE service not running")
        val address = ble.getDeviceAddressForPeer(peerID)
            ?: return err("connect", "no device address known for peer $peerID (scan first)")
        val accepted = ble.connectionManager.connectToAddress(address)
        if (!accepted) return err("connect", "connectToAddress($address) rejected")
        val direct = withTimeoutOrNull(timeoutMs) {
            AppStateStore.directPeers.first { it.contains(peerID) }
        }
        return ok("connect")
            .put("peer", peerID)
            .put("address", address)
            .put("direct", direct != null)
    }

    // MARK: - Noise

    private suspend fun handshake(context: Context, peerID: String, intent: Intent): JSONObject {
        val timeoutMs = intent.getLongExtra("timeout_ms", DEFAULT_HANDSHAKE_TIMEOUT_MS)
        val mesh = mesh(context)
        val deadline = System.currentTimeMillis() + timeoutMs
        if (!mesh.hasEstablishedSession(peerID)) {
            mesh.initiateNoiseHandshake(peerID)
        }
        var lastState: NoiseSession.NoiseSessionState = NoiseSession.NoiseSessionState.Uninitialized
        while (System.currentTimeMillis() < deadline) {
            lastState = mesh.getSessionState(peerID)
            when (lastState) {
                is NoiseSession.NoiseSessionState.Established -> {
                    return ok("handshake")
                        .put("peer", peerID)
                        .put("state", lastState.toString())
                        .put("fingerprint", mesh.getPeerFingerprint(peerID))
                }
                is NoiseSession.NoiseSessionState.Failed -> {
                    return err("handshake", "session failed: $lastState").put("peer", peerID)
                }
                else -> delay(100)
            }
        }
        return err("handshake", "timeout after ${timeoutMs}ms (last state: $lastState)").put("peer", peerID)
    }

    private fun session(context: Context, peerID: String): JSONObject {
        val mesh = mesh(context)
        return ok("session")
            .put("peer", peerID)
            .put("state", mesh.getSessionState(peerID).toString())
            .put("established", mesh.hasEstablishedSession(peerID))
            .put("fingerprint", mesh.getPeerFingerprint(peerID))
    }

    // MARK: - Messaging

    private fun announce(context: Context): JSONObject {
        mesh(context).sendBroadcastAnnounce()
        return ok("announce")
    }

    private fun broadcastMsg(context: Context, content: String, channel: String?): JSONObject {
        mesh(context).sendMessage(content, emptyList(), channel)
        return ok("broadcast_msg").put("content", content).put("channel", channel)
    }

    private fun dmSend(context: Context, peerID: String, content: String, msgID: String?): JSONObject {
        val mesh = mesh(context)
        val nickname = mesh.getPeerNicknames()[peerID] ?: peerID
        val id = msgID ?: "testhook-${System.currentTimeMillis()}"
        mesh.sendPrivateMessage(content, peerID, nickname, id)
        return ok("dm_send").put("peer", peerID).put("msg_id", id)
    }

    private suspend fun dmRecv(context: Context, intent: Intent): JSONObject {
        val timeoutMs = intent.getLongExtra("timeout_ms", DEFAULT_RECV_TIMEOUT_MS)
        val fromPeer = intent.getStringExtra("peer")
        val contains = intent.getStringExtra("contains")
        val mesh = mesh(context)
        val matcher = ArrivedMessageMatcher(AppStateStore.privateMessages.value.values.flatten()) { msg ->
            msg.senderPeerID != mesh.myPeerID &&
                (fromPeer == null || msg.senderPeerID == fromPeer) &&
                (contains == null || msg.content.contains(contains))
        }
        val msg = withTimeoutOrNull(timeoutMs) {
            AppStateStore.privateMessages
                .mapNotNull { conversations -> matcher.firstArrived(conversations.values.flatten()) }
                .first()
        } ?: return err("dm_recv", "timeout after ${timeoutMs}ms")
        return ok("dm_recv")
            .put("from", msg.senderPeerID)
            .put("sender", msg.sender)
            .put("content", msg.content)
            .put("msg_id", msg.id)
    }

    private suspend fun msgRecv(context: Context, intent: Intent): JSONObject {
        val timeoutMs = intent.getLongExtra("timeout_ms", DEFAULT_RECV_TIMEOUT_MS)
        val contains = intent.getStringExtra("contains")
        val channel = intent.getStringExtra("channel")
        val mesh = mesh(context)
        val accepts: (com.bitchat.android.model.BitchatMessage) -> Boolean = { msg ->
            msg.senderPeerID != mesh.myPeerID &&
                (contains == null || msg.content.contains(contains)) &&
                (channel == null || msg.channel == channel)
        }
        val found = withTimeoutOrNull(timeoutMs) {
            if (channel != null) {
                val matcher = ArrivedMessageMatcher(AppStateStore.channelMessages.value.values.flatten(), accepts)
                AppStateStore.channelMessages.mapNotNull { m -> matcher.firstArrived(m.values.flatten()) }.first()
            } else {
                val matcher = ArrivedMessageMatcher(AppStateStore.publicMessages.value, accepts)
                AppStateStore.publicMessages.mapNotNull(matcher::firstArrived).first()
            }
        } ?: return err("msg_recv", "timeout after ${timeoutMs}ms")
        return ok("msg_recv")
            .put("from", found.senderPeerID)
            .put("sender", found.sender)
            .put("content", found.content)
            .put("channel", found.channel)
            .put("msg_id", found.id)
    }

    // MARK: - Favorite and verification state

    private fun favoriteSet(context: Context, peerID: String, enabled: Boolean): JSONObject {
        val mesh = mesh(context)
        val peerInfo = mesh.getPeerInfo(peerID)
            ?: return err("favorite_set", "peer is not known")
        val noisePublicKey = peerInfo.noisePublicKey
            ?: return err("favorite_set", "peer Noise key is unavailable")
        FavoritesPersistenceService.initialize(context)
        FavoritesPersistenceService.shared.updateFavoriteStatus(
            noisePublicKey = noisePublicKey,
            nickname = peerInfo.nickname,
            isFavorite = enabled
        )
        mesh.sendFavoriteNotification(peerID, enabled)
        return favoriteStatus(context, peerID)
    }

    // MARK: - MoshGrid (debug only). Synthetic coordinates only.

    private fun moshBefriend(context: Context, peerID: String, name: String, exchangeKey: Boolean = false): JSONObject {
        val mesh = mesh(context)
        val key = mesh.getPeerInfo(peerID)?.noisePublicKey ?: return err("mosh_befriend", "peer Noise key is unavailable")
        FavoritesPersistenceService.initialize(context)
        FavoritesPersistenceService.shared.updateFavoriteStatus(key, name, true)
        FavoritesPersistenceService.shared.updatePeerFavoritedUs(key, true)
        val identity = com.bitchat.android.identity.SecureIdentityStateManager(context)
        identity.setVerifiedFingerprint(identity.generateFingerprint(key), true)
        com.bitchat.android.mosh.MoshRuntime.init(context)
        // Like the QR flow: their earlier "added you" request is answered now.
        com.bitchat.android.mosh.MoshInvites.dropAnswered(context)
        // Like the QR flow: tell the friend we favourited them, which carries our Nostr key.
        if (exchangeKey) com.bitchat.android.services.MessageRouter.tryGetInstance()?.sendFavoriteNotification(peerID, true)
        return ok("mosh_befriend").put("peer", peerID)
            .put("is_friend", com.bitchat.android.mosh.MoshRuntime.friends.isFriend(peerID))
    }

    /**
     * Debug only: synthetic friends with synthetic positions around a public venue point, for
     * screenshots and UI checks without a second phone. Keys are random; names are made up.
     */
    private fun moshDemo(context: Context, lat: Double, lon: Double, help: Boolean, meeting: String? = null, count: Int = 0,
                         meetingBy: String? = null): JSONObject {
        FavoritesPersistenceService.initialize(context)
        val identity = com.bitchat.android.identity.SecureIdentityStateManager(context)
        com.bitchat.android.mosh.MoshRuntime.init(context)
        val now = System.currentTimeMillis()
        val made = org.json.JSONArray()
        // name, metres north, metres east, minutes since the position, they scanned us back
        // Ben stands next to me (2 m); Sam is about 310 m away, as on the design boards. [count]: more made-up
        // friends until there are that many, so Chats grows past 10 rows (search shows from 11).
        val base = listOf(Triple("Priya", 60.0 to 25.0, 1 to true), Triple("Jo", -110.0 to 70.0, 3 to true),
            Triple("Sam", 220.0 to -220.0, 14 to true), Triple("Kai", 0.0 to 0.0, 0 to false), Triple("Ben", 2.0 to 0.0, 0 to true))
        val extra = demoExtraNames.take((count - base.size).coerceAtLeast(0)).mapIndexed { i, n ->
            Triple(n, (150.0 + 40 * i) to (-90.0 + 30 * i), (5 + i) to true)
        }
        (base + extra).forEach { (name, off, meta) ->
            // Run again (e.g. to add an Alert): reuse the demo friend of that name, don't make a second one.
            val existing = com.bitchat.android.mosh.MoshRuntime.friends.friends().firstOrNull { it.displayName == name }?.peerID
            // The release test's phone B is a real friend called Ben: never move a real friend.
            if (name == "Ben" && existing != null && existing !in demoBen) return@forEach
            val peer = existing ?: run {
                val key = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
                FavoritesPersistenceService.shared.updateFavoriteStatus(key, name, true)
                FavoritesPersistenceService.shared.updatePeerFavoritedUs(key, meta.second)
                identity.setVerifiedFingerprint(identity.generateFingerprint(key), true)
                com.bitchat.android.noise.NoisePeerIdentity.derivePeerID(key)
            } ?: return@forEach
            if (meta.second) {
                val dLat = off.first / 111_320.0
                val dLon = off.second / (111_320.0 * Math.cos(Math.toRadians(lat)))
                com.bitchat.android.mosh.MoshRuntime.store.apply(peer,
                    com.bitchat.android.mosh.LocationUpdate(lat + dLat, lon + dLon, 6f, now - meta.first * 60_000L, 70))
            }
            if (name == "Ben") demoBen += peer
            made.put(JSONObject().put("name", name).put("peer", peer))
            // Kai keeps initials, to show the fallback.
            demoPhotoColors[name]?.let { (top, bottom) ->
                com.bitchat.android.mosh.ProfilePhotos.onReceived(peer, com.bitchat.android.mosh.ProfilePhoto(now, demoPhoto(top, bottom)))
            }
            if (help && name == "Priya") {
                val dLat = off.first / 111_320.0
                val dLon = off.second / (111_320.0 * Math.cos(Math.toRadians(lat)))
                com.bitchat.android.mosh.MoshRuntime.store.apply(peer,
                    com.bitchat.android.mosh.HelpAlert("demo-help", lat + dLat, lon + dLon, 6f, "Red cap, near the sound desk", now))
            }
        }
        com.bitchat.android.mosh.MoshRuntime.updateMyLocation(com.bitchat.android.mosh.LocationUpdate(lat, lon, 5f, now, 80))
        // A meeting point 90 m north-west, for screenshots of Find. [meetingBy]: a demo friend set it (board FindSpot).
        val spot = com.bitchat.android.mosh.MeetingPoint(
            "demo-meet", lat + 64.0 / 111_320.0, lon - 64.0 / (111_320.0 * Math.cos(Math.toRadians(lat))), meeting ?: "", now, "me", cleared = false)
        val by = meetingBy?.let { n -> com.bitchat.android.mosh.MoshRuntime.friends.friends().firstOrNull { it.displayName == n }?.peerID }
        if (meeting != null && by != null) com.bitchat.android.mosh.MoshRuntime.store.apply(by, spot.copy(pointId = "demo-meet-by", setAtMs = maxOf(now, (com.bitchat.android.mosh.MoshRuntime.store.latestMeeting?.setAtMs ?: 0L) + 1)))
        else if (meeting != null) com.bitchat.android.mosh.MoshRuntime.setMeetingPoint(spot)
        demoGroup(now)
        com.bitchat.android.mosh.ProfilePhotos.setMine(demoPhoto(0xFFB39DDB.toInt(), 0xFF4527A0.toInt()))
        return ok("mosh_demo").put("friends", made)
    }

    /** Demo Bens made in this process (a real friend may also be called Ben). */
    private val demoBen = mutableSetOf<String>()

    private val demoExtraNames = listOf("Alex", "Leo", "Mira", "Tess", "Omar", "Lina", "Dev", "Noor", "Ravi", "Zoe", "Ivo", "Rosa", "Finn", "Maya", "Eli")

    private val demoPhotoColors = mapOf(
        "Priya" to (0xFFFFCC80.toInt() to 0xFFE65100.toInt()),
        "Jo" to (0xFF80DEEA.toInt() to 0xFF00838F.toInt()),
        "Sam" to (0xFFC5E1A5.toInt() to 0xFF558B2F.toInt()),
    )

    /** A drawn head-and-shoulders figure on a gradient: clearly not a photo of anyone. */
    private fun demoPhoto(top: Int, bottom: Int): ByteArray {
        val side = com.bitchat.android.mosh.ProfilePhotos.SIDE_PX
        val bmp = android.graphics.Bitmap.createBitmap(side, side, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val bg = android.graphics.Paint().apply {
            shader = android.graphics.LinearGradient(0f, 0f, side.toFloat(), side.toFloat(), top, bottom, android.graphics.Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, side.toFloat(), side.toFloat(), bg)
        val fg = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6FFFFFF.toInt() }
        c.drawCircle(side / 2f, side * 0.40f, side * 0.19f, fg)
        c.drawOval(side * 0.18f, side * 0.66f, side * 0.82f, side * 1.20f, fg)
        return com.bitchat.android.mosh.ProfilePhotos.compress(bmp)!!
    }

    /** A synthetic group made by me with Priya, Jo and Sam: chat from them, and one message of mine with mixed receipts. */
    private fun demoGroup(now: Long) {
        val g = com.bitchat.android.mosh.MoshGroups
        val me = g.myKeyHex() ?: return
        val people = com.bitchat.android.mosh.MoshRuntime.friends.friends().filter { it.status == com.bitchat.android.mosh.FriendStatus.FRIEND }
        if (people.size < 3) return
        val members = people.map { g.memberFromFriend(it) }
        val (priya, jo, sam) = Triple(members.first { it.name == "Priya" }, members.first { it.name == "Jo" }, members.first { it.name == "Sam" })
        val id = "demo-group"
        g.store.delete(id)
        g.store.create(id, "Camp crew", com.bitchat.android.mosh.GroupMember(me, "", "Ana"), listOf(priya, jo, sam), now - 3_600_000)
        fun from(m: com.bitchat.android.mosh.GroupMember, mid: String, text: String, minsAgo: Long) =
            g.store.applyMessage(m.noiseKeyHex, com.bitchat.android.mosh.GroupMessage(id, mid, 0, text, now - minsAgo * 60_000), now - minsAgo * 60_000)
        from(priya, "d1", "Reached the gate, queue is long", 40)
        from(jo, "d2", "Main stage at 8?", 22)
        g.store.addOutgoing(id, "d3", 0, "Yes. Meet at the big tree by the bar first", now - 20 * 60_000)
        g.store.markSent(id, "d3", sam.noiseKeyHex, now - 19 * 60_000, overInternet = true)
        g.store.applyReceipt(priya.noiseKeyHex, com.bitchat.android.mosh.GroupReceipt(id, "d3", true, now - 18 * 60_000))
        g.store.applyReceipt(jo.noiseKeyHex, com.bitchat.android.mosh.GroupReceipt(id, "d3", false, now - 17 * 60_000))
        from(sam, "d4", "Battery low, coming in 10", 2)
    }

    private var extraLat: Double? = null
    private var extraLon: Double? = null
    private var extraBattery: Int? = null

    private fun moshSend(context: Context, peerID: String, kind: String, token: String): JSONObject {
        com.bitchat.android.mosh.MoshRuntime.init(context)
        val now = System.currentTimeMillis()
        val payload: com.bitchat.android.mosh.MoshPayload = when (kind) {
            // Optional lat/lon (website screenshots at the demo venue point); synthetic 0.5,0.25 otherwise.
            "location" -> com.bitchat.android.mosh.LocationUpdate(extraLat ?: 0.5, extraLon ?: 0.25, 5f, now, extraBattery ?: 50)
            "meeting" -> com.bitchat.android.mosh.MeetingPoint("mp-$token", 0.5, 0.25, "test $token", now, "lab", false)
            "help" -> com.bitchat.android.mosh.HelpAlert("h-$token", 0.5, 0.25, 5f, "test $token", now)
            "help_cancel" -> com.bitchat.android.mosh.HelpCancel("h-$token", now)
            else -> return err("mosh_send", "unknown kind $kind")
        }
        val route = com.bitchat.android.mosh.MoshRuntime.sender.send(payload, peerID)
        return ok("mosh_send").put("route", route.name)
    }

    private fun moshState(context: Context, peerID: String): JSONObject {
        com.bitchat.android.mosh.MoshRuntime.init(context)
        val store = com.bitchat.android.mosh.MoshRuntime.store
        return ok("mosh_state")
            .put("is_friend", com.bitchat.android.mosh.MoshRuntime.friends.isFriend(peerID))
            .put("has_location", store.locations.value.containsKey(peerID))
            .put("meeting_label", store.meetingPoint.value?.label ?: JSONObject.NULL)
            .put("help_active", store.activeHelp.value[peerID]?.alertId ?: JSONObject.NULL)
            .put("help_raised_at", store.activeHelp.value[peerID]?.raisedAtMs ?: JSONObject.NULL)
            .put("location_at", store.locations.value[peerID]?.takenAtMs ?: JSONObject.NULL)
            .put("sharing", com.bitchat.android.mosh.MoshRuntime.prefs.shareLocation)
            .put("internet", com.bitchat.android.mosh.MoshRuntime.prefs.internet)
            .put("groups", JSONArray().also { arr ->
                val me = com.bitchat.android.mosh.MoshGroups.myKeyHex()
                com.bitchat.android.mosh.MoshGroups.store.groups.value.forEach { g ->
                    arr.put(JSONObject().put("name", g.roster.name).put("members", g.roster.members.size).put("closed", g.closed)
                        .put("messages", JSONArray().also { ms -> g.messages.forEach { m ->
                            ms.put(JSONObject().put("text", m.text).put("mine", m.fromKeyHex == me)
                                .put("states", JSONArray(m.status.values.map { it.state.name }.distinct())))
                        } }))
                }
            })
    }

    /** Point Nostr at a local test relay (applies on next app start). Blank clears it. */
    private fun testRelay(context: Context, url: String): JSONObject {
        context.getSharedPreferences(TestRelayProvider.PREFS, Context.MODE_PRIVATE).edit()
            .putString(TestRelayProvider.KEY_URL, url).commit()
        return ok("test_relay").put("url", url)
    }

    /** Internet path state: relay connections and what the sender believes. */
    private fun net(context: Context): JSONObject {
        val nostr = com.bitchat.android.nostr.NostrRelayManager.getInstance(context)
        val relays = JSONArray()
        nostr.relays.value.forEach { relays.put(JSONObject().put("url", it.url).put("connected", it.isConnected)) }
        return ok("net").put("online", nostr.isConnected.value).put("relays", relays)
    }

    /** Raise or cancel Help through the real repeater (the path the Help button uses). */
    private fun moshHelp(context: Context, action: String): JSONObject {
        com.bitchat.android.mosh.MoshRuntime.init(context)
        val help = com.bitchat.android.mosh.MoshRuntime.help
        when (action) {
            "raise" -> help.raise("lab")
            // Screenshot hook (board HelpHour): as if my Help had been on for an hour.
            "hour" -> com.bitchat.android.mosh.HelpRepeater::class.java.getDeclaredField("onForMs").apply { isAccessible = true }
                .setLong(help, com.bitchat.android.mosh.HelpRepeater.STILL_NEED_AFTER_MS)
            "cancel" -> help.cancel()
            "status" -> Unit
            else -> return err("mosh_help", "unknown action $action")
        }
        val routes = JSONObject()
        help.lastRoutes.forEach { (peer, route) -> routes.put(peer, route.name) }
        return ok("mosh_help").put("alert_id", help.activeAlertId ?: JSONObject.NULL).put("routes", routes)
    }

    private fun favoriteStatus(context: Context, peerID: String): JSONObject {
        val mesh = mesh(context)
        FavoritesPersistenceService.initialize(context)
        val relationship = FavoritesPersistenceService.shared.getFavoriteStatus(peerID)
            ?: mesh.getPeerInfo(peerID)?.noisePublicKey?.let {
                FavoritesPersistenceService.shared.getFavoriteStatus(it)
            }
        val isFavorite = relationship?.isFavorite == true
        val theyFavoritedUs = relationship?.theyFavoritedUs == true
        return ok("favorite_status")
            .put("peer", peerID)
            .put("is_favorite", isFavorite)
            .put("they_favorited_us", theyFavoritedUs)
            .put("is_mutual", isFavorite && theyFavoritedUs)
            .put(
                "star_state",
                when {
                    isFavorite -> "filled"
                    theyFavoritedUs -> "outlined_orange"
                    else -> "outlined"
                }
            )
    }

    private fun verificationSet(context: Context, peerID: String, enabled: Boolean): JSONObject {
        val mesh = mesh(context)
        val fingerprint = mesh.getPeerFingerprint(peerID)
            ?: return err("verification_set", "peer fingerprint is unavailable")
        SecureIdentityStateManager(context).setVerifiedFingerprint(fingerprint, enabled)
        return verificationStatus(context, peerID)
    }

    private fun verificationStatus(context: Context, peerID: String): JSONObject {
        val fingerprint = mesh(context).getPeerFingerprint(peerID)
        val verified = fingerprint != null &&
            SecureIdentityStateManager(context).getVerifiedFingerprints().any {
                it.equals(fingerprint, ignoreCase = true)
            }
        return ok("verification_status")
            .put("peer", peerID)
            .put("fingerprint", fingerprint ?: JSONObject.NULL)
            .put("verified", verified)
    }

    // MARK: - File transfer

    private suspend fun fileSend(context: Context, intent: Intent): JSONObject {
        val path = intent.requiredString("path")
        val peerID = intent.getStringExtra("peer")
        val timeoutMs = intent.getLongExtra("timeout_ms", DEFAULT_FILE_TIMEOUT_MS)
        val mesh = mesh(context)

        val file = File(path)
        if (!file.isFile) return err("file_send", "file not found: $path")
        val content = withContext(Dispatchers.IO) { file.readBytes() }
        if (content.size.toLong() > AppConstants.Media.MAX_FILE_SIZE_BYTES) {
            return err("file_send", "file too large: ${content.size} > ${AppConstants.Media.MAX_FILE_SIZE_BYTES}")
        }
        val packet = BitchatFilePacket(
            fileName = file.name,
            fileSize = content.size.toLong(),
            mimeType = intent.getStringExtra("mime") ?: FileUtils.getMimeTypeFromExtension(file.name),
            content = content
        )
        val encoded = packet.encode() ?: return err("file_send", "failed to TLV-encode packet")
        val transferId = sha256Hex(encoded)
        val recipient = peerID?.let {
            PrivateMediaRecipientResolver.resolve(it, mesh)
                ?: return err("file_send", "no active mesh route for private conversation: $it")
        }

        return coroutineScope {
            // Subscribe on a background dispatcher before sending so synchronous
            // failure events are not missed (SharedFlow has replay=0).
            val completion = async(Dispatchers.Default) {
                TransferProgressManager.events.first { it.transferId == transferId && it.completed }
            }
            delay(50)
            val sendError = dispatchFileSend(
                context,
                intent,
                mesh,
                recipient?.meshPeerID,
                packet,
                transferId
            )
            if (sendError != null) {
                completion.cancel()
                return@coroutineScope sendError.put("cmd", "file_send")
            }
            val event = withTimeoutOrNull(timeoutMs) { completion.await() }
                ?: return@coroutineScope err("file_send", "timeout waiting for transfer completion ($transferId)")
            if (event.failed) {
                return@coroutineScope err("file_send", "transfer rejected/failed before send ($transferId)")
                    .put("transfer_id", transferId)
            }
            ok("file_send")
                .put("transfer_id", transferId)
                .put("sent", event.sent)
                .put("total", event.total)
                .put("bytes", content.size)
                .put("peer", recipient?.meshPeerID)
                .put("conversation", peerID)
        }
    }

    private suspend fun dispatchFileSend(
        context: Context,
        intent: Intent,
        mesh: MeshService,
        peerID: String?,
        packet: BitchatFilePacket,
        transferId: String
    ): JSONObject? {
        if (peerID == null) {
            mesh.sendFileBroadcast(packet)
            return null
        }
        if (!mesh.hasEstablishedSession(peerID)) {
            val hs = handshake(context, peerID, intent)
            if (hs.optString("status") != "ok") return hs
        }
        // Peer state (capabilities/identity) can lag session establishment;
        // retry transient preparation states before giving up.
        val prepDeadline = System.currentTimeMillis() + 30_000
        while (true) {
            when (val prep = mesh.prepareFilePrivate(peerID, packet, transferId, allowLegacyFallback = false)) {
                is PrivateMediaPreparation.Ready -> {
                    return if (prep.transfer.commit()) null else err("file_send", "private transfer commit failed")
                }
                PrivateMediaPreparation.AwaitingPeerState,
                PrivateMediaPreparation.NeedsHandshake -> {
                    if (System.currentTimeMillis() >= prepDeadline) {
                        return err("file_send", "private media preparation stuck at: $prep")
                    }
                    if (prep == PrivateMediaPreparation.NeedsHandshake) {
                        mesh.initiateNoiseHandshake(peerID)
                    }
                    delay(500)
                }
                else -> return err("file_send", "private media preparation: $prep")
            }
        }
    }

    private suspend fun fileRecv(context: Context, intent: Intent): JSONObject {
        val timeoutMs = intent.getLongExtra("timeout_ms", DEFAULT_FILE_TIMEOUT_MS)
        val nameContains = intent.getStringExtra("name_contains")
        val startTime = System.currentTimeMillis()
        val dirs = listOf(
            File(context.cacheDir, "files/incoming"),
            File(context.cacheDir, "images/incoming")
        )
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val candidate = dirs
                .flatMap { it.listFiles()?.toList() ?: emptyList() }
                .filter { it.lastModified() >= startTime - 5_000 }
                .filter { nameContains == null || it.name.contains(nameContains) }
                .maxByOrNull { it.lastModified() }
            if (candidate != null) {
                val size1 = candidate.length()
                delay(500)
                if (candidate.length() == size1 && size1 > 0) {
                    return ok("file_recv")
                        .put("path", candidate.absolutePath)
                        .put("name", candidate.name)
                        .put("bytes", size1)
                        .put("sha256", withContext(Dispatchers.IO) { sha256Hex(candidate.readBytes()) })
                }
            }
            delay(250)
        }
        return err("file_recv", "timeout after ${timeoutMs}ms")
    }

    private fun fileCancel(context: Context, transferId: String): JSONObject {
        val cancelled = mesh(context).cancelFileTransfer(transferId)
        return ok("file_cancel").put("transfer_id", transferId).put("cancelled", cancelled)
    }

    // MARK: - Live push-to-talk

    private suspend fun pttSend(context: Context, intent: Intent): JSONObject {
        val requestedPeer = intent.getStringExtra("peer")
        val durationMs = intent.getIntExtra("duration_ms", 1_500).toLong().coerceIn(700L, 10_000L)
        val timeoutMs = intent.getLongExtra("timeout_ms", DEFAULT_FILE_TIMEOUT_MS)
        val mesh = mesh(context)
        LiveVoicePreferences.setEnabled(context, true)
        val recipient = requestedPeer?.let {
            PrivateMediaRecipientResolver.resolve(it, mesh)
                ?: return err("ptt_send", "no active mesh route for private conversation")
        }
        if (recipient != null && !mesh.hasEstablishedSession(recipient.meshPeerID)) {
            val handshake = handshake(context, recipient.meshPeerID, intent)
            if (handshake.optString("status") != "ok") return handshake.put("cmd", "ptt_send")
        }
        val target = LiveVoiceTarget { payload -> mesh.sendVoiceFrame(recipient?.meshPeerID, payload) }
        val recorder = LiveVoiceCapture(
            File(context.filesDir, "voicenotes/outgoing"),
            target,
            syntheticPcm = true
        )
        val pendingFile = recorder.start() ?: return err("ptt_send", "live codec failed to start")
        delay(durationMs)
        val finalFile = recorder.stop(canceled = false)
            ?: return err("ptt_send", "capture did not produce a finalized note")
        val captureStats = recorder.stats()
        if (finalFile != pendingFile || !finalFile.isFile) {
            return err("ptt_send", "finalized note is unavailable")
        }
        val content = withContext(Dispatchers.IO) { finalFile.readBytes() }
        val packet = BitchatFilePacket(
            fileName = finalFile.name,
            fileSize = content.size.toLong(),
            mimeType = "audio/mp4",
            content = content
        )
        val encoded = packet.encode() ?: return err("ptt_send", "failed to encode finalized note")
        val transferId = sha256Hex(encoded)
        return coroutineScope {
            val completion = async(Dispatchers.Default) {
                TransferProgressManager.events.first { it.transferId == transferId && it.completed }
            }
            delay(50)
            val sendError = dispatchFileSend(
                context,
                intent,
                mesh,
                recipient?.meshPeerID,
                packet,
                transferId
            )
            if (sendError != null) {
                completion.cancel()
                return@coroutineScope sendError.put("cmd", "ptt_send")
            }
            val event = withTimeoutOrNull(timeoutMs) { completion.await() }
                ?: return@coroutineScope err("ptt_send", "timeout waiting for finalized note transfer")
            if (event.failed) return@coroutineScope err("ptt_send", "finalized note transfer failed")
            ok("ptt_send")
                .put("live", true)
                .put("scope", if (recipient == null) "public" else "dm")
                .put("duration_ms", durationMs)
                .put("burst_id", LiveVoiceManager.burstIDFromVoiceFileName(finalFile.name))
                .put("bytes", content.size)
                .put("queued_pcm_frames", captureStats.queuedPcmFrames)
                .put("encoded_frames", captureStats.encodedFrames)
                .put("data_packets", captureStats.dataPackets)
                .put("dropped_oversize_frames", captureStats.droppedOversizeFrames)
                .put("outbound_packets", captureStats.outboundPackets)
                .put("delivered_packets", captureStats.deliveredPackets)
        }
    }

    private suspend fun pttRecv(context: Context, intent: Intent): JSONObject {
        val timeoutMs = intent.getLongExtra("timeout_ms", DEFAULT_FILE_TIMEOUT_MS)
        val fromPeer = intent.getStringExtra("peer")
        val expectedScope = if (intent.getStringExtra("scope") == "public") {
            LiveVoiceScope.PUBLIC_MESH
        } else {
            LiveVoiceScope.DIRECT_MESSAGE
        }
        LiveVoicePreferences.setEnabled(context, true)
        var finished: LiveVoiceEvent.Finished? = null
        var liveSnapshot: File? = null
        val absorbed = withTimeoutOrNull(timeoutMs) {
            LiveVoiceManager.getInstance(context).events.first { event ->
                val matches = event.scope == expectedScope &&
                    (fromPeer == null || event.peerID == fromPeer)
                if (matches && event is LiveVoiceEvent.Finished) {
                    finished = event
                    liveSnapshot = runCatching {
                        File(context.cacheDir, "testhook/ptt-${event.burstID}.aac").also { snapshot ->
                            snapshot.parentFile?.mkdirs()
                            File(event.path).copyTo(snapshot, overwrite = true)
                        }
                    }.getOrNull()
                }
                matches && event is LiveVoiceEvent.Absorbed
            } as LiveVoiceEvent.Absorbed
        } ?: return err("ptt_recv", "timeout waiting for live burst and finalized note")
        val analysis = liveSnapshot?.let { snapshot ->
            try {
                withContext(Dispatchers.IO) { PttTestAudioAnalyzer.analyze(snapshot) }
            } finally {
                snapshot.delete()
            }
        } ?: return err("ptt_recv", "live AAC snapshot was unavailable")
        return ok("ptt_recv")
            .put("live_observed", finished != null)
            .put("scope", if (expectedScope == LiveVoiceScope.PUBLIC_MESH) "public" else "dm")
            .put("from", absorbed.peerID)
            .put("burst_id", absorbed.burstID)
            .put("frames", finished?.frames ?: 0)
            .put("data_packets", finished?.dataPackets ?: 0)
            .put("bytes", finished?.bytes ?: 0)
            .put("expected_packets", finished?.expectedPackets ?: 0)
            .put("missing_packets", finished?.missingPackets ?: 0)
            .put("decoded_samples", analysis.decodedSamples)
            .put("rms", analysis.rms)
            .put("silent_block_fraction", analysis.silentBlockFraction)
            .put("longest_silent_block_run", analysis.longestSilentBlockRun)
            .put("zero_crossings_per_second", analysis.zeroCrossingsPerSecond)
    }

    // MARK: - Raw packet injection

    private fun rawSend(context: Context, intent: Intent): JSONObject {
        val payloadHex = intent.requiredString("payload_hex")
        val typeStr = intent.requiredString("type")
        val peerID = intent.getStringExtra("peer")
        val ttl = intent.getIntExtra("ttl", 7)
        val type = typeStr.toUIntOrNull(16)?.toUByte()
            ?: return err("raw_send", "invalid type hex: $typeStr")
        val payload = hexToBytes(payloadHex)
            ?: return err("raw_send", "invalid payload_hex")
        val mesh = mesh(context)
        val packet = BitchatPacket(
            type = type,
            ttl = ttl.toUByte(),
            senderID = mesh.myPeerID,
            payload = payload
        )
        if (peerID != null) {
            TransportBridgeService.sendToPeerFromLocal(peerID, packet)
        } else {
            TransportBridgeService.broadcastFromLocal(RoutedPacket(packet))
        }
        return ok("raw_send")
            .put("type", typeStr)
            .put("payload_bytes", payload.size)
            .put("peer", peerID)
    }

    // MARK: - Transport / state

    private fun setBle(enabled: Boolean): JSONObject {
        val ble = MeshServiceHolder.meshService ?: return err("ble", "BLE service not running")
        ble.setBleTransportEnabled(enabled)
        return ok("ble").put("enabled", enabled)
    }

    private fun state(context: Context): JSONObject {
        val mesh = mesh(context)
        val peersJson = peerInfosJson(mesh, AppStateStore.peers.value)
        val sessions = JSONObject()
        AppStateStore.peers.value.forEach { peerID ->
            sessions.put(peerID, mesh.getSessionState(peerID).toString())
        }
        return ok("state")
            .put("peer_id", mesh.myPeerID)
            .put("nickname", AppStateStore.nickname.value)
            .put("peers", peersJson)
            .put("direct_peers", JSONArray(AppStateStore.directPeers.value.toList()))
            .put("sessions", sessions)
            .put("device_map", JSONObject(mesh.getDeviceAddressToPeerMapping() as Map<*, *>))
            .put("debug_status", mesh.getDebugStatus())
    }

    private fun clearResults(context: Context): JSONObject {
        val dir = File(context.cacheDir, "testhook/results")
        val count = dir.listFiles()?.count { it.delete() } ?: 0
        return ok("clear_results").put("deleted", count)
    }

    // MARK: - Helpers

    private fun mesh(context: Context): MeshService = MeshServiceHolder.getUnifiedOrCreate(context)

    private fun peerInfosJson(mesh: MeshService, peerIds: List<String>): JSONArray {
        val nicknames = mesh.getPeerNicknames()
        val rssi = mesh.getPeerRSSI()
        val arr = JSONArray()
        peerIds.forEach { id ->
            val info = mesh.getPeerInfo(id)
            arr.put(JSONObject()
                .put("id", id)
                .put("nickname", nicknames[id] ?: info?.nickname)
                .put("rssi", rssi[id])
                .put("direct", AppStateStore.directPeers.value.contains(id))
                .put("connected", info?.isConnected)
                .put("last_seen", info?.lastSeen)
                .put("session", mesh.getSessionState(id).toString())
                .put("fingerprint", mesh.getPeerFingerprint(id)))
        }
        return arr
    }

    private fun ok(cmd: String) = JSONObject().put("status", "ok").put("cmd", cmd)
    private fun err(cmd: String, message: String) =
        JSONObject().put("status", "error").put("cmd", cmd).put("error", message)

    private fun Intent.requiredString(name: String): String =
        getStringExtra(name) ?: throw IllegalArgumentException("missing required extra: $name")

    private fun sha256Hex(data: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(data).toHex()

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun hexToBytes(hex: String): ByteArray? {
        val clean = hex.replace(" ", "")
        if (clean.length % 2 != 0) return null
        return try {
            ByteArray(clean.length / 2) { i ->
                clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } catch (e: Exception) {
            null
        }
    }
}
