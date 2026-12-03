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
  moving average, 3 dB hysteresis. Edges −68, −80, −90 dBm at the reference transmit level, from the
  physics (since 1.7.4): about 40 dB free-space loss at 1 m plus 5–10 dB antenna and hand loss at each
  end puts two phones 1 m apart at about −57 to −67 dBm. So "Next to you" is within about 1 m for the
  weakest phone pairs, 2 m typical, 4 m for the strongest; Close about 6 m; Nearby about 10–13 m. The
  old −62 edge was the typical 1 m reading, so many pairs never reached it even side by side.
- **The signal circle** (`SignalFill`): a circle in the friend's colour fills as the signal gets
  stronger, in steps that match the words (weak up to 25%, Nearby to 50%, Close to 80%), moving only
  inside its step. No signal yet: an empty dashed circle that pulses.
- **Next to you**: the whole page turns the friend's colour; the dot beats twice every 1.4 s and sends
  out one soft ring.
- **Getting warmer / colder**: only on a change of 5 dB or more that holds for the last two readings,
  with at least 5 readings in the 3 s window (RSSI noise is 6–10 dB).
- **Direction** (`DirectionTracker`): no separate mode. While the page is open each reading is paired
  with the compass heading when it arrived (last 30 s, so a slow full turn fits; no headings only while the compass is unreliable: a
  low-accuracy compass, 10–30° off, still fits inside the ±45° wedge, and the page still asks for a figure of 8). Once a
  slow turn has covered 6 of 8 directions and the best beats the opposite side by 8 dB, a wide wedge
  (±45°) shows on the circle and on the Find compass (for any friend Bluetooth hears, whatever the band), kept 30 s
  after the last clear answer, or until the recent readings no longer match what the turn measured at the same
  heading by more than 12 dB (they moved). Band changes alone don't clear it: turning your body moves the signal ±10 dB. Said as
  "probably". Evidence is weak (SpinLoc), hence the wedge and the thresholds.
- **One line** under the word (`CloseRangeHint`): a problem, then the friend's light, then Next to
  you, then no signal yet, then the direction, then the trend, then "Turn slowly to find the
  direction" (for as long as there's a Nearby-or-better signal, a working compass and no direction yet), else "Walk around. The circle fills as you get closer."
- **Vibration** while the page is open: a tick every 1.5 s Nearby, 0.8 s Close, two every 1.4 s Next
  to you; none for weak or no signal or while their light is on; follows the phone's touch-vibration setting.
- **Light up their phone** (below): the one button; pink only; the wire still carries all four colours.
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

## Rules

- An ask older than 2 minutes (or more than 1 minute in the future) does nothing; a repeated ask, or
  one whose stop arrived first, does nothing.
- The friend's phone asks first: "Jo is looking for you nearby". Tapping it (or "Light up my screen")
  lights it up; "Not now" tells Jo.
- The flash: full screen in the colour, 1 flash per second (photosensitivity limit is 3), steady with
  "remove animations" on; torch with it while the app is on screen; full brightness; Stop ends it.
- It ends when either side stops, when the seeker leaves close range, or after 10 minutes.
- Not in this version: Wi-Fi Aware distance (RTT), UWB / Channel Sounding (Android 16 RangingManager).
