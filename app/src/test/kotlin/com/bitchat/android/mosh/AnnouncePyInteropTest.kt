package com.bitchat.android.mosh

import com.bitchat.android.nostr.NostrEvent
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** An announcement signed by tools/announce.py (synthetic test key) must verify in the app. */
class AnnouncePyInteropTest {
    private val json = "{\"id\": \"4ebd8eb07307872c90b82eb79c9606a451067f8ccae4da0679e83f441cf8a298\", \"pubkey\": \"bb50e2d89a4ed70663d080659fe0ad4b9bc3e06c17a227433966cb59ceee020d\", \"created_at\": 1800000000, \"kind\": 30078, \"tags\": [[\"d\", \"moshgrid-announcement\"], [\"expiration\", \"1800003600\"]], \"content\": \"{\\\"id\\\":\\\"interop1\\\",\\\"text\\\":\\\"Gates open at 6 – ünïcode\\\"}\", \"sig\": \"c9b5b04f99c261c4cf1ffbea01c67f2d52039d21c48d4b37059f1dc55a56395b494d8a35dba5592eeab075508f23c9a72341821ac7dea49adfb23a64ccbe4b35\"}"
    private val ev = Gson().fromJson(json, NostrEvent::class.java)
    private val pub = "bb50e2d89a4ed70663d080659fe0ad4b9bc3e06c17a227433966cb59ceee020d"

    @Test fun pythonSignedAnnouncementVerifies() =
        assertEquals("Gates open at 6 – ünïcode", Announcements.parse(ev, pub, 1800000000L + 60)?.text)

    @Test fun pythonSignedButWrongKeyFails() = assertNull(Announcements.parse(ev, "f".repeat(64), 1800000000L + 60))
}
