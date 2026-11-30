# Ring

Make a friend's phone ring loudly so they pick it up (like Slack's "notify anyway").
Alert ladder: Message (quiet) < Ring (amber bell, 30 s, limited, can be switched off) < Help
(red, repeats, carries location, never limited, can't be switched off).

## Wire: `RING` (0x4A), friends only

```
RING = u8 version(1) | str ringId | u8 kind | u8 reason | u8 reply | str groupId | u64 atMs
kind:   0 ring, 1 answered, 2 stop
reason: 0 none, 1 regroup, 2 check the chat, 3 meeting point   (group rings, UI later)
reply:  0 picked up, 1 I'm OK, 2 On my way                     (kind 1 only)
groupId: empty for one friend
```

Sent like Help: Bluetooth and the internet both (the receiver drops the duplicate by ringId+kind).
Golden vector: `RingTest.ring_payload_golden_and_round_trip`. Older apps drop 0x4A; the ringer
then sees "No answer", which asks them to update.

## Rules

- Only mutual friends. A ring older than 2 minutes (a late relay) rings nothing.
- 3 rings per friend per rolling hour; the sender is told when the next is allowed; the receiver
  turns a 4th into a normal notification.
- "Let friends ring me" (Friends page, on by default): off means rings arrive as a normal notification.
- Several friends ringing at once: one alarm, one notification ("Jo and Sam are ringing you"),
  ringing until 30 s after the newest ring. Buttons: I'm OK, On my way, Silence; tapping opens the
  chat and counts as picking up. Answers go to every current ringer.
- Help wins: no Ring button while my own Help is on; a friend's Help silences their ring.
- No `USE_FULL_SCREEN_INTENT`: a ring is never more intrusive than Help.
