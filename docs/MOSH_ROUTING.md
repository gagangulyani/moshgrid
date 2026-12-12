# How a private message picks its path

Rule from the user: **nearby friends first**. The internet is for friends who are not nearby.
This covers one-to-one text chats (`services/MessageRouter.kt`). The code is the authority;
this page says what it does.

## Paths and order

Three paths (`RoutePath`): Wi-Fi Aware, Bluetooth, internet (Nostr relay).
`PathChooser.plan` decides for one friend from a `LinkSnapshot` (`LinkQuality`), each time a
message is tried:

1. **A direct, fresh nearby link** (Wi-Fi Aware or Bluetooth): that link first, alone. The internet
   copy only goes on a later try, if no Delivered came back within 4 s (`NEARBY_CONFIRM_MS`).
   Order: fresh direct Wi-Fi Aware, fresh direct Bluetooth, internet, then any other nearby link.
2. **Otherwise** (the friend is heard only through other phones, or their direct link has been
   quiet for more than 75 s, e.g. a pocketed phone that announces every 60-300 s): any nearby
   route **and** the internet in the same try (`PathPlan.together`), same message ID. The receiver
   keeps one (see Receiver: duplicates). Order: Wi-Fi Aware, Bluetooth, internet.
3. **Our relay not answering** (`InternetHealth.relayAnswering()` false, see `RelayAnswerWatch`):
   the internet is tried **last**, never dropped, and never sent together with a nearby copy. A
   friend with no nearby route still gets the internet try.

Nothing in the list: the message waits in the outbox (see One outbox).

- **Ready**: connected, with a Noise session on that link. A friend heard only through other phones
  can be ready (their announces arrive relayed).
- **Direct**: our own radio link to the friend's phone (`PeerInfo.isDirectConnection`: a live
  Bluetooth connection mapped to their peer ID), not through other phones.
- **Fresh**: heard from within `FRESH_MS` = 75 s, inclusive (an age of exactly 75 000 ms is fresh).
  Any valid packet from the friend counts. Last-seen is the local wall clock when the packet arrived,
  so a negative age only means the clock moved backwards: that link counts as **not fresh**.
  A direct link that is not fresh is not dropped: it goes in rule 2, together with the internet.
- **Internet**: the Internet switch on the Network page is on (`MoshNetworkGate.allowsNostr()`),
  a relay is connected and the default network is validated (`InternetHealth.relayUp()`,
  `networkValidated()`), and the friend is a mutual friend with a known Nostr key. Never over Nostr
  to anyone else. "Validated" counts as true until the first network callback arrives, so a missing
  signal never blocks the internet path on its own; the relay still has to be connected.
  Relay socket down or network not validated: no internet path at all.
- If a transport refuses the message on the spot (its link dropped a moment ago), the router tries
  the next path in the same send. In rule 2, if every nearby path refuses, the internet copy goes alone.
- `UnifiedMeshService`'s other sends (read receipts, MoshGrid payloads) check freshness for Wi-Fi
  Aware only: fresh Wi-Fi Aware, then Bluetooth if ready (however long ago it was heard), then
  Wi-Fi Aware if ready.

## One outbox: retries until confirmed

Every 1:1 text message I send goes into one outbox (`Outbox`, kept by `MessageRouter`) and stays
there, under its own message ID, until the friend's phone confirms it (the first Delivered or Read)
or 24 hours pass (`Outbox.TTL_MS`). Photos, voice and files are not in it (see Not covered).

- **Never left the phone** (no path): tried on every outbox tick (2 s), and whenever peers change or
  a session comes up, so it goes as soon as a path appears.
- **Left the phone, no receipt**: tried again after the confirm window, 4 s after a nearby send
  (`NEARBY_CONFIRM_MS`), 12 s after an internet send or a try on both (`INTERNET_CONFIRM_MS`); then backing off
  15 s, 30 s, 60 s, 120 s, 240 s, then every 5 minutes (`BACKOFF_MS`). It never gives up before 24 h.
- **Same message ID on every try.** Each try takes the best path (`PathChooser.plan`, as it is now)
  not yet tried in this round, plus the internet when the plan says both at once; once every usable
  path was tried, a new round starts, so a later try may use a path again. A path the transport
  refuses on the spot falls through to the next one. A try on two paths counts as one try.
- **Try sooner** (`Outbox.trigger`): a friend newly in the mesh peer list or a Noise session coming
  up (that friend's messages), the internet turning healthy again (relay reconnected, network
  validated, our relay answering again: `InternetHealth.healthy()`), or a new network (`onAvailable`,
  `InternetHealth.networkChanges`) (everyone's). The next try is pulled forward to no sooner than
  5 s after the last send (`TRIGGER_GAP_MS`) and starts a fresh round, best path first.
- **24 h passed**: the message leaves the outbox and turns **Failed** ("Not sent"). Counter
  `dm_expired` (was `dm_gave_up`).
- A message already Delivered or Read in the stored chat (for example confirmed before a restart)
  is dropped from the outbox instead of being sent again.
- At most 100 messages per friend and 500 in all; the oldest is dropped first and turns Failed.
- **Try again** (tap a red "Not sent" message, or long-press > Try again) puts the same message, same
  ID, back in the outbox, due at once with a fresh 24 h. It never makes a new message, so the friend
  can't get it twice. A confirmed message is left alone.
- **What the sender sees** (`tickFor`, `statusLineFor` in `mosh/SendRule.kt`): a clock while nothing
  has left the phone; one grey tick once any path took it (Bluetooth, Wi-Fi or relay); two ticks
  on Delivered, blue on Read. Time alone never turns a message red. After 90 s in the outbox without
  Delivered (counted from when it was written or last tried again, `Outbox.waitingSince`) a grey
  line under the bubble says "Not delivered yet · still trying" (counter `dm_still_trying`, once per
  message). Red only for a Failed message (24 h passed, dropped for room, or refused on the spot): a
  red "!" outside the bubble and "Not sent · Tap to try again". No pop-up; long-press > Message info
  shows the times.
- **Receiver**: a 1:1 message that reached this phone more than 10 minutes after it was sent shows
  "sent 22:31 · arrived late" under it. "Sent" is the time on the copy that arrived (packet
  timestamp or Nostr rumor time, both set per copy), so a copy re-sent from the outbox carries its
  re-send time; the receive time is the app's own (`received_at`). No wire change.
- **Saved across restarts**: the outbox (message ID, chat, text, name, times, number of sends) is
  kept in the app's encrypted preferences (`SecureOutboxStore`, key `dm_outbox_v1`, `OutboxRecord`
  with fixed `@SerializedName` names). After a restart every saved message is due at once. The
  router starts with the mesh service, so this does not wait for the chat screen.
  Panic wipe and "Erase everything" delete it. Deleting a chat, or a message "for me", stops its tries.
- **Upgrade from 1.7.x** (no outbox then, `OrphanSends`): on the first outbox tick and then once a
  minute, my 1:1 text messages still at Sending or Sent with no outbox entry and older than 2 min go
  back in the outbox under the same ID (fresh 24 h), so they retry and get the "still trying" line;
  older than 24 h they turn Failed ("Not sent · Tap to try again") instead. Photos, voice notes,
  deleted messages and geohash DMs are left alone. Counter `dm_orphan_requeued`.
- Timers use the wall clock (the outbox outlives a reboot). "Turn off MoshGrid" (`TurnOff`) keeps
  the outbox on disk and runs nothing while off; Turn on moves every saved deadline by the time spent
  off (`MessageRouter.extendSavedDeadlines`, before the router starts), so time off does not count
  against the 24 h.
- Counters (names only, no IDs): `dm_sent_<path>` per copy, `dm_sent_both` per try that went on a
  nearby path and the internet at once, `dm_delivered_10s|30s|2m|late`
  (time from the first send to the receipt), `dm_expired`.

## Receiver: duplicates

Retries can deliver the same message more than once (say, Bluetooth was slow and the internet copy
also arrived, or rule 2 sent both at once). The receiver keeps one: `AppStateStore` drops any
private message whose ID it has already seen, whichever chat ID the copy was filed under (mesh peer
ID over Bluetooth, Noise key over the internet). The sender's ticks follow the first receipt.

A copy that arrives after the receiver deleted the chat does not bring it back: the deleted IDs stay
in `AppStateStore`'s seen IDs, and the conversation database keeps them as tombstones
(`deleted_private_messages`), which refuse the ID after a restart too. Over Bluetooth every copy is
acked; over the internet every copy is acked too, at most once a minute per message ID
(`DeliveryAckGate`, in memory), so a lost ack only costs the sender one more try.

## Status

- Handed to the relay: marked **Sent** at once, since no mesh receipt will come. This never
  downgrades a message already Delivered or Read.

## Handshakes

- Friend in range but no Noise session yet, with messages in the outbox: the router starts a
  handshake and retries it with backoff 5 s, 15 s, 30 s, 60 s (then every 60 s). A new message or
  the friend reappearing retries at once; an established session clears the backoff.

- **A message with no session to open it** (1.8). After a friend drops out of range we remove their
  session (`PEER_DISCONNECT_GRACE_MS`), while their phone may keep its own. What they then send can't be
  opened, so we ask for a new session at once, and their router resends what is waiting when it is up
  (about 5-6 s in all on two emulators; before, 27-75 s or more). Encrypted packets are not signed, so we ask
  only for peers with a verified announcement, at most once per 10 s per peer across Bluetooth and Wi-Fi
  Aware (`CrossTransportNoise.tryAskForSession`); for those 10 s, other packets that can't be opened (still
  sealed with the old session) are ignored and don't count toward a reset. Three failures in a row with a
  session up still reset it.
- **Bluetooth off when the app starts** (1.8): Android has no scanner or advertiser then, so both are
  looked up again until there is one, and the mesh starts when the radio comes on.

## Network page

Each friend shows the first path a message would take now: "nearby (Wi-Fi Aware)", "nearby (Bluetooth)",
"over internet" or "waiting for a path" (`PathLabels`). A friend in rule 2 shows the nearby path,
though the internet copy goes at the same time.

## Delete for everyone (1.8)

`MESSAGE_DELETE` (0x53) is a private payload of its own (its own id, the target id inside), sent by the
router from a small capped queue (`DeleteOutbox`), on Bluetooth and the internet in each try, retried
until the friend's `DELIVERED` for the delete's id: 15 s up to hourly, at most 20 tries, never past 24 h.
A message deleted for everyone leaves the outbox. Full rules: `MOSH_DELETE.md`.

## Unchanged

- Help, Help cancel and meeting points still go on every path at once (`mosh/MoshSender.kt`);
  receivers apply duplicates once.
- Geohash (location channel) private messages go straight to Nostr.
- Read receipts: nearby if a session is up, else internet.

## Bluetooth links: signal cutoff, "At a gig" and wake on contact

- **Signal cutoff.** In the saver modes the scanner ignores adverts weaker than -75 dBm (power saver,
  e.g. app in the background) or -65 dBm (critical battery); -85/-95 in the foreground
  (`PowerManager.getRSSIThreshold`). **A friend is never ignored for a weak signal** (1.8): an advert
  whose peer ID (scan response) belongs to a friend, verified or waiting for them, is connected at any
  strength (`mesh/SignalCutoff.kt`). Friend IDs are re-read at most every 10 s. Costs no battery: the
  scan runs anyway. The link cap (8) still applies; friends get no reserved slot yet.
- **At a gig** (switch on Find and Network, off by default). While on, Bluetooth runs one filtered scan
  that never pauses (also in the background, where it was 1 s per 30-60 s) and announces every 20 s
  (was 30 s in the foreground, 60-300 s in the background). Scan mode, advertising, Wi-Fi Aware, relay
  odds and the internet stay as they were. It ends by itself 4 hours after it was turned on, or at 15%
  battery (it can't be turned on at 15% or less). The end time is saved (`moshgrid_at_a_gig`), so an app
  restart keeps it; Turn off, Erase everything and the panic wipe end it. Copy: "At a gig until 02:00 /
  Finds friends faster. Uses more battery." No battery figure until it is measured on real phones.
- Counters (names only): `gig_on`, `gig_off` (by hand or Turn off), `gig_ended_time`,
  `gig_ended_battery`, `ble_friend_below_cutoff` (a connection started to a friend whose advert was
  under the cutoff).
- **Wake on contact** (1.8, `mesh/WakeBoostPolicy.kt`). When a friend with no direct link to us is heard,
  Bluetooth scans without pauses for 60 s (the same schedule as At a gig: scan mode, advertising, signal
  cutoff for strangers and announce interval unchanged) and announces once at the start, so the friend's
  phone hears it relayed and boosts too. Heard = their advert in a scan (the scanner then connects as
  usual, at any strength) or a packet of theirs relayed by other phones. One boost at a time for everyone
  (a friend heard during it is covered by it); each friend at most once per 3 minutes; at most 10 boosts
  an hour (10 minutes of extra scanning). No boost while MoshGrid is turned off, at a gig (it already
  scans without pauses) or at 10% battery or less. In memory only; nothing is saved.
  Android throttles an app that starts more than 5 scans in 30 s (AOSP; the scanner keeps starts 6.5 s
  apart). A boost costs at most one start (paused to continuous; going back resumes the cycle from a
  running scan) and boosts are at least 60 s apart, so it adds at most one start to any 30 s.
  Counters (names only): `wake_boost_advert`, `wake_boost_packet` (a boost started, by trigger),
  `wake_boost_capped` (refused by the hourly cap), `wake_linked` (a friend heard during a boost got a
  direct link before it ended). Debug hook `power`: `wake_on`, `wake_left_ms`, `wake_starts`.

## Not covered (follow-ups)

- **Group chats** keep their own routing (`GroupStore`).
- **Photos and voice over the internet** are not part of the race; media keeps its own rules
  (`MOSH_MEDIA.md`).
- **Friend-priority link slots, crowd relay rules** (W2.3): not built; at the cap of 8 links a friend's
  advert is still not connected, boost or not.
