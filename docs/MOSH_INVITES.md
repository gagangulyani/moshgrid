# MoshGrid invite links (v1)

Adds a friend without meeting: A shares a link in any chat app, B taps it and sends a request, A
accepts. After that they are full friends, exactly as after a QR scan (location, Find, Help,
groups, photos). Nothing about either person is uploaded anywhere except the encrypted request
and answer, which travel as Nostr gift-wrapped DMs.

## The link

```
https://moshgrid.vercel.app/add#<base64url, no padding>
moshgrid://add#<same>
bytes = 01 key(noise) key(nostr) token(16) u64(expiresAtSec) str(name)
```

The code is in the `#fragment`, which browsers never send to the website. Anyone who sees the
link sees the name and two public keys, not a location. The `/add` page only offers to open the
app or download it. A link's token lasts 7 days. Once it has less than 6 days
left, sharing again uses a fresh token, so a link handed out always works for at least 6 days. Tokens of links
already sent keep working until they run out. "Make a new link" (Add a friend) and "Stop my old invite links now"
(What friends can see) stop every earlier link at once.

Parsing is fail-closed: wrong version, short or trailing bytes, blank or over-long name, an
all-zero key or no expiry make it invalid.

## Payload

| Type | Value | Payload |
|------|-------|---------|
| `FRIEND_INVITE` | `0x48` | a request (kind 0), an accept (kind 1), "I added you in person" (kind 2, Bluetooth only), or "I scanned your code" over the internet (kind 3, 1.6) |

```
FRIEND_INVITE = 01 u8(kind) token(16) key(noise) key(nostr) str(name) u64(atMs)
```

Sent over Nostr only. Over Bluetooth it is dropped (requests come from people who are not friends
yet, and the mesh friend gate would refuse them anyway). Golden vectors:
`app/src/test/kotlin/com/bitchat/android/mosh/InviteTest.kt`.

## Rules (`InviteBook`)

- **Request** (B to A): kept only if its Nostr key is the one that signed the gift wrap, it carries
  an unexpired token of A's, and it is not from A or from someone already a mutual friend. One
  per person; at most 20 waiting. A sees it on the Friends page, a home banner and a notification.
- **Accept** (A to B): counts only if it matches a request B sent with A's link: same token, same
  Noise and Nostr keys as the link, within 7 days. It echoes the token of the request, so it
  still works after A replaced the link.
- **Both sides** then record the other exactly as a QR scan does: favourite, verified
  fingerprint, Nostr key, "they added us". B shows as "waiting" from sending until the accept.
- **Repeats.** The relay send queue lives in memory, and the other phone may be offline. So B
  repeats an unanswered request every 30 minutes (`InviteBook.RESEND_MS`) until it is accepted or
  the link expires. A keeps one request per person, so repeats never notify twice. If A gets a
  request from someone who is already a mutual friend, A answers it again. This is only done when
  the request was signed by that friend's stored Nostr key. It covers a lost accept, which would
  otherwise leave B showing "waiting" forever.
- Requests, sent requests and the token sit in the encrypted MoshGrid preferences; panic wipe
  clears them.

## Trust

Accepting a request makes them a full friend. The safety is that nobody is added without the
link owner's explicit Accept, links expire, and old links can be killed. A forwarded link can
reach a stranger; the request shows their chosen name only, so accept people you expect.

## Contacts

"Send to a contact" uses the system phone picker (no contacts permission; Android grants access to
the one number picked) and opens SMS or WhatsApp with the link. Contacts are never read in bulk,
stored or sent anywhere.

## Added in person (kind 2)

When I scan your code and add you, my phone sends you `FRIEND_INVITE` kind 2 (`ADDED`) over
Bluetooth, inside our Noise session: my noise key, my Nostr key, my name, a token of 16 zero bytes.

- Accepted only over Bluetooth, and only when the noise key it names derives the peer ID of the
  session it arrived on (that key is proven by the handshake). Over Nostr it is ignored: a key
  claimed there is not proof, and accepting it could let someone pose as a friend.
- It becomes a request in Friends → Requests ("Scanned your code and added you") with a
  notification. Add back stores the same records as a QR scan and sends `[FAVORITED]` back, which
  makes us friends on both phones.
- An older app's plain `[FAVORITED]` note over Bluetooth from someone I haven't added also makes a
  request, named "Someone nearby" until a kind 2 with the name arrives.
- The scanner repeats kind 2 every 10 minutes for 24 hours while we are on Bluetooth together and
  they haven't added back.
- Golden vector: `AddedInPersonTest.added_payload_golden`.

## Scanned your code, over the internet (kind 3, 1.6)

Scanning a friend code used to need a Bluetooth link ("isn't nearby"). Since 1.6, when there is none:

- The scanner adds the code's owner straight from the code (its Ed25519 signature is checked first) and
  sends `FRIEND_INVITE` kind 3 (`ADDED_QR`) over the relay to the code's npub. The token is the first 16
  bytes of the code's one-time number (`nonceB64`), which only the owner's screen showed.
- The owner's phone keeps the one-time numbers of the codes it showed for 24 hours (`QrNonceBook`,
  persisted). It accepts kind 3 only when the token is one of them and the event is signed by the Nostr
  key the payload names; then it shows "<name> added you" with Add back, as for kind 2.
- Anything else (unknown number, other signer, an empty token) is dropped. Golden vector:
  `AddedQrTest.addedQrGoldenVector`. Apps before 1.6 reject kind 3 (fail closed); the scanner then still
  shows them as added, and they can add back by scanning the scanner's code.

## Short links (1.6 to 1.8.0, only opened since 1.8.1)

1.8.1 no longer makes short links. They were handed out without waiting for the relay to say it had kept the
invite, so a link whose invite never arrived looked expired to the friend and was reused for days. The shared link now
holds the whole invite. Short links already sent are still opened, as below.

`https://moshgrid.vercel.app/add#K7QX2M9P`: 8 symbols from `23456789ABCDEFGHJKLMNPQRSTUVWXYZ` (no 0/O, 1/I),
about 40 bits. The code stays after `#`, so the website never sees it.

- Making one: the phone publishes its current invite (the long link's code, unchanged) to MoshGrid's own relay
  as a Nostr event of kind 30078 with tags `["d","moshgrid-invite:<code>"]` and `["expiration", now + 4 days]`,
  signed with the user's own MoshGrid Nostr key. The same token keeps the same code (no republishing).
- Opening one: the app asks the own relay for kind 30078 with that d-tag, waits 4 s, and accepts only if every
  valid answer is the same invite and each is signed by the Nostr key inside that invite (`ShortLinks.pick`).
  Two different invites under one code (someone squatting it) means the link is refused. Nothing back means
  "expired or no signal". Then it continues exactly as a long link (same token, same Accept step).
- Life: 4 days (the relay deletes older events). Tests: `ShortLinksTest`.

## A changed name (1.8.1)

Changing your name in You tells each friend once a day for 14 days (nothing confirms it arrived, and they may update later), as `FRIEND_INVITE` kind 2 (added) with the new name, over Bluetooth or
the internet, encrypted like a message. It is taken only from someone who is already a friend, over their own Bluetooth
session or signed by the internet key held for them, and only when it is newer than the last one. Versions before 1.8.1
ignore it and keep the old name. Group member lists keep the name you had when you joined.
