# Announcements (1.6)

Short notes from MoshGrid's maker to every MoshGrid phone ("Gates open at 6", "1.6 is out").

## Who can send

Only the holder of the maker key. Its public key is built into release builds (`moshgridMakerPubkey` in
`~/.gradle/gradle.properties` → `BuildConfig.MAKER_PUBKEY`); empty turns announcements off. The private key
lives only on the maker's computer (`~/.moshgrid/announce.key`, made by `tools/announce.py keygen`).

Users send to their own friends with "Message friends" on the Friends tab: they tick who gets it, and each
picked friend gets an ordinary private message, prefixed "To all friends:" when everyone was picked or
"To some friends:" when only some were (plain when just one). That needs nothing below.

## Wire

A Nostr event on MoshGrid's own relay:

```
kind 30078 (parameterized replaceable: the relay keeps only the newest)
tags: ["d","moshgrid-announcement"], ["expiration","<unix seconds>"]
content: {"id":"<≤64 chars>","text":"<≤280 chars>","link":"https://moshgrid.vercel.app/…"?}
signed (BIP-340) by the maker key
```

The app accepts it only if: signed by the built-in key (signature checked on the phone), kind and d-tag
match, not expired, no older than 24 h and not dated more than 10 minutes ahead, text 1 to 280 characters,
and any link points to moshgrid.vercel.app. Tests: `AnnouncementsTest`, `AnnouncePyInteropTest` (an event
signed by `tools/announce.py` verifies in the app).

## Over Bluetooth

A phone that gets a new announcement passes it on to the MoshGrid phones it is connected to, as Noise
payload `ANNOUNCE` (0x4B): one byte of hops, then the signed event as JSON (at most 4 KB). Up to 3 hops.
Every phone checks the maker's signature itself, so a phone in between can't change or fake one. It is not
friend-gated for that reason. Each announcement id is shown and passed on once.

## On the phone

One notification per announcement (channel "Announcements from MoshGrid"), and a card at the top of
Chats until dismissed. Since 1.7.5 every announcement is also kept on the phone (newest 20, `AnnouncementHistory`) and
listed under a pinned "From MoshGrid" row at the top of Chats. Nothing is sent back; the relay sees the phone's IP address when it fetches, as
for any relay traffic.
