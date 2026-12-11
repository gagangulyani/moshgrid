# Close-range Find

Inside GPS error (about 20 m) Find stops pretending to know a direction and guides by Bluetooth
signal instead. Friends only. Nothing measured here is stored or sent.

## What the seeker sees (since 1.7.3)

Research and the reasons: `docs/research/2026-12-01-close-range-finding.md`,
`docs/research/2026-12-02-close-range-ui-and-papers.md` (local only). Bluetooth-only finders
(Google Find Hub, Samsung, Tile, AirPods) all show a shape that fills with signal, coarse words, no
metres and no arrow; MoshGrid follows that, plus a compass-based direction when one is clear.

- **Signal band**, never metres: "Next to you", "Close", "Nearby", "Weak signal", "No signal". Median
  of the readings from the last 2.5 s (by time: in a crowd readings fall to about 1 a second), then a
  moving average, 3 dB hysteresis. Edges −77, −87, −97 dBm at the reference transmit level, from real-phone
  walks (since 1.7.5; two phones, held at the chest): together −64, 1 m −68
  facing / −77 back turned, 2 m −82, 4 to 10 m −91 to −97. So "Next to you" is up to about 1 m, Close about
  1 to 2.5 m, Nearby about 3 to 10 m (4 m and 8 m read alike, so no finer bands).
- **Readings** (since 1.7.5): while a Finding page or the Find compass watches a friend I hold a Bluetooth client
  link to, the link's own signal is read every 250 ms (`readRemoteRssi`), about 4 readings a second at any distance;
  adverts alone came about once every 6 s in the field. Adverts fill in only when the link has been quiet for 2 s.
  Link readings are corrected as a 0 dBm transmitter (walk 5: link and corrected adverts agreed within 1 dB).
  Wi-Fi RTT ranging at the same time cut link readings to about 1.4 a second in the field.
- **The signal circle** (`SignalFill`): a circle in the friend's colour fills as the signal gets
  stronger, in steps that match the words (weak up to 25%, Nearby to 50%, Close to 80%), moving only
  inside its step. No signal yet: an empty dashed circle that pulses.
- **Next to you**: the whole page turns the friend's colour; the dot beats twice every 1.4 s and sends
  out one soft ring.
- **Getting warmer / colder**: only on a change of 5 dB or more that holds for the last two readings,
  with at least 5 readings in the 3 s window (RSSI noise is 6–10 dB).
- **Direction** (`DirectionTracker`, since 1.7.5): one smooth swing (level + amplitude × cos(heading − bearing)) is fitted
  through each 45° sector's median over the last 45 s; it answers only once all 8 sectors have readings and the swing is
  at least 3 dB. Field walk 6: at 1 m a slow turn swung 3.3 dB and pointed 5° from the truth; at 2 m it swung 2.5 dB and
  pointed 63° off, so in practice a turn finds a direction only within about 1 m. Walking clears the turn's readings
  (walk 5 paired back-turned readings at 1 m with facing readings at 2 m and pointed almost backwards).
  Before 1.7.5: each reading was paired
  with the compass heading when it arrived (last 30 s, so a slow full turn fits; no headings only while the compass is unreliable: a
  low-accuracy compass, 10–30° off, still fits inside the ±45° wedge, and the page still asks for a figure of 8). Once a
  slow turn has covered 6 of 8 directions and the best beats the opposite side by 8 dB, a wide wedge
  (±45°) shows on the circle and on the Find compass (for any friend Bluetooth hears, whatever the band), kept 30 s
  after the last clear answer, or until the recent readings no longer match what the turn measured at the same
  heading by more than 12 dB (they moved). Band changes alone don't clear it: turning your body moves the signal ±10 dB. Said as
  "probably". Evidence is weak (SpinLoc), hence the wedge and the thresholds. Turn readings are only taken while
  standing (walking changes distance, which a turn would mistake for body shadow), and a turn answer goes stale after
  2 m of walking.
- **Direction from walking** (since 1.7.4, `WalkDetector`, `WalkPath`, `WalkTracker`, `WalkBearing`): no turn needed.
  Walking is told from standing by the accelerometer (spread of its magnitude ≥ 0.8 m/s² over 1.5 s; no permission);
  while walking, my path advances at 1.2 m/s along the compass heading, but not while turning faster than 60°/s (dancing,
  turning on the spot). Each reading is placed on the path; readings are pooled per metre walked (median). A fit over a
  1 m grid within 30 m (distance loss n 2.5 with the phone's strength free, plus body shadow 0–15 dB) gives how likely
  each spot is. The wedge shows only when 90% of that probability lies within ±45° of one bearing, the noise is never
  taken below 9 dB, and it is widened by (1+r)/(1−r) when neighbouring readings miss the fit together (fades last
  metres). Needs at least 10 m of walking with a turn; a straight walk past them gives no answer (left/right mirror).
  Worked out once a second off the main thread; the wedge re-aims from where I am now. Stress tests on unseen seeds
  (correlated fades, multipath bursts, uneven pace, phone 30° off the walking line, compass drift 1°/s, friend walking,
  friend 30–60 m away, shadow only from behind, dancing in place): no shown answer more than 90° off, at most 10% more
  than 60° off; it answers on about a quarter to a half of such walks. The walk answer wins over a turn answer.
  The path is relative (metres from where the page opened, never a map position), kept in memory only, and cleared when
  no Find view is open; field traces report only walking yes/no, metres walked (rounded) and whether there is an answer.
- **Wi-Fi distance** (1.7.4-1.7.x: Settings switch "Precise distance (test)", off by default; 1.8: no switch,
  always off until a two-phone test works, plan W6.2; a saved 1.7.x choice is ignored; debug builds turn it on with
  the test hook `ranging` (extra `on` = true), in memory until restart). Only on phones with Wi-Fi Aware and Wi-Fi RTT:
  while a Finding page is open, Wi-Fi Aware RTT measures the distance to the friend if their phone also has it on, shown
  as a band ("within 2 m", "about 2 to 5 m", "about 5 to 10 m", "about 10 to 20 m", "more than 20 m") from the median
  of the last 5 readings, hidden when older than 3 s or when the radio's own spread is over 3 m. While it is off
  nothing changes: no ranging, no responder, and the `rtt` capability is not advertised; the Finding page uses the
  Bluetooth signal circle. Publishing asks for ranging only when it is on, a Finding page open and the RTT hardware; a
  refused publish is retried without it. A friend who fails 8 times in a row is not tried again until Find closes.
  Distances stay in memory. Research `docs/research/2026-12-03-wifi-aware-rtt.md` (local only).
- **One line** under the word (`CloseRangeHint`): a problem, then the friend's light, then Next to
  you, then no signal yet, then the direction, then the trend, then "Walk a few steps or turn slowly to
  find the direction" (until 1.7.5). Since 1.7.5: next to them with no direction yet, "Turn slowly to see which side, or
  light up <name>'s phone"; at Close or Nearby, "Light up <name>'s phone, then look around" (in a crowd you see a few
  metres; their raised light is what finds them); else "Walk around. The circle fills as you get closer."
- **Vibration** while the page is open: a tick every 1.5 s Nearby, 0.8 s Close, two every 1.4 s Next
  to you; none for weak or no signal or while their light is on; follows the phone's touch-vibration setting.
- **Light up their phone** (below): the main button; pink only; the wire still carries all four colours.
- **Found <name>** (since 1.7.5): under it; ends the search, closes the page and sends the stop that turns their light off.
- The Find compass (radar) draws friends inside GPS error inside the inner ring, with the wedge when known.

## Transmit level

Adverts include the transmit level (AD type 0x0A, 3 bytes; the main advert uses 24 of 31 bytes). A
phone's transmit level follows its power mode, so readings are corrected to a −7 dBm reference and
the trend restarts when it changes. Older phones send no level; their raw readings are used.

## Power

While the close-range panel (or a lit-up screen) is on screen the phone scans continuously and advertises at
full rate (performance profile). Foreground only, ignored on critical battery, held 15 s after
leaving so flicking in and out doesn't restart scanning (Android allows 5 scan starts per 30 s).
Scan starts are at least 6.5 s apart.

## Wire: `FIND_FLASH` (0x51), friends only

```
FIND_FLASH = u8 version(1) | str flashId | u8 kind | u32 colorRgb | u64 atMs
kind: 0 ask, 1 flashing, 2 stop, 3 not now
colorRgb: one of 0xFF2D55, 0x00E5FF, 0xFFD60A, 0x30D158 for kinds 0 and 1; 0 allowed for 2 and 3
```

Sent like Ring: Bluetooth and the internet (the receiver drops the duplicate by flashId + kind).
Golden vector: `FindFlashTest.golden vector`. Fail closed: unknown kind, other colours or trailing
bytes decode to nothing. 0x4C–0x50 are reserved for Help-nearby. Older apps drop 0x51.

## Wire: `FIND_SESSION` (0x52), friends only (since 1.7.5)

```
FIND_SESSION = u8 version(1) | str sessionId | u8 kind | u64 atMs
kind: 0 start (seeker to friend: "I'm coming to find you, stay put"), 1 accepted, 2 not now, 3 found, 4 stop,
      5 received (1.8, friend to seeker: "the alert is on my phone")
```

Sent like Ring (Bluetooth and the internet; duplicates dropped by sessionId + kind). Golden vectors:
`FindSessionTest.golden vector`, `FindSessionTest.golden vector for received`. Fail closed: unknown kind, empty id,
zero time or trailing bytes decode to nothing; from anyone but a mutual friend it is dropped. Older apps drop 0x52
and the seeker sees the usual Find. 1.7.x apps accept kinds 0-4 only, so they decode received to nothing and drop
it (the seeker's search then reads "Sent to <name>", never "not reached").

- Opening the Finding page on a friend starts a search (one session id per search; opening it again while
  the search runs keeps it). Since 1.8 the search no longer ends when the page closes: an ongoing, silent
  "Finding <name>" notification (channel `mosh_finding`, low importance) has Stop. It ends with Stop (sends stop),
  "Found <name>" (sends found), the friend's "not now" (nothing sent), or after 15 minutes (`FindSessionBook.MAX_MS`,
  sends stop). Opening Find on them after "not now" starts a new search.
- 1.8 resend: start goes again with the same session id and a fresh `atMs` at 0, 5, 15, 30, 45, 60, 75, 90,
  105 and 120 s, then every minute until 15 minutes (`FindSessionBook.resendAtMs`), until the friend's phone sends
  received, accepted or not now. Every copy goes over Bluetooth; the internet copy goes along at most once a
  minute (`FindSessionBook.NET_EVERY_MS`). A slot missed while the phone slept sends one copy, not a burst.
- The friend's phone answers every start of a search it has alerted for (also repeats) with received, so a lost
  received is covered by the next copy. It alerts once per search: a repeat never rings again, it only keeps the
  ask answerable (its `atMs` is the fresh one).
- The Finding page shows one line (1.8, reverses 1.7.9): "Sending to <name>…" (first 20 s), "Sent to <name>",
  "Alert reached <name>'s phone", "<name> is staying put", "<name>: not now" (`FindSessionBook.statusLine`).
- "Ring again" (1.8, W3.4) shows on that line a minute after the search (or the last ring again) started,
  unless they're staying put. It starts a new search: a new session id, a fresh 15 minutes and the same
  start schedule, so their phone alerts again (a 1.7.x phone too: it alerts once per session id). The old
  search isn't stopped on their phone (a stop could arrive after the new start and, on 1.7.x, hide it);
  the new ask replaces it. No wire change. At most once a minute (`FindSessionBook.ringAgain`,
  `RING_AGAIN_AFTER_MS`); counter `find_ring_again`. After "not now" it asks again and "Finding <name>" is back.
- The friend's phone rings like a call (1.7.7), full screen: "<name> is coming to find you" with Stay here /
  Not now (rings off in Settings, or the seeker silenced for the hour, gives a normal notification). A start
  older than 2 minutes (or more than 1 minute ahead) does nothing and, since 1.8, doesn't use up the search: a
  fresh copy still alerts. Each seeker's ask has its own notification group (`TakeOver.GROUP_SEEK` + peer), so
  Android 15+ doesn't bundle it away from the full screen. A stop or found hides the ask only when it is for
  that same search (a late stop of an older search leaves a newer ask alone). Stay here opens MoshGrid on the seeker, screen kept on. Opening Find on a friend who
  is finding me (I'm staying put for them) doesn't ask them back. Stay here: an ongoing "Staying put for <name>" notification with Stop; their
  phone asks Android for a fix every 4 s (`LocationCadence.SEARCH_MS`) and sends each one to that seeker
  straight away, until found, stop, or 15 minutes (`FindSessionBook.MAX_MS`).
- The seeker's own fixes also come every 4 s while the search runs (at most 15 minutes; since 1.8 also with the
  Finding page closed).
- Over the internet a search's locations go at most every 10 s (`MoshSender.SEARCH_NOSTR_LOCATION_MIN_INTERVAL_MS`, 1.7.8),
  not every 5 minutes; Bluetooth carries each one straight away.
- Rules: `FindSessionBook` (`FindSessionBookTest`); runtime: `MoshFindSession`.

## Rules

- An ask older than 2 minutes (or more than 1 minute in the future) does nothing; a repeated ask, or
  one whose stop arrived first, does nothing.
- The friend's phone asks first: "Jo is nearby, looking for you". Tapping it (or "Light up my screen")
  lights it up; "Not now" tells Jo. Since 1.7.5 the ask rings like a call (Ring's rules): ringtone channel
  `mosh_find_flash_call`, full screen over the lock screen (`TakeOver.KIND_FLASH`, never over an Alert),
  until answered or 2 minutes. Nothing lights until the friend says yes on that screen. Rings off in
  Settings, or Jo silenced for the hour: a normal notification instead.
- The flash: full screen in the colour, 1 flash per second (photosensitivity limit is 3), steady with
  "remove animations" on; torch with it while the app is on screen; full brightness; Stop ends it.
- It ends when either side stops, when the seeker leaves close range, or after 10 minutes.
- Not in this version: UWB / Channel Sounding (Android 16 RangingManager). UWB needs a new encrypted payload, a
  runtime permission and either Google Play services (breaks the no-Google reproducible build) or Android 16 only,
  with no evidence of Pixel–Galaxy ranging in both roles: `docs/research/2026-12-03-uwb-ranging.md` (local only).
