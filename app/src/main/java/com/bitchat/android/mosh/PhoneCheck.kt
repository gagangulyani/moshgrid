package com.bitchat.android.mosh

/**
 * 1.9 Phone check (boards PhoneCheck, PhoneOk): permissions, battery and network in one list. What's wrong goes on top
 * with one way to fix it; everything else follows in a fixed order with its state word. Replaces the Fix page and the
 * Network page (R13): Use Bluetooth, Use internet and Wi-Fi nearby keep their switches here. Pure, so it can be tested.
 */
object PhoneCheck {
    enum class Id { BLUETOOTH, USE_BLUETOOTH, INTERNET, WIFI, LOCATION, NOTIFICATIONS, KEEPS_RUNNING, RING_SILENT, FULL_SCREEN, RESTART, READY }
    enum class Fix { ALLOW_NEARBY, BLUETOOTH_SETTINGS, ALLOW_LOCATION, LOCATION_SETTINGS, NOTIFICATIONS, BATTERY_STEPS, KEEP_ON, SILENT, FULL_SCREEN, BACKGROUND_LOCATION, UNUSED_APPS }

    /** [switch]: the row is MoshGrid's own switch, in this state. [fix]/[action]: the button, if there is something to do. */
    data class Row(val id: Id, val title: String, val line: String?, val state: String? = null, val broken: Boolean = false,
                   val switch: Boolean? = null, val fix: Fix? = null, val action: String? = null)

    /**
     * [phone]: what Android says ([Notices.Facts]). [useBluetooth]/[useInternet]: MoshGrid's own switches. [wifi]: the
     * Wi-Fi nearby switch, null on a phone without it. [restartsWithLocation]: location allowed all the time, null where
     * Android has no such question. [internetProblem]: the internet's state when it isn't working ("Internet is slow here").
     */
    data class Facts(val phone: Notices.Facts, val keepOn: KeepOn.Facts, val useBluetooth: Boolean, val useInternet: Boolean,
                     val wifi: Boolean?, val roughLocation: Boolean, val ringsOnSilent: Boolean, val restartsWithLocation: Boolean?,
                     val phonesNearby: Int, val internetProblem: String? = null)

    fun rows(f: Facts): List<Row> {
        val p = f.phone
        val all = listOfNotNull(
            when {
                !f.useBluetooth -> Row(Id.BLUETOOTH, "Bluetooth is off", "Only works with signal", broken = true, switch = false)
                !p.bluetoothAllowed -> Row(Id.BLUETOOTH, "Bluetooth isn't allowed", "Friends nearby can't reach you", broken = true,
                    fix = Fix.ALLOW_NEARBY, action = "Allow")
                !p.bluetoothOn -> Row(Id.BLUETOOTH, "Bluetooth is off", "Only works with signal", broken = true,
                    fix = Fix.BLUETOOTH_SETTINGS, action = "Turn on")
                else -> Row(Id.BLUETOOTH, "Use Bluetooth", "Works without signal" + nearby(f.phonesNearby), switch = true)
            },
            // The phone's Bluetooth is off or not allowed: MoshGrid's own switch stays too, as on the old Network page.
            if (f.useBluetooth && (!p.bluetoothAllowed || !p.bluetoothOn)) Row(Id.USE_BLUETOOTH, "Use Bluetooth", "Works without signal", switch = true)
            else null,
            // Internet off is a choice (MoshGrid works without it), so it's said, not counted.
            if (!f.useInternet) Row(Id.INTERNET, "Use internet", "Off · Friends far away can't reach you", switch = false)
            else Row(Id.INTERNET, "Use internet", f.internetProblem ?: "When there's signal", switch = true),
            f.wifi?.let { Row(Id.WIFI, "Wi-Fi nearby", "Reaches phones further away", switch = it) },
            when {
                f.roughLocation -> Row(Id.LOCATION, "Location is approximate", "Bluetooth and Find need the exact one", broken = true,
                    fix = Fix.ALLOW_LOCATION, action = "Allow")
                !p.locationAllowed -> Row(Id.LOCATION, "Location isn't allowed", "Friends can't find you", broken = true,
                    fix = Fix.ALLOW_LOCATION, action = "Allow")
                !p.locationOn -> Row(Id.LOCATION, "Location is off", "Friends can't see where you are", broken = true,
                    fix = Fix.LOCATION_SETTINGS, action = "Turn on")
                else -> Row(Id.LOCATION, "Location", null, state = "Exact")
            },
            if (!p.canNotify) Row(Id.NOTIFICATIONS, "Notifications are off", "You won't hear calls for help", broken = true,
                fix = Fix.NOTIFICATIONS, action = "Turn on")
            else Row(Id.NOTIFICATIONS, "Notifications", null, state = "On"),
            keepsRunning(f),
            if (f.ringsOnSilent) Row(Id.RING_SILENT, "Ring on silent", "For calls for help", state = "On")
            else Row(Id.RING_SILENT, "Ring on silent", "For calls for help", state = "Off", fix = Fix.SILENT, action = "Allow"),
            // With notifications off, that row already says it.
            if (p.canNotify && !p.canFullScreen) Row(Id.FULL_SCREEN, "Calls don't fill the screen", "Rings won't show when locked", broken = true,
                fix = Fix.FULL_SCREEN, action = "Turn on")
            else Row(Id.FULL_SCREEN, "Calls fill the screen", "Also when locked"),
            if (f.restartsWithLocation == false) Row(Id.RESTART, "Starts after a restart", "Location waits until you open the notification",
                fix = Fix.BACKGROUND_LOCATION, action = "Allow")
            else Row(Id.RESTART, "Starts after a restart", "Location too"),
            if (f.keepOn.losesPermissions) Row(Id.READY, "Stay ready for the next gig", "Not done yet", fix = Fix.UNUSED_APPS, action = "Fix")
            else Row(Id.READY, "Ready for the next gig", "Android won't switch it off"),
        )
        return all.filter { it.broken } + all.filterNot { it.broken }
    }

    private fun nearby(n: Int) = when (n) { 0 -> ""; 1 -> " · 1 phone nearby"; else -> " · $n phones nearby" }

    /** Restricted always counts; battery saving and the maker's switch count until done or passed in set-up ([KeepOn]). */
    private fun keepsRunning(f: Facts): Row {
        val k = f.keepOn
        val maker = KeepOn.makerRow(k.maker)?.takeUnless { KeepOn.done(it, k) }
        val name = k.maker.replaceFirstChar { it.uppercase() }
        return when {
            f.phone.backgroundOff || k.backgroundRestricted -> Row(Id.KEEPS_RUNNING, "MoshGrid stops when you close it", "Set the battery to Unrestricted",
                broken = true, fix = Fix.BATTERY_STEPS, action = "Fix")
            !KeepOn.done(KeepOn.Row.BATTERY, k) -> Row(Id.KEEPS_RUNNING, "Battery saving is on", "It can stop MoshGrid", broken = true,
                fix = Fix.BATTERY_STEPS, action = "Fix")
            maker == KeepOn.Row.AUTOSTART -> Row(Id.KEEPS_RUNNING, "Autostart may be off", "$name turns it off for new apps", broken = true,
                fix = Fix.KEEP_ON, action = "Fix")
            maker == KeepOn.Row.SLEEPING -> Row(Id.KEEPS_RUNNING, "MoshGrid may be put to sleep", "$name puts apps to sleep", broken = true,
                fix = Fix.KEEP_ON, action = "Fix")
            else -> Row(Id.KEEPS_RUNNING, "Keeps running", "In your pocket too")
        }
    }

    fun broken(rows: List<Row>): Int = rows.count { it.broken }

    /** The page's first line: board PhoneCheck "2 things to fix", board PhoneOk "Friends can reach you". */
    fun header(rows: List<Row>): String = when (val n = broken(rows)) {
        0 -> "Friends can reach you"
        else -> YouLines.phoneCheck(n)
    }
}
