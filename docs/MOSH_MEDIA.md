# MoshGrid photos and voice notes

Private chats only (public chat stays off). Photos are shrunk on the phone first
(`PhotoCompressor`: upright, longest side ≤ 1024 px, WebP ≤ 100 KB, no EXIF at all);
voice notes are AAC 16 kHz mono 16 kbps, up to 60 s.

## Over Bluetooth

Unchanged upstream private file transfer (`FILE_TRANSFER`, 0x20) inside the Noise session,
subject to the existing private-media security policy.

## Over the internet: `MEDIA_CHUNK` (0x49)

When the friend has no Bluetooth route, the encoded `BitchatFilePacket` is split into pieces of
`MediaChunks.CHUNK_BYTES` (20 000) bytes, at most 8, each sent as its own NIP-17 gift wrap to
MoshGrid's own relay only (never the public fallback relays). One gift-wrapped piece is under
60 KB (`MediaChunkRelaySizeTest`), below strfry's default `maxEventSize` of 65 536.

```
MEDIA_CHUNK = u8 version(1) | transferId(32) | u8 len, messageId (UTF-8, 1..64)
              | u8 index | u8 count (1..8) | u16 len, data
```

- `transferId` = SHA-256 of the whole file packet; the receiver checks it after assembly.
- `messageId` = the sender's chat message id. The receiver stores the incoming message under that
  id and sends the usual `DELIVERED` for it, so the sender's ticks and read receipts work as for text.
- Receiver: friends only (sender's Nostr key must map to a friend). Pieces are kept per sender and
  transfer, at most 8 transfers and 1 MB at once, dropped after 30 minutes if incomplete.
- Older apps (before 1.5.0) don't know 0x49 and drop it; the sender's photo or voice note then
  stays at one grey tick (media is not in the text outbox, so no "still trying" line).
- Golden vector: `MediaChunksTest.golden`.
