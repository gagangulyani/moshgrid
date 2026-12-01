# How a private message picks its path

Rule from the user: **nearby friends first**. The internet is for friends who are not nearby.
This covers one-to-one text chats (`services/MessageRouter.kt`). The code is the authority;
this page says what it does.

## Paths and order

Three paths (`RoutePath`): Wi-Fi Aware, Bluetooth, internet (Nostr relay).
`PathChooser.order` ranks them for one friend from a `LinkSnapshot` (`LinkQuality`):

1. Wi-Fi Aware, if ready and fresh
2. Bluetooth, if ready and fresh
3. Internet, if allowed and healthy
4. Wi-Fi Aware, if ready but stale
5. Bluetooth, if ready but stale

Nothing in the list: the message waits in the outbox (see Queue).

- **Ready**: connected, with a Noise session on that link.
- **Fresh**: heard from within `FRESH_MS` = 75 s, inclusive (an age of exactly 75 000 ms is fresh).
  Last-seen is the local wall clock when the packet arrived, so a negative age only means the clock
  moved backwards: that link counts as **stale**, not fresh (the race still covers delivery).
- **Internet**: the Internet switch on the Network page is on (`MoshNetworkGate.allowsNostr()`),
  a relay is connected and the default network is validated (`InternetHealth.healthy()`), and the
  friend is a mutual friend with a known Nostr key. Never over Nostr to anyone else.
  "Validated" counts as true until the first network callback arrives, so a missing signal never
  blocks the internet path on its own; the relay still has to be connected.
- A stale nearby link still gets a turn, after the internet, so a friend with no internet can be
  reached over a link that has gone quiet but not dropped.
- If a transport refuses the message on the spot (its link dropped a moment ago), the router tries
  the next path in the same send.
- `UnifiedMeshService`'s other sends (read receipts, MoshGrid payloads) check freshness for Wi-Fi
  Aware only: fresh Wi-Fi Aware, then Bluetooth if ready (however long ago it was heard), then
  Wi-Fi Aware if ready.

## Fallback race

Every sent message is watched (`DeliveryWatch`) until the friend's phone confirms it
(the first Delivered or Read).

- Confirm window: 6 s after a nearby send (`NEARBY_CONFIRM_MS`), 12 s after an internet send
  (`INTERNET_CONFIRM_MS`). The check runs on the outbox tick every 2 s, so in practice 6–8 s and 12–14 s.
- No confirmation in time: the same message, **same message ID**, goes out once on the best path
  not yet tried. **One copy per path**, at most three copies in all.
- Next untried path not usable right now (no relay, no friend nearby): the message stays watched and
  is re-checked every tick. It does not give up while a path is still untried.
- **Give up** only when all three paths (Wi-Fi Aware, Bluetooth and internet) have been tried, or after
  `WATCH_TTL_MS` = 10 minutes, whichever is first.
  So a message that went over Bluetooth and then the internet is not given up: it stays watched,
  re-checked every tick with no re-send, until the 10 minutes run out, and it gets one Wi-Fi Aware
  try if that path appears in the meantime. Likewise a friend with no Nostr key never gets an
  internet try, so their message is watched the full 10 minutes.
  Giving up only stops the re-sends: the message stays "Sent" and turns "Not confirmed" at
  10 minutes, as before.
- At most `WATCH_MAX` = 500 messages are watched; the oldest is dropped first. The watch holds the
  message text in memory so it can re-send it, never longer than 10 minutes.
- Timers use the monotonic clock (`SystemClock.elapsedRealtime`), so a clock change cannot fire or
  stall them. No per-message timers: everything runs on the one outbox tick.

## Receiver: duplicates

The race can deliver the same message twice (say, Bluetooth was slow and the internet copy also
arrived). The receiver keeps one: `AppStateStore` drops any private message whose ID it has already
seen. The sender's ticks follow the first receipt.

## Status

- Handed to the relay: marked **Sent** at once, since no mesh receipt will come. This never
  downgrades a message already Delivered or Read.

## Queue and handshakes

- No path at all: the message joins that friend's outbox (at most 100, oldest dropped; expires
  after 24 hours). Each tick, and whenever peers change or a session comes up, the outbox is flushed
  on the best path, which then starts the race as above.
- Friend in range but no Noise session yet: the router starts a handshake and retries it with
  backoff 5 s, 15 s, 30 s, 60 s (then every 60 s). A new queued message or the friend reappearing
  retries at once; an established session clears the backoff.

## Network page

Each friend shows the path a message would take now: "nearby (Wi-Fi Aware)", "nearby (Bluetooth)",
"over internet" or "waiting for a path" (`PathLabels`).

## Unchanged

- Help, Help cancel and meeting points still go on every path at once (`mosh/MoshSender.kt`);
  receivers apply duplicates once.
- Geohash (location channel) private messages go straight to Nostr.
- Read receipts: nearby if a session is up, else internet.

## Not covered (follow-ups)

- **Group chats** keep their own routing (`GroupStore`).
- **Photos and voice over the internet** are not part of the race; media keeps its own rules
  (`MOSH_MEDIA.md`).
- **Restart mid-race**: the watch lives in memory. A message caught mid-race when the app restarts
  is not re-sent on another path; it stays "Sent" and turns "Not confirmed" at 10 minutes, as today.
