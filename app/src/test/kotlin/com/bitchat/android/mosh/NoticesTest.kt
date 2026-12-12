package com.bitchat.android.mosh

import com.bitchat.android.mosh.Notices.Facts
import com.bitchat.android.mosh.Notices.Id
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticesTest {
    private val u = AvailableUpdate(99, "1.9.0", "https://moshgrid.vercel.app/x.apk", "00")
    private val states = listOf(MoshUpdater.State.Available(u), MoshUpdater.State.Downloading(u, 40), MoshUpdater.State.Ready(u),
        MoshUpdater.State.Installing(u), MoshUpdater.State.NeedsConfirm(u), MoshUpdater.State.Failed(u, "No space."))
    private fun one(f: Facts) = Notices.of(f).single()

    @Test fun `nothing wrong, nothing shown`() = assertTrue(Notices.of(Facts()).isEmpty())

    @Test fun `every update state has a notice that leads somewhere, never an OK that does nothing`() = states.forEach {
        val n = one(Facts(update = it))
        assertEquals(Id.UPDATE, n.id); assertEquals("View", n.action); assertTrue(n.hideKeys.isNotEmpty())
    }

    @Test fun `a closed update comes back when its state changes, not at every percent`() {
        fun key(s: MoshUpdater.State) = one(Facts(update = s)).hideKeys
        assertEquals(key(MoshUpdater.State.Downloading(u, 1)), key(MoshUpdater.State.Downloading(u, 80)))
        assertNotEquals(key(MoshUpdater.State.Downloading(u, 1)), key(MoshUpdater.State.Ready(u)))
    }

    @Test fun `one banner for what Android was not allowed, and not a second one about the switch`() {
        assertEquals("Bluetooth isn't allowed", one(Facts(bluetoothAllowed = false, bluetoothOn = false)).title)
        assertEquals("Precise location isn't allowed", one(Facts(locationAllowed = false, locationOn = false)).title)
        val both = one(Facts(bluetoothAllowed = false, locationAllowed = false))
        assertEquals(Id.NOT_ALLOWED, both.id); assertTrue(both.hideKeys.isEmpty())
    }

    @Test fun `what stops friends reaching you can't be closed`() {
        listOf(Facts(canNotify = false), Facts(bluetoothOn = false), Facts(locationOn = false), Facts(myAlertOn = true)).forEach {
            assertTrue(one(it).hideKeys.isEmpty())
        }
        assertTrue(one(Facts(canFullScreen = false)).hideKeys.isNotEmpty())
    }

    @Test fun `alerts come first and a newer one shows again`() {
        val a = Notices.FriendAlert("p1", "Priya", 1_000, "red hat")
        val all = Notices.of(Facts(alerts = listOf(a), canNotify = false, update = states[0], nowMs = 1_000))
        assertEquals(listOf(Id.FRIENDS_ALERT, Id.NOTIFICATIONS_OFF, Id.UPDATE), all.map { it.id })
        assertEquals("Priya asked for help", all[0].title); assertEquals("Look for: red hat", all[0].line)
        assertNotEquals(all[0].hideKeys, one(Facts(alerts = listOf(a.copy(alertId = "h2")))).hideKeys)
        assertEquals("a repeat of the same alert", all[0].hideKeys, one(Facts(alerts = listOf(a.copy(raisedAtMs = 2_000)))).hideKeys)
    }

    @Test fun `a closed alert stays closed when another friend's changes`() {
        val a = Notices.FriendAlert("p1", "Priya", 1_000, ""); val b = Notices.FriendAlert("p2", "Jo", 1_000, "")
        val hidden = one(Facts(alerts = listOf(a, b))).hideKeys
        assertTrue(Notices.banners(Facts(alerts = listOf(b)), hidden).isEmpty())
        assertEquals("p1", Notices.banners(Facts(alerts = listOf(a.copy(alertId = "h2"), b)), hidden).single().peer)
    }

    @Test fun `restricted shows as a banner, the rest of the battery settings only in the bell`() {
        val restricted = Facts(backgroundOff = true, batteryLimited = true)
        assertEquals("one problem, said once", Id.BACKGROUND_OFF, one(restricted).id)
        assertEquals(1, Notices.banners(restricted, emptySet()).size)
        val quiet = Facts(batteryLimited = true, losesPermissions = true)
        assertEquals(listOf(Id.BATTERY, Id.UNUSED_APP), Notices.of(quiet).map { it.id })
        assertTrue(Notices.banners(quiet, emptySet()).isEmpty())
        assertEquals("the dot stops once the page was looked at", listOf(Id.BATTERY), Notices.dot(Notices.of(quiet), seen = false).map { it.id })
        assertTrue(Notices.dot(Notices.of(quiet), seen = true).isEmpty())
        assertEquals("a real problem keeps it", 1, Notices.dot(Notices.of(restricted), seen = true).size)
    }

    @Test fun `full screen is only mentioned when notifications work`() =
        assertEquals(Id.NOTIFICATIONS_OFF, one(Facts(canNotify = false, canFullScreen = false)).id)

    @Test fun `update page offers one thing to press, or says why not`() {
        fun b(s: MoshUpdater.State, alert: Boolean = false) = UpdateCopy.of(s, MoshUpdater.Check.None, alert, confirms = false).button?.second
        assertEquals(UpdateCopy.Do.CHECK, b(MoshUpdater.State.Idle))
        assertEquals(listOf(UpdateCopy.Do.START, null, UpdateCopy.Do.START, null, UpdateCopy.Do.CONFIRM, UpdateCopy.Do.START), states.map { b(it) })
        assertEquals(UpdateCopy.Do.START_ANYWAY, b(states[2], alert = true))
    }
}
