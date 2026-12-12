# Ring

Make a friend's phone ring loudly so they pick it up (like Slack's "notify anyway").
Alert ladder: Message (quiet) < Ring (amber bell, 30 s, can be silenced or switched off) < Help
(red, repeats, carries location, never limited, can't be switched off).

## Wire: `RING` (0x4A), friends only

```
RING = u8 version(1) | str ringId | u8 kind | u8 reason | u8 reply | str groupId | u64 atMs
kind:   0 ring, 1 answered, 2 stop, 3 received (1.6: "it is ringing on this phone")
reason: 0 none, 1 regroup, 2 check the chat, 3 meeting point   (group rings, UI later)
reply:  kind 1: 0 picked up, 1 I'm OK, 2 On my way
        kind 3: 0 ringing out loud, 1 arrived quietly (rings from you silenced or switched off)
groupId: empty for one friend
```

Sent like Help: Bluetooth and the internet both (the receiver drops the duplicate by ringId+kind).
Golden vector: `RingTest.ring_payload_golden_and_round_trip`. Apps older than 1.5 drop 0x4A;
1.5 apps never send kind 3 (they reject it as unknown, fail closed). The ringer's line says what is known:
"Sending ring…", "Ringing on Jo's phone" (kind 3 arrived), "Not reached yet" (no kind 3 within 20 s from a
friend who has confirmed a ring before) or "Ring sent. Jo's MoshGrid may be older and can't confirm."

## Rules

- Only mutual friends. A ring older than 2 minutes (a late relay) rings nothing.
- Ring again as soon as the last ring ends (30 s); no hourly cap since 1.6.
- The receiver protects themselves: "Silence <name> 1 h" on the alert turns that friend's rings into a
  normal notification for an hour (and kind 3 says so: "rings from you are silenced there").
- "Let friends ring me" (Friends page, on by default): off means rings arrive as a normal notification.
- Several friends ringing at once: one alarm, one notification ("Jo and Sam are ringing you"),
  ringing until 30 s after the newest ring. Buttons: I'm OK, On my way, Silence (1 h); tapping opens the
  chat and counts as picking up. Answers go to every current ringer.
- Help wins: no Ring button while my own Help is on; a friend's Help silences their ring.
- How it shows (since 1.7.1, like a WhatsApp call): a `CATEGORY_CALL` notification with a full-screen
  intent. Screen off or locked: the ring screen opens over the lock screen (only the name until unlocked).
  Phone in use: Android shows it as a heads-up call notification that stays at the top with its buttons.
  MoshGrid never asks for "Show over other apps" (Android greys it out for apps installed from an APK);
  if the user grants it anyway, the ring screen opens over other apps too. Help uses the same path.

## Alert proof (1.8.1)

A friend's Alert is answered with the same RING message. `ringId` is the Alert's id, `groupId` is empty:

- kind 3 (received): the Alert reached this phone; reply 1 means notifications are off there. Sent with every
  repeat, at most once in 50 s.
- kind 1 with reply 2 (on my way): the friend tapped On my way. Sent again with every repeat in place of kind 3,
  with the time they first said it.
- kind 2 (stop), from the person who raised the Alert: it ended without an "I'm OK" (24 h, MoshGrid turned off or
  erased). Never a HELP_CANCEL, because 1.8.0 and older show that as "is OK now"; those get one last Alert whose
  note says why, and ignore the stop.

Only a current friend's answer to the Alert that is on now counts. "On my way" is never taken back by a later
"received". Phones from 1.5 to 1.8.0 ignore all three: they match no ring.
