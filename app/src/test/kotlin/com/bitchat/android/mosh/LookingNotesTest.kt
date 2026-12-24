package com.bitchat.android.mosh

import android.app.NotificationManager
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Looking for Jo and Jo is nearby in the shade: own ids, a quiet nearby channel, and the wipe clears the saved key. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class LookingNotesTest {
    private val ctx get() = RuntimeEnvironment.getApplication() as Context
    private val peers = listOf("0011223344556677", "8899aabbccddeeff", "a1b2c3d4e5f60718")

    @Test fun `Jo is back has its own id, apart from the found ring and from Jo is nearby`() {
        for (p in peers) {
            assertNotEquals("the ring's timeout would cancel it", MoshLooking.notificationId(p), MoshLooking.backId(p))
            assertNotEquals(MoshNearby.id(p), MoshLooking.backId(p))
        }
    }

    @Test fun `the Jo is nearby channel is quiet`() {
        val id = MoshNearby.channel(ctx)
        assertEquals(NotificationManager.IMPORTANCE_LOW, ctx.getSystemService(NotificationManager::class.java).getNotificationChannel(id).importance)
    }

    @Test fun `the wipe also clears what Looking for saved`() {
        val p = MoshPrefs(ctx.getSharedPreferences("mosh-looking-wipe-test", Context.MODE_PRIVATE))
        p.lookingFor = LookingFor.encode(mapOf("a1".repeat(32) to LookingFor.Entry(1_000L, 1_000L)))
        MoshLooking.wipe(p)
        assertEquals(emptySet<String>(), p.lookingFor)
    }
}
