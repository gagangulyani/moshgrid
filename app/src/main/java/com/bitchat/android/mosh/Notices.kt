package com.bitchat.android.mosh

/**
 * 1.8.1: everything that needs the person, in one list. The banners and the Notifications page both draw it, so they
 * can't disagree. Pure, so it can be tested.
 */
object Notices {
    enum class Id { MY_ALERT, FRIENDS_ALERT, REQUESTS, UPDATE, NOT_ALLOWED, NOTIFICATIONS_OFF, BLUETOOTH_OFF, LOCATION_OFF, FULL_SCREEN_OFF, BACKGROUND_OFF, BATTERY, UNUSED_APP, STOPPED }
    enum class Level { HELP, WARN, INFO }

    /**
     * [hideKeys] empty: the banner can't be closed, because hiding it would hide that friends can't reach you.
     * Closing hides the banner until it has a new key (another version, another request); the page still lists it.
     * [peer]: the friend, when it is about one.
     */
    data class Notice(val id: Id, val title: String, val line: String?, val level: Level, val action: String,
                      val hideKeys: Set<String> = emptySet(), val peer: String? = null)

    /** [away]: how far they are ("64 m"), null when unknown; [noPlace]: no place came with their Help. */
    data class FriendAlert(val peerID: String, val name: String, val raisedAtMs: Long, val note: String, val alertId: String = "",
                           val away: String? = null, val noPlace: Boolean = false) {
        /** By alert, not by time: it repeats every minute or two, and a closed banner must stay closed. */
        val hideKey get() = "alert:$peerID@$alertId"
    }

    data class Facts(
        val myAlertOn: Boolean = false,
        val alerts: List<FriendAlert> = emptyList(),
        /** Friend requests waiting: id to name. */
        val requests: List<Pair<String, String>> = emptyList(),
        val update: MoshUpdater.State = MoshUpdater.State.Idle,
        val canNotify: Boolean = true,
        /** Android lets MoshGrid use Bluetooth / the precise location. */
        val bluetoothAllowed: Boolean = true,
        val locationAllowed: Boolean = true,
        val bluetoothOn: Boolean = true,
        val locationOn: Boolean = true,
        val canFullScreen: Boolean = true,
        /** Android's "Restricted" battery setting: nothing runs once MoshGrid is closed. */
        val backgroundOff: Boolean = false,
        /** Not let off battery saving, so Android may pause MoshGrid while the phone lies still. */
        val batteryLimited: Boolean = false,
        /** Android takes the permissions back if MoshGrid isn't opened for a few months. */
        val losesPermissions: Boolean = false,
        /** The last time MoshGrid was stopped or frozen, if any. */
        val stop: com.bitchat.android.mosh.monitor.StopLog.Stop? = null,
        val nowMs: Long = 0L,
    )

    /** Worth fixing once, nothing is broken now: in the bell and its page, never as a banner over the chats. */
    private val QUIET = setOf(Id.BATTERY, Id.UNUSED_APP)

    /** What puts the dot on the bell. The quiet ones stop once the page was looked at: [seen]. A default most phones have never does. */
    fun dot(notices: List<Notice>, seen: Boolean): List<Notice> = notices.filter { it.id != Id.UNUSED_APP && !(seen && it.id in QUIET) }

    /** What the banners show: everything that isn't in [hidden]. An alert hides on its own, not with the others. */
    fun banners(f: Facts, hidden: Set<String>): List<Notice> = of(f.copy(alerts = f.alerts.filter { it.hideKey !in hidden }))
        .filter { it.id !in QUIET && (it.hideKeys.isEmpty() || !hidden.containsAll(it.hideKeys)) }

    fun of(f: Facts): List<Notice> = buildList {
        if (f.myAlertOn) add(Notice(Id.MY_ALERT, "Help is on", "Friends are told again every minute or two.", Level.HELP, "Open"))
        if (f.alerts.isNotEmpty()) add(friendsAlert(f.alerts, f.nowMs))
        if (!f.canNotify) add(Notice(Id.NOTIFICATIONS_OFF, "Notifications are off",
            "You won't hear friends' calls for help or rings while MoshGrid is closed.", Level.WARN, "Turn on"))
        // One banner for what Android was not allowed, naming what breaks. The phone's own switches are another matter.
        if (!f.bluetoothAllowed || !f.locationAllowed) add(when {
            f.locationAllowed -> Notice(Id.NOT_ALLOWED, "Bluetooth isn't allowed", "Friends nearby can't reach you without signal.", Level.WARN, "Allow")
            f.bluetoothAllowed -> Notice(Id.NOT_ALLOWED, "Precise location isn't allowed", "Android needs it for Bluetooth too. Until then nothing works without signal, and friends can't find you.", Level.WARN, "Allow")
            else -> Notice(Id.NOT_ALLOWED, "Bluetooth and location aren't allowed", "Friends can't find you, and can't reach you without signal.", Level.WARN, "Allow")
        })
        if (!f.bluetoothOn && f.bluetoothAllowed) add(Notice(Id.BLUETOOTH_OFF, "Bluetooth is off", "Friends nearby can't reach you, or you them.", Level.WARN, "Turn on"))
        if (!f.locationOn && f.locationAllowed) add(Notice(Id.LOCATION_OFF, "Location is off", "Friends can't see you, and Help can't say where you are.", Level.WARN, "Turn on"))
        if (f.backgroundOff) add(Notice(Id.BACKGROUND_OFF, "MoshGrid stops when you close it",
            "Your phone's battery setting blocks it. Set it to Unrestricted, or friends' calls for help won't reach you.", Level.WARN, "Fix"))
        stopped(f)?.let(::add)
        if (f.requests.isNotEmpty()) add(Notice(Id.REQUESTS,
            if (f.requests.size == 1) "${f.requests[0].second} wants to add you" else "${f.requests.size} friend requests",
            f.requests.joinToString { it.second }.takeIf { f.requests.size > 1 }, Level.INFO, "View",
            hideKeys = f.requests.map { "request:" + it.first }.toSet()))
        update(f.update)?.let(::add)
        // Only when notifications work at all: otherwise the row above says it.
        if (f.canNotify && !f.canFullScreen) add(Notice(Id.FULL_SCREEN_OFF, "Full-screen calls are off",
            "Friends' rings and calls for help won't show on your lock screen.", Level.WARN, "Turn on", hideKeys = setOf("full_screen")))
        // "Restricted" is the bigger problem and has its own notice.
        if (f.batteryLimited && !f.backgroundOff) add(Notice(Id.BATTERY, "Battery saving can stop MoshGrid",
            "Let it keep running, so calls for help and rings reach you in your pocket.", Level.WARN, "Allow"))
        if (f.losesPermissions) add(Notice(Id.UNUSED_APP, "Keep MoshGrid ready between gigs",
            "Android takes permissions away from apps you don't open for months. Turn off the switch about unused apps.", Level.INFO, "Fix"))
    }

    /** Long enough that friends will have looked for this phone. */
    const val STOP_MINUTES = 15L

    /**
     * 1.8.2: "MoshGrid was off for 2 h", once per stop, for a day. Only stops the phone's settings can prevent (battery,
     * force stop, unknown); restarts and updates aren't, and our own crashes are reported to us instead.
     */
    private fun stopped(f: Facts): Notice? {
        val s = f.stop ?: return null
        if (!StopAlert.worth(s, f.nowMs)) return null
        return Notice(Id.STOPPED, "MoshGrid was off for ${StopAlert.duration(s.minutes)}", "Friends couldn't find you then. Keep it on in your pocket.",
            Level.WARN, "Fix", hideKeys = setOf("stop:${s.lastBeatMs}"))
    }

    private fun friendsAlert(alerts: List<FriendAlert>, nowMs: Long): Notice {
        val names = alerts.joinToString { it.name }
        // Help is never cleared by time: a phone that stops sending may be the emergency. Show the age instead.
        val newest = alerts.maxBy { it.raisedAtMs }
        val mins = (nowMs - newest.raisedAtMs).coerceAtLeast(0) / 60_000
        val line = helpLine(newest.away, newest.noPlace, newest.note, mins)
        val keys = alerts.map { it.hideKey }.toSet()
        return if (alerts.size > 1) Notice(Id.FRIENDS_ALERT, "${alerts.size} friends need help", names, Level.HELP, "See all", keys)
        else Notice(Id.FRIENDS_ALERT, "$names needs help", line, Level.HELP, "Find", keys, alerts[0].peerID)
    }

    /** A friend's Help in one line (boards ChatsHelp, HelpTwo): "64 m · red cap", and how old once it is 3 min. */
    fun helpLine(away: String?, noPlace: Boolean, note: String, minsAgo: Long): String? = listOfNotNull(
        if (noPlace) "No place came with it" else away,
        note.trim().takeIf { it.isNotEmpty() }?.replaceFirstChar { it.lowercase() },
        when { minsAgo < 3 -> null; minsAgo < 60 -> "$minsAgo min ago"; else -> "${minsAgo / 60} h ago" },
    ).joinToString(" · ").ifEmpty { null }

    /** Every action opens the Update page, which shows what is going on. */
    private fun update(s: MoshUpdater.State): Notice? {
        fun n(title: String, line: String, action: String, u: AvailableUpdate, level: Level = Level.INFO) =
            Notice(Id.UPDATE, title, line, level, action, hideKeys = setOf("update:${u.versionCode}:${s.javaClass.simpleName}"))
        return when (s) {
            MoshUpdater.State.Idle -> null
            is MoshUpdater.State.Available -> n("MoshGrid ${s.update.versionName} is out", "Fixes and new things. Takes a minute.", "View", s.update)
            is MoshUpdater.State.Downloading -> n("Downloading MoshGrid ${s.update.versionName}", "${s.percent}% · you can keep using MoshGrid", "View", s.update)
            is MoshUpdater.State.Ready -> n("MoshGrid ${s.update.versionName} is ready", "Downloaded. Tap View to install it.", "View", s.update)
            is MoshUpdater.State.Installing -> n("Installing MoshGrid ${s.update.versionName}", "MoshGrid closes when it's done.", "View", s.update)
            is MoshUpdater.State.NeedsConfirm -> n("Finish updating MoshGrid", "Android is waiting for your OK.", "View", s.update, Level.WARN)
            is MoshUpdater.State.Failed -> n("Update didn't finish", s.reason, "View", s.update, Level.WARN)
        }
    }
}

/** 1.8.1: what the Update page says in each state. [button] null: nothing to press right now. */
object UpdateCopy {
    enum class Do { CHECK, START, START_ANYWAY, CONFIRM }
    data class Screen(val title: String, val line: String, val button: Pair<String, Do>?)

    /** [confirms]: this Android asks the person to tap Install (older than Android 12). */
    fun of(state: MoshUpdater.State, check: MoshUpdater.Check, alertLive: Boolean, confirms: Boolean): Screen = when (state) {
        is MoshUpdater.State.Available -> Screen("MoshGrid ${state.update.versionName} is out",
            if (confirms) "It downloads, then Android asks you to tap Install. Your friends and chats stay."
            else "It downloads and installs by itself. MoshGrid closes for a moment; open it again after. Your friends and chats stay.",
            "Update" to Do.START)
        is MoshUpdater.State.Downloading -> Screen("Downloading ${state.update.versionName}",
            "You can keep using MoshGrid while it downloads.", null)
        is MoshUpdater.State.Ready -> if (alertLive) Screen("${state.update.versionName} is ready to install",
            "Help is on, so MoshGrid is waiting. Installing closes MoshGrid for a moment, and calls for help can't arrive during that time.",
            "Install anyway" to Do.START_ANYWAY)
        else Screen("${state.update.versionName} is ready to install", if (confirms) "Android asks you to tap Install. Your friends and chats stay." else
            "It installs by itself after an hour without using MoshGrid. Or install it now: MoshGrid closes, then open it again.",
            "Install now" to Do.START)
        is MoshUpdater.State.Installing -> Screen("Installing ${state.update.versionName}",
            "MoshGrid closes when it's done. Open it again after.", null)
        is MoshUpdater.State.NeedsConfirm -> Screen("Android needs your OK",
            "Tap Continue, then tap Update or Install on Android's screen.", "Continue" to Do.CONFIRM)
        is MoshUpdater.State.Failed -> Screen("The update didn't finish", state.reason, "Try again" to Do.START)
        MoshUpdater.State.Idle -> when (check) {
            MoshUpdater.Check.Checking -> Screen("Checking for updates", "This takes a few seconds.", null)
            MoshUpdater.Check.UpToDate -> Screen("You have the newest version", "MoshGrid also checks by itself every few hours.", "Check again" to Do.CHECK)
            is MoshUpdater.Check.Error -> Screen("Couldn't check for updates", check.reason, "Try again" to Do.CHECK)
            MoshUpdater.Check.None -> Screen("Check for updates", "MoshGrid also checks by itself every few hours.", "Check now" to Do.CHECK)
        }
    }
}
