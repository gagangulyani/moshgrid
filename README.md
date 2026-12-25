# MoshGrid

Find your friends in the crowd, even when the phone network dies.

At a big gig, thousands of phones choke the network and your group scatters. MoshGrid lets the friends you came with see where each other are, message each other and call for help, phone to phone over Bluetooth when there is no signal, and over the internet whenever there is some.

**Download for Android:** https://moshgrid.vercel.app (Android 8 and newer, free, no account)

<table>
  <tr>
    <td><img src="website/img/help_hold.webp" alt="Ask for help: hold the red button for three seconds" width="200"/></td>
    <td><img src="website/img/help_alert.webp" alt="A friend's phone after a call for help: a dotted arrow and the distance counting down as they walk to you" width="200"/></td>
    <td><img src="website/img/compass.webp" alt="The Find compass: a sweep turns and friends are placed around you by direction and distance" width="200"/></td>
    <td><img src="website/img/group.webp" alt="A group chat: a message goes from sent to delivered to read, and a friend replies" width="200"/></td>
  </tr>
  <tr>
    <td>Hold Help for 3 seconds</td>
    <td>Friends get an arrow to you</td>
    <td>See everyone around you</td>
    <td>Group chats, no signal needed</td>
  </tr>
</table>

## What it does

- **Find.** A compass shows your friends around you by direction and distance, turning with your phone. Tap someone for a big arrow and how far away they are. A group's Find shows the whole group on one compass. Tap a face for the arrow and Tell Jo I'm coming; the map is one button away, and you can see a friend's battery level. Festival venue maps ship inside the app, so they work with no data at all; elsewhere, with internet on, a street map comes from OpenFreeMap. Save the street map of any place, or a whole city, beforehand (You, Offline maps) and it draws with no signal, even with MoshGrid's internet switched off. See [docs/MOSH_MAPS.md](docs/MOSH_MAPS.md).
- **Help.** Hold the Help button for three seconds and your location goes to every friend, then add what to look for, like "red cap, near the sound desk". It keeps resending until you stop it, and shows whose phone has it and who is on the way. After 24 hours it ends, and friends are told it ended, not that you're OK. Friends get an alarm-style call for help, which can sound through Do Not Disturb if they allow it.
- **Meeting points.** Tap Meet me here, pick what the spot is near or another spot on the map, and your friends get it (sent from a group, only that group). It ends after 12 hours. Every phone that has it keeps passing it on for a while, so friends who were out of range get it when they come back.
- **Friends-only chat and groups.** Message the people you scanned, nobody else, one to one or in groups of up to 12. Ticks show who has your message and who read it; long-press one and open Message info to see each person. A text message that hasn't arrived keeps retrying by itself, for 24 hours to a friend and 12 hours in a group. Send a friend photos and voice notes, reply, mute a chat, clear or delete it, and delete your own text messages for everyone ([docs/MOSH_DELETE.md](docs/MOSH_DELETE.md)).
- **Adding friends.** Scan each other's QR code in person, or send an invite link in any chat app. Nobody is added until you accept their request, a link works for at least 6 days and renews itself. Only friends can see your location or message you.
- **Share your socials.** Swap socials, on the Add a friend page (New, on Chats), shows a code with links to your Instagram, Spotify or any profile you add, for people you meet at the gig. Any phone camera opens it as a web page, so they don't need MoshGrid. It holds only the links you tick, never your location or a way to message you. Scan other people's codes there too and save them to People I met. The Quick Settings tile "My socials" shows your code even from the lock screen. See [docs/MOSH_SOCIALS.md](docs/MOSH_SOCIALS.md).
- **Profile photos.** Add a photo and your friends see it on the compass, in chats and in groups. It goes only to friends, encrypted like your messages.
- **Stays up to date.** MoshGrid checks moshgrid.vercel.app for new versions, verifies the download is signed with the MoshGrid key, and installs it by itself once you haven't opened MoshGrid for an hour, never while a Help, a search or a ring is on. It downloads early on Wi-Fi. Android asks you to confirm when it needs to. To update straight away, tap Check for updates in You, Help and about, then Update. The bell on Chats lists anything that needs you.
- **Problems get reported.** Crash reports (off until you say yes in You, Settings, Send us) also cover things that quietly fail, like a button that does nothing, so they can be fixed. They carry no location, messages, names, friends or phone ID; the error server keeps the sending address with its last part removed, for 30 days. Report a problem, in You, Help and about, sends a note you write. If MoshGrid crashes, it shows where it broke on the next open, with a Copy button, and sends nothing unless you do.
- **Help improve MoshGrid (off until you say yes, in You, Settings, Send us).** Keeps a coarse line about each Find search (found or not, how long, how close the signal got) and, from 1.7.6, sends them to MoshGrid's own server a few hours later. The server stores those words and the date only, never the IP address, and deletes them after 180 days. Its code is in `server/improve`.
- **Phone check.** In You: see whether MoshGrid is reaching a relay or only Bluetooth right now, what needs fixing (Bluetooth, location, notifications), and switch Bluetooth or the internet off. If the internet looks connected but nothing gets through, it says so.
- **At a gig.** No switch: Bluetooth looks for friends all the time while Find is open, while your Help is on, or when a friend's Help or a meet-up is near you, and stops 10 minutes after. At most 4 hours a day, never at 15% battery or less.
- **Looking for.** When a friend goes quiet, turn on Looking for, and your phone rings like a call when their phone is heard again, also with MoshGrid in the background. You can also be told when a friend is nearby.
- **Runs in the background, or turns off.** MoshGrid keeps running with the screen off (an ongoing notification shows it), and starts again after a restart or an update, so friends can find you and your Help gets through. To stop it, use Turn off MoshGrid (You, the ⋮ menu on Chats, or Turn off on the notification): Bluetooth, the relays and the notification stop, and nothing starts again, not after a restart or an update, until you open MoshGrid and tap Turn on. While it's off, friends can't reach you; messages you'd already sent pick up where they left off, the time off not counted against their 24 hours.

## How it gets messages through

When a friend's phone is in Bluetooth range, messages go there first, even if the internet looks connected. Every MoshGrid phone also passes messages on to the next one, so a message can hop across the crowd to a friend out of direct range. When a friend isn't close by and your phone has internet, messages also go through Nostr relays (MoshGrid's own relay plus four public ones), end-to-end encrypted, so the relays cannot read them. Relays see a phone's IP address and a random app key, not names or numbers. Sharing your location and using the internet can each be turned off in settings.

Honest limits: Bluetooth reaches roughly across a large room between two phones, it works best when there are other MoshGrid phones in between, iPhone isn't supported yet, and MoshGrid is not an emergency service. In danger, find venue staff or call 112.

## MoshGrid and bitchat

MoshGrid is a fork of [bitchat-android](https://github.com/permissionlesstech/bitchat-android). We didn't build the mesh: the Bluetooth mesh, the Noise encryption and the Nostr transport all come from bitchat, and they are most of the code in this repository. bitchat's authors deserve the credit for that part.

The app built on top of it is a different product:

| | bitchat | MoshGrid |
|---|---|---|
| Who you talk to | Anyone nearby, often strangers, in public rooms and location channels | Only friends you added, by scanning a code or an invite link |
| What it's for | Open, anonymous chat | Finding your group at a gig and getting help |
| Main screen | Chat | Chats, with Find and You one tap away |
| Getting help | Not a feature | Hold-to-send Help that keeps resending and shows whose phone has it and who is on the way |
| Location | Coarse location channels shared with everyone in them | Your exact spot, shared only with your friends |

What MoshGrid adds: Find with offline venue and saved street maps, friend location sharing, calls for help with retries and proof of delivery, Looking for, meeting points, friends by QR scan or invite link, profile photos, groups, self-updates, a three-tab interface (Chats, Find, You), and battery guidance for keeping the app running all show (the `mosh` and `ui/mosh` packages).

What MoshGrid hides or removes from bitchat: public mesh chat, location channels and the globe, Cashu payments and Tor. Phones still relay other MoshGrid phones' encrypted packets, so everyone in the crowd helps carry messages.

## Build

Requires JDK 21 and the Android SDK versions in `gradle/libs.versions.toml`.

```sh
./gradlew :app:assembleDebug
./gradlew testDebugUnitTest
```

Protocol specs for MoshGrid's own payloads are the `docs/MOSH_*.md` files; start with `docs/MOSH_ROUTING.md` for how a message picks its path. Two-phone end-to-end tests (two emulators and a local relay, never public relays): `tools/release_gate/mosh_e2e.py`.

Release builds are signed with a key that is not in this repository. Crash and failure reporting is off unless you build with `-PsentryDsn=...`, and in the app it is off until the user says yes in You, Settings, Send us, and can be turned off any time. Debug builds report under the `debug` environment. Privacy policy: https://moshgrid.vercel.app/privacy. Terms: https://moshgrid.vercel.app/terms. See `AGENTS.md` for project conventions and `docs/` for protocol specs and the release guide.

## Verify a download

The website lists the SHA-256 of each APK and of the signing certificate. Compare them with:

```sh
shasum -a 256 MoshGrid-1.9.0.apk
apksigner verify --print-certs MoshGrid-1.9.0.apk
```

## Made by

Gagan Deep Singh, product engineer and indie hacker in Noida. Contact: gagangulyanig@gmail.com · [LinkedIn](https://www.linkedin.com/in/gagan-gulyani) · [X](https://x.com/GaganGulyani) · [Instagram](https://www.instagram.com/life_of_gulyani). Security issues: see [SECURITY.md](SECURITY.md).

## Licence

MoshGrid is free software under the GNU General Public License v3, the same licence as bitchat-android. See `LICENSE.md` and `NOTICE`.
