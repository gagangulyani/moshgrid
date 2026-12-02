# Close-range Find

Inside GPS error (about 20 m) Find stops pretending to know a direction and guides by Bluetooth
signal instead. Friends only. Nothing measured here is stored or sent.

## What the seeker sees

- **Signal band**, never metres: "Next to you", "Close", "Nearby", "Weak signal", "No signal". From the
  friend's Bluetooth adverts: median of the last 5 readings, then a moving average, with 3 dB
  hysteresis so the words don't flicker. Bodies cost 5–20 dB and phones differ by ±10 dB, so bands are
  coarse on purpose. Edges: −62, −74, −86 dBm at the reference transmit level (to be tuned).
- **Getting warmer / colder**: the smoothed signal now against 3 s earlier, ±3 dB. Hidden while the
  phone turns faster than 30°/s (the body shadow changes, not the distance).
- **Turn to find**: phone at the chest, turn slowly all the way round (up to 20 s). The body blocks
  the signal from behind, so it is strongest facing the friend. Each real reading is paired with the
  heading when it arrived; a bearing is given only with 2+ readings in 6 of 8 sectors and 6 dB between
  the best sector and the opposite side. Shown as a wide arrow for 30 s.
- **Make them flash** (below). Since 1.7.3 the page sends pink only (no picker); the wire still
  carries and accepts all four colours, so older phones work either way.
- **Layout** (1.7.3): arrow, the band in big words, one line under it (`CloseRangeHint`: turning
  progress, then a problem, then a flash in progress, then the trend), and two buttons, Turn to find
  and Flash. Turn to find hides on phones without a compass; an unsure compass is said only when tapped.
- The compass (radar) draws friends inside GPS error on the inner ring with no direction.

## Transmit level

Adverts include the transmit level (AD type 0x0A, 3 bytes; the main advert uses 24 of 31 bytes). A
phone's transmit level follows its power mode, so readings are corrected to a −7 dBm reference and
the trend restarts when it changes. Older phones send no level; their raw readings are used.

## Power

While the close-range panel (or a flash) is on screen the phone scans continuously and advertises at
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
- The friend's phone asks first: "Jo is looking for you nearby". Tapping it (or "Flash my screen")
  flashes; "Not now" tells Jo.
- The flash: full screen in the colour, 1 flash per second (photosensitivity limit is 3), steady with
  "remove animations" on; torch with it while the app is on screen; full brightness; Stop ends it.
- It ends when either side stops, when the seeker leaves close range, or after 10 minutes.
- Not in this version: Wi-Fi Aware distance (RTT), UWB / Channel Sounding (Android 16 RangingManager).
