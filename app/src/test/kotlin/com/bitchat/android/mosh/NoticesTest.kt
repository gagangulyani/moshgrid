package com.bitchat.android.mosh

import com.bitchat.android.mosh.Notices.Facts
import com.bitchat.android.mosh.Notices.Id
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        assertEquals("Priya needs help", all[0].title); assertEquals("red hat", all[0].line)
        assertNotEquals(all[0].hideKeys, one(Facts(alerts = listOf(a.copy(alertId = "h2")))).hideKeys)
        assertEquals("a repeat of the same alert", all[0].hideKeys, one(Facts(alerts = listOf(a.copy(raisedAtMs = 2_000)))).hideKeys)
    }

    @Test fun `a friend's Help strip says how far and what to look for (board ChatsHelp)`() {
        val a = Notices.FriendAlert("p1", "Priya", 1_000, "Red cap", away = "64 m")
        val n = one(Facts(alerts = listOf(a), nowMs = 1_000))
        assertEquals("Priya needs help" to "64 m · red cap", n.title to n.line)
        assertEquals("Find", n.action)
        assertEquals("64 m · red cap · 5 min ago", one(Facts(alerts = listOf(a), nowMs = 1_000 + 5 * 60_000L)).line)
        assertEquals("64 m", one(Facts(alerts = listOf(a.copy(note = " ")), nowMs = 1_000)).line)
        assertEquals("No place came with it", one(Facts(alerts = listOf(a.copy(note = "", away = null, noPlace = true)), nowMs = 1_000)).line)
        assertNull(one(Facts(alerts = listOf(a.copy(note = "", away = null)), nowMs = 1_000)).line)
    }

    @Test fun `the two-friends page uses the same line (board HelpTwo)`() {
        assertEquals("64 m · red cap", Notices.helpLine("64 m", false, "Red cap", 0))
        assertEquals("No place came with it", Notices.helpLine(null, true, "", 1))
        assertEquals("No place came with it · by the bar · 2 h ago", Notices.helpLine(null, true, "By the bar", 120))
        // A word in capitals keeps them.
        assertEquals("64 m · E2E note 0", Notices.helpLine("64 m", false, "E2E note 0", 0))
        assertEquals("64 m · DJ booth", Notices.helpLine("64 m", false, "DJ booth", 0))
    }

    @Test fun `a closed alert stays closed when another friend's changes`() {
        val a = Notices.FriendAlert("p1", "Priya", 1_000, ""); val b = Notices.FriendAlert("p2", "Jo", 1_000, "")
        val hidden = one(Facts(alerts = listOf(a, b))).hideKeys
        assertTrue(Notices.banners(Facts(alerts = listOf(b)), hidden).isEmpty())
        assertEquals("p1", Notices.banners(Facts(alerts = listOf(a.copy(alertId = "h2"), b)), hidden).single().peer)
    }

    @Test fun `waiting friend requests keep the bell's dot, also after the page was looked at (Chats has no request rows)`() {
        val f = Facts(requests = listOf("k1" to "Maya", "k2" to "Rosa"))
        assertEquals(listOf(Id.REQUESTS), Notices.dot(Notices.of(f), seen = true).map { it.id })
        assertEquals("2 want to be friends", one(f).title)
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

    private val day = 24 * 3_600_000L
    private fun stopped(minutes: Long, cause: com.bitchat.android.mosh.monitor.StopCause, agoMs: Long = 60_000) =
        Notices.of(Facts(stop = com.bitchat.android.mosh.monitor.StopLog.Stop(10 * day - agoMs, minutes, cause), nowMs = 10 * day))

    @Test fun `after the phone stopped MoshGrid for a while, the bell says so once`() {
        val n = stopped(120, com.bitchat.android.mosh.monitor.StopCause.BATTERY).single()
        assertEquals(Id.STOPPED, n.id); assertEquals("MoshGrid was off for 2 h", n.title); assertEquals("Fix", n.action)
        assertEquals(setOf("stop:${10 * day - 60_000}"), n.hideKeys)
        assertEquals("MoshGrid was off for 40 min", stopped(40, com.bitchat.android.mosh.monitor.StopCause.FORCE_STOPPED).single().title)
        assertTrue(Notices.dot(stopped(40, com.bitchat.android.mosh.monitor.StopCause.UNKNOWN), seen = false).isNotEmpty())
    }

    @Test fun `short stops, restarts, updates, our own crashes and old stops say nothing`() {
        assertTrue(stopped(10, com.bitchat.android.mosh.monitor.StopCause.BATTERY).isEmpty())
        for (c in listOf(com.bitchat.android.mosh.monitor.StopCause.PHONE_RESTARTED, com.bitchat.android.mosh.monitor.StopCause.UPDATED,
                com.bitchat.android.mosh.monitor.StopCause.CRASHED, com.bitchat.android.mosh.monitor.StopCause.PERMISSION_CHANGED))
            assertTrue(c.name, stopped(120, c).isEmpty())
        assertTrue(stopped(120, com.bitchat.android.mosh.monitor.StopCause.BATTERY, agoMs = day + 1).isEmpty())
    }

    // 1.9 Phase 4: the Notifications page (boards Notifications, NotesMany, NotesEmpty, StayReady).
    private val seven = listOf("Maya", "Ravi", "Tess", "Omar", "Lina", "Dev", "Noor").mapIndexed { i, n -> "k$i" to n }

    @Test fun `nothing at all says All good`() {
        val s = Notices.sections(Facts())
        assertTrue(s.empty)
        assertEquals("All good" to "Friends can reach you.", Notices.EMPTY)
    }

    @Test fun `up to three requests are rows with Accept in Needs you`() {
        val s = Notices.sections(Facts(requests = seven.take(3)))
        assertEquals(listOf(Id.REQUEST, Id.REQUEST, Id.REQUEST), s.needsYou.map { it.id })
        assertEquals(Notices.Notice(Id.REQUEST, "Maya", "Friend request", Notices.Level.INFO, "Accept", peer = "k0"), s.needsYou[0])
        assertTrue(s.goodToKnow.isEmpty())
    }

    @Test fun `seven requests fold into one line (board NotesMany)`() {
        val n = Notices.sections(Facts(requests = seven)).needsYou.single()
        assertEquals(Id.REQUESTS, n.id)
        assertEquals("7 want to be friends" to "Maya, Ravi, Tess and 4 more", n.title to n.line)
        assertEquals("Maya, Ravi, Tess and Omar", Notices.names(seven.take(4).map { it.second }))
    }

    @Test fun `two things to fix fold into one row that says which (board Notifications)`() {
        val s = Notices.sections(Facts(bluetoothOn = false, batteryLimited = true))
        val fix = s.needsYou.single()
        assertEquals(Notices.Notice(Id.FIX, "2 things to fix", "Bluetooth and battery", Notices.Level.WARN, "Fix"), fix)
        assertEquals(listOf(Id.BLUETOOTH_OFF, Id.BATTERY), Notices.fixes(Facts(bluetoothOn = false, batteryLimited = true)).map { it.id })
        val three = Notices.sections(Facts(bluetoothOn = false, locationOn = false, canNotify = false)).needsYou.single()
        assertEquals("3 things to fix" to "Notifications, Bluetooth and location", three.title to three.line)
        assertEquals("one thing keeps its own words", "Bluetooth is off", Notices.sections(Facts(bluetoothOn = false)).needsYou.single().title)
        assertEquals("not allowed: each word once", "Bluetooth, location and battery",
            Notices.sections(Facts(bluetoothAllowed = false, locationAllowed = false, bluetoothOn = false, batteryLimited = true)).needsYou.single().line)
    }

    @Test fun `help comes first, the stop row stays its own row in Needs you`() {
        val a = Notices.FriendAlert("p1", "Priya", 1_000, "")
        val s = Notices.sections(Facts(alerts = listOf(a), stop = com.bitchat.android.mosh.monitor.StopLog.Stop(10 * day - 60_000, 120,
            com.bitchat.android.mosh.monitor.StopCause.BATTERY), nowMs = 10 * day, requests = seven.take(1)))
        assertEquals(listOf(Id.FRIENDS_ALERT, Id.REQUEST, Id.STOPPED), s.needsYou.map { it.id })
    }

    @Test fun `updates, news and stay ready are good to know (boards Notifications, StayReady)`() {
        val s = Notices.sections(Facts(update = MoshUpdater.State.Ready(u), losesPermissions = true, news = "Gates open at 16:00 today"))
        assertTrue(s.needsYou.isEmpty())
        assertEquals(listOf(Id.UPDATE, Id.NEWS, Id.UNUSED_APP), s.goodToKnow.map { it.id })
        assertEquals("MoshGrid 1.9.0 is ready" to "Installs when you're not using it", s.goodToKnow[0].title to s.goodToKnow[0].line)
        assertEquals("News from MoshGrid" to "Gates open at 16:00 today", s.goodToKnow[1].title to s.goodToKnow[1].line)
        assertEquals("Stay ready for the next gig" to "Stop Android switching MoshGrid off", s.goodToKnow[2].title to s.goodToKnow[2].line)
        assertEquals("a failed update needs you", Id.UPDATE, Notices.sections(Facts(update = MoshUpdater.State.Failed(u, "x"))).needsYou.single().id)
        assertEquals("the bell says why", "No space. MoshGrid still works as before",
            Notices.sections(Facts(update = MoshUpdater.State.Failed(u, "No space."))).needsYou.single().line)
        assertEquals("Downloading 1.9.0", one(Facts(update = MoshUpdater.State.Downloading(u, 62))).title)
    }

    @Test fun `What's new is a row after an update, never on a fresh install (4_3)`() {
        assertNull(Changes.whatsNew(null, "1.9.0"))
        assertNull(Changes.whatsNew("1.9.0", "1.9.0-debug"))
        assertEquals("1.9.0", Changes.whatsNew("1.8.2", "1.9.0"))
        val row = Notices.sections(Facts(whatsNew = Changes.whatsNew("1.8.2", "1.9.0"))).goodToKnow.single()
        assertEquals(Id.WHATS_NEW, row.id); assertEquals("What's new in 1.9.0", row.title)
        assertTrue(Notices.sections(Facts(whatsNew = Changes.whatsNew(null, "1.9.0"))).empty)
    }

    @Test fun `the update page says the board's words (boards Update, Updating, UpdateFail)`() {
        fun s(st: MoshUpdater.State) = UpdateCopy.of(st, MoshUpdater.Check.None, alertLive = false, confirms = false)
        assertEquals(UpdateCopy.Screen("MoshGrid 1.9.0 is ready", "It installs when you're not using MoshGrid. Your chats and friends stay.",
            "Install now" to UpdateCopy.Do.START), s(MoshUpdater.State.Ready(u)))
        assertEquals("Downloading 1.9.0" to "62%. You can keep using MoshGrid.", s(MoshUpdater.State.Downloading(u, 62)).let { it.title to it.line })
        val fail = s(MoshUpdater.State.Failed(u, "No space."))
        assertEquals(UpdateCopy.Screen("The update didn't install", "No space. MoshGrid still works as before. Try again when you have Wi-Fi.",
            "Try again" to UpdateCopy.Do.START, later = true), fail)
        assertEquals("no reason given", "MoshGrid still works as before. Try again when you have Wi-Fi.",
            s(MoshUpdater.State.Failed(u, " ")).line)
    }
}
