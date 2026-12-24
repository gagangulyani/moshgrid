package com.bitchat.android.mosh

import com.bitchat.android.mosh.PhoneCheck.Fix
import com.bitchat.android.mosh.PhoneCheck.Id
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phone check (1.9, boards PhoneCheck and PhoneOk): one list, what's wrong on top, a state word for everything else. */
class PhoneCheckTest {
    private val ok = PhoneCheck.Facts(
        phone = Notices.Facts(),
        keepOn = KeepOn.Facts(unrestricted = true, backgroundRestricted = false, losesPermissions = false, maker = "Google"),
        useBluetooth = true, useInternet = true, wifi = true, roughLocation = false, ringsOnSilent = true,
        restartsWithLocation = true, phonesNearby = 2,
    )
    private fun rows(f: PhoneCheck.Facts) = PhoneCheck.rows(f)
    private fun row(f: PhoneCheck.Facts, id: Id) = rows(f).single { it.id == id }

    @Test fun `all good, nothing broken, in the board's order, with its words`() {
        val r = rows(ok)
        assertEquals(0, PhoneCheck.broken(r))
        assertEquals("Friends can reach you", PhoneCheck.header(r))
        assertEquals(listOf(Id.BLUETOOTH, Id.INTERNET, Id.WIFI, Id.LOCATION, Id.NOTIFICATIONS, Id.KEEPS_RUNNING, Id.RING_SILENT,
            Id.FULL_SCREEN, Id.RESTART, Id.READY), r.map { it.id })
        assertEquals(listOf("Use Bluetooth", "Use internet", "Wi-Fi nearby", "Location", "Notifications", "Keeps running", "Ring on silent",
            "Calls fill the screen", "Starts after a restart", "Ready for the next gig"), r.map { it.title })
        assertEquals("Works without signal · 2 phones nearby", r[0].line)
        assertEquals("When there's signal", r[1].line)
        assertEquals("Exact", row(ok, Id.LOCATION).state)
        assertEquals("On", row(ok, Id.NOTIFICATIONS).state)
        assertEquals("In your pocket too", row(ok, Id.KEEPS_RUNNING).line)
        assertEquals("Also when locked", row(ok, Id.FULL_SCREEN).line)
        assertEquals("Location too", row(ok, Id.RESTART).line)
        assertEquals("Android won't switch it off", row(ok, Id.READY).line)
    }

    @Test fun `what's broken goes on top, and the header counts it`() {
        val f = ok.copy(phone = Notices.Facts(bluetoothOn = false, batteryLimited = true), keepOn = ok.keepOn.copy(unrestricted = false))
        val r = rows(f)
        assertEquals(listOf(Id.BLUETOOTH, Id.KEEPS_RUNNING), r.take(2).map { it.id })
        assertTrue(r.take(2).all { it.broken }); assertTrue(r.drop(2).none { it.broken })
        assertEquals(2, PhoneCheck.broken(r))
        assertEquals("2 things to fix", PhoneCheck.header(r))
        assertEquals("Bluetooth is off", r[0].title); assertEquals("Only works with signal", r[0].line)
        assertEquals("Turn on", r[0].action); assertEquals(Fix.BLUETOOTH_SETTINGS, r[0].fix)
        assertEquals("Battery saving is on", r[1].title); assertEquals("It can stop MoshGrid", r[1].line)
        assertEquals("Fix", r[1].action); assertEquals(Fix.BATTERY_STEPS, r[1].fix)
        assertEquals("1 thing to fix", PhoneCheck.header(rows(ok.copy(phone = Notices.Facts(canNotify = false)))))
    }

    @Test fun `the three switch rows carry their switch, the others don't`() {
        val r = rows(ok)
        assertEquals(setOf(Id.BLUETOOTH, Id.INTERNET, Id.WIFI), r.filter { it.switch != null }.map { it.id }.toSet())
        assertEquals(true, row(ok, Id.WIFI).switch)
        assertEquals(false, row(ok.copy(wifi = false), Id.WIFI).switch)
        // A phone without Wi-Fi Aware has no Wi-Fi row.
        assertTrue(rows(ok.copy(wifi = null)).none { it.id == Id.WIFI })
    }

    @Test fun `MoshGrid's own Bluetooth switch off is broken, and its switch turns it on`() {
        val b = row(ok.copy(useBluetooth = false), Id.BLUETOOTH)
        assertTrue(b.broken); assertEquals(false, b.switch); assertEquals("Bluetooth is off", b.title)
        assertEquals("Only works with signal", b.line)
    }

    @Test fun `internet off is a choice, not a fix, and a slow relay says so`() {
        val off = row(ok.copy(useInternet = false), Id.INTERNET)
        assertFalse(off.broken); assertEquals(false, off.switch); assertEquals("Off · Friends far away can't reach you", off.line)
        assertEquals("Internet is slow here", row(ok.copy(internetProblem = "Internet is slow here"), Id.INTERNET).line)
    }

    @Test fun `words per state for location, notifications and the lock screen`() {
        row(ok.copy(phone = Notices.Facts(locationAllowed = false)), Id.LOCATION).let {
            assertTrue(it.broken); assertEquals("Location isn't allowed", it.title); assertEquals(Fix.ALLOW_LOCATION, it.fix); assertEquals("Allow", it.action)
        }
        row(ok.copy(phone = Notices.Facts(locationAllowed = false), roughLocation = true), Id.LOCATION).let {
            assertTrue(it.broken); assertEquals("Location is approximate", it.title); assertEquals(Fix.ALLOW_LOCATION, it.fix)
        }
        row(ok.copy(phone = Notices.Facts(locationOn = false)), Id.LOCATION).let {
            assertTrue(it.broken); assertEquals("Location is off", it.title); assertEquals(Fix.LOCATION_SETTINGS, it.fix)
        }
        row(ok.copy(phone = Notices.Facts(bluetoothAllowed = false)), Id.BLUETOOTH).let {
            assertTrue(it.broken); assertEquals("Bluetooth isn't allowed", it.title); assertEquals(Fix.ALLOW_NEARBY, it.fix)
        }
        row(ok.copy(phone = Notices.Facts(canNotify = false)), Id.NOTIFICATIONS).let {
            assertTrue(it.broken); assertEquals("Notifications are off", it.title); assertEquals(Fix.NOTIFICATIONS, it.fix)
        }
        row(ok.copy(phone = Notices.Facts(canFullScreen = false)), Id.FULL_SCREEN).let {
            assertTrue(it.broken); assertEquals("Calls don't fill the screen", it.title); assertEquals(Fix.FULL_SCREEN, it.fix)
        }
        // With notifications off, that row says it: the full-screen row isn't counted twice.
        assertFalse(row(ok.copy(phone = Notices.Facts(canNotify = false, canFullScreen = false)), Id.FULL_SCREEN).broken)
    }

    @Test fun `keeps running, restricted, battery saving, and the maker's own switch`() {
        row(ok.copy(phone = Notices.Facts(backgroundOff = true), keepOn = ok.keepOn.copy(backgroundRestricted = true)), Id.KEEPS_RUNNING).let {
            assertTrue(it.broken); assertEquals("MoshGrid stops when you close it", it.title); assertEquals(Fix.BATTERY_STEPS, it.fix)
        }
        // Passed in set-up ("My phone doesn't allow this"): not nagged again.
        assertFalse(row(ok.copy(keepOn = ok.keepOn.copy(unrestricted = false, confirmed = setOf(KeepOn.Row.BATTERY))), Id.KEEPS_RUNNING).broken)
        row(ok.copy(keepOn = ok.keepOn.copy(maker = "Xiaomi")), Id.KEEPS_RUNNING).let {
            assertTrue(it.broken); assertEquals("Autostart may be off", it.title); assertEquals(Fix.KEEP_ON, it.fix)
        }
        assertFalse(row(ok.copy(keepOn = ok.keepOn.copy(maker = "Xiaomi", confirmed = setOf(KeepOn.Row.AUTOSTART))), Id.KEEPS_RUNNING).broken)
    }

    @Test fun `quiet rows have a way to fix them but never count`() {
        val f = ok.copy(ringsOnSilent = false, restartsWithLocation = false, keepOn = ok.keepOn.copy(losesPermissions = true))
        val r = rows(f)
        assertEquals(0, PhoneCheck.broken(r))
        row(f, Id.RING_SILENT).let { assertEquals("Off", it.state); assertEquals(Fix.SILENT, it.fix) }
        row(f, Id.RESTART).let { assertEquals(Fix.BACKGROUND_LOCATION, it.fix); assertEquals("Allow", it.action) }
        row(f, Id.READY).let { assertEquals("Stay ready for the next gig", it.title); assertEquals("Not done yet", it.line); assertEquals(Fix.UNUSED_APPS, it.fix) }
        assertNull(row(ok, Id.RING_SILENT).fix)
    }

    @Test fun `with phone Bluetooth off or not allowed, MoshGrid's Use Bluetooth switch stays in the list`() {
        for (phone in listOf(Notices.Facts(bluetoothOn = false), Notices.Facts(bluetoothAllowed = false))) {
            val r = rows(ok.copy(phone = phone))
            assertTrue(r.single { it.id == Id.BLUETOOTH }.broken)
            val sw = r.single { it.id == Id.USE_BLUETOOTH }
            assertEquals("Use Bluetooth", sw.title); assertEquals(true, sw.switch); assertFalse(sw.broken)
        }
        assertTrue("all good: one Bluetooth row only", rows(ok).none { it.id == Id.USE_BLUETOOTH })
        assertTrue("MoshGrid's own switch off: that row is the switch", rows(ok.copy(useBluetooth = false)).none { it.id == Id.USE_BLUETOOTH })
    }
}
