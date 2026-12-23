# Keeping MoshGrid running

MoshGrid is only useful while it runs: a phone where it stopped can't be found, can't pass messages on, and doesn't
hear a friend's Alert. No Android app can make itself impossible to stop. The person, Android and the phone maker's
battery software can all stop it. MoshGrid makes stopping rare, restarts where Android allows, and says when it happened.

## Android (1.8.2)

1. **Foreground service.** The mesh runs in a foreground service (types connectedDevice and, when allowed, location)
   with a permanent notification. Started at set-up, after a reboot and after an update.
   Don't add the dataSync type to the start call: Android 15 limits it to 6 hours and forbids it at boot.
2. **Set-up step "Keep MoshGrid on in your pocket"** (`mosh/KeepOn.kt`, `ui/mosh/KeepOnUi.kt`). Set-up can't finish until:
   - battery is Unrestricted (and not Restricted),
   - the maker's own switch is on: Autostart on Xiaomi, Redmi, Poco, Oppo, Realme, Vivo, iQOO and OnePlus, or
     MoshGrid is off Samsung's Sleeping and Deep sleeping apps lists,
   - Android's "Pause app activity if unused" is off.
   Android can read the first and the last. The maker switches it can't, so the person says when they're done. After
   tapping Fix, a row the phone doesn't offer can be passed ("My phone doesn't allow this", "I can't find it"),
   which is logged as `keep_on_passed_<row>`. People who set up before 1.8.2 see the same rows once, in a dialog at their
   first launch after updating, if any row is left (`prefs.keepOnAsked`); "Later" closes it for good.
3. **Restart check** (`mosh/Watchdog.kt`). An alarm every 15 minutes, also while the phone sleeps
   (`setAndAllowWhileIdle`; in Doze Android may space it out). It is armed at app start, boot and service start, and
   re-arms itself. It tries to start the service when set-up is done, MoshGrid isn't turned off and the service isn't
   running. Android 12+ only lets an app start a foreground service from the background with an exemption; battery
   Unrestricted is that exemption (Android 8-11 need none). When Android refuses, the person gets "MoshGrid is off"
   (below), and once the stop is 15 minutes or longer the checks stop until MoshGrid starts again, so a phone that
   can't be helped isn't woken every 15 minutes.
   - A start from the background never gets location (a while-in-use permission). The service then posts
     "Tap to keep sharing your location"; tapping a notification is allowed to start it with location.
   - Force stop (and some makers' "clean up" or swipe-away) cancels the alarm too. Nothing can restart MoshGrid then
     until it is opened.
4. **"MoshGrid was off for 2 h"** (`mosh/Notices.kt`). The service writes a heartbeat every minute. On the next start
   a gap of more than 3 minutes is a stop: its cause comes from the first exit record after the last beat, a reboot
   or install after the last beat counts as a restart or update. Each stop is saved once
   (`diagnostics/last_stop`) so the 15-minute wake-ups don't report it again. Stops caused by battery saving, force
   stop or an unknown reason of 15 minutes or more show in the bell for a day. Tapping opens the same rows as set-up.
5. **Phone notification about a stop** (`mosh/StopAlert.kt`), once per stop and only while MoshGrid isn't on screen,
   so the person knows without opening the app:
   - "MoshGrid was off for 2 h" when the service comes back by itself (posted from the service start). Tapping opens
     the same rows.
   - "MoshGrid is off" when the restart check finds the service down and can't start it (battery not Unrestricted).
     Tapping starts the service from the notification, which Android allows from the background, location included.
   Only right after the stop (within 10 minutes of it ending, or while it lasts), never hours later. Opening MoshGrid
   clears it; the bell has the same stop.

### Not done yet
- **Waking a phone from far away** with Google's push service (Firebase), so a friend's "Looking for you", Ring or
  Help reaches a phone where MoshGrid stopped. It would carry no content, always end in a visible notification
  (Android lowers the priority of wake messages that don't), only come from friends the person approved, and be
  rate limited. It needs a Firebase project and a small service next to the relay.

## iPhone (no iOS app yet)

An iOS app would need a different approach; this is what Apple allows today.
- **No long-running background service.** An app can ask to be woken for Bluetooth events (background modes
  `bluetooth-central` and `bluetooth-peripheral`) and to be relaunched by state restoration. After the person swipes
  the app away, iOS doesn't relaunch it for Bluetooth.
- **Bluetooth across platforms breaks in the background.** A backgrounded iPhone advertises its service only in
  Apple's "overflow area", which only iPhones scanning for that service can see. Android phones won't find a
  backgrounded iPhone; iPhones find each other. Scanning in the background is slower and coalesced.
- **Silent pushes are rationed.** Background (content-available) pushes are low priority, throttled to a few an
  hour, limited by a daily power budget, and not delivered after the app was swiped away.
- **Visible pushes work.** A push with an alert and a Notification Service Extension can run code for up to
  30 seconds (decrypt, write "Priya is looking for you"), also after the app was swiped away. It can't keep
  Bluetooth or location running; the person opens the app.
- **Location wake-ups** (region monitoring, significant changes) relaunched apps in older iOS versions; developers
  report iOS 26 no longer does so after a swipe-away. Treat as unreliable.
- **Notifications:** Time Sensitive breaks through Focus. Critical Alerts (sound on silent) need a special Apple
  entitlement, granted for health and safety uses; worth applying for, for Help.

What an iOS version would need: the mesh protocol over Core Bluetooth with state restoration; Apple push (APNs)
with a Notification Service Extension for "looking for you", Ring and Help; the same relay; and clear expectations
in the app that finding works while MoshGrid is open or just opened from a notification.

## Sources
- Android: https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start
- Android: https://developer.android.com/topic/performance/appstandby
- Android: https://developer.android.com/reference/android/app/ApplicationExitInfo
- Firebase: https://firebase.google.com/docs/cloud-messaging/android-message-priority
- Makers: https://dontkillmyapp.com/
- Apple: https://developer.apple.com/library/archive/documentation/NetworkingInternetWeb/Conceptual/CoreBluetooth_concepts/CoreBluetoothBackgroundProcessingForIOSApps/PerformingTasksWhileYourAppIsInTheBackground.html
- Apple: https://developer.apple.com/documentation/usernotifications/pushing-background-updates-to-your-app
- Apple: https://developer.apple.com/documentation/usernotifications/unnotificationserviceextension/didreceive(_:withcontenthandler:)
