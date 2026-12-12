# Delete for everyone (1.8)

Long-press on my own text message > Delete > **Delete for everyone**. The message loses its text on my
phone and on the friend's (or every group member's) phone, if their MoshGrid gets the request. Like
Telegram: any age, no time limit (MoshGrid delivery can be hours late). Text messages only in 1.8: a
receiver keeps photos and voice notes under ids of its own, so a delete could not find them.
The code is the authority; this page says what it does.

## What people see

- **Ask** (one question since 1.8.1): "Delete message?" with Delete for everyone / Delete for me / Cancel, and
  "Delete for everyone also removes it from Jo's phone, if their MoshGrid gets it. They may have seen it
  already." (group: "Delete for everyone removes it for everyone in Camp crew whose MoshGrid gets it. ...").
- **My bubble**: stays in place, grey italic "You deleted this message" with its time. Under it
  (1:1): "Waiting for Jo" until Jo's phone acks the delete, then "Deleted for Jo"; "Couldn't reach Jo"
  when the retries ran out (see Sending). Group: "Waiting for 2 of 5", then "Deleted for everyone".
- **Their bubble**: grey italic "This message was deleted", same place and time. The message's line
  leaves its notification (rebuilt quietly; the notification goes if it was the only line).
- A deleted bubble's long-press has only Delete, for this phone. It can't be replied to; a quote of it reads
  "Deleted message". The Chats preview reads "Message deleted".
- Old replies that quoted the message keep their quote line in their stored text, but it is never shown:
  a reply whose quote no longer matches a message, with a deleted message before it, shows a
  "Deleted message" box (the newest deleted message before it; tap goes there), 1:1 and groups
  (`resolveQuotes`, `groupQuotes`, at render time).

## Wire: 1:1 `MESSAGE_DELETE` (0x53)

Noise-encrypted like every private payload, over Bluetooth / Wi-Fi Aware and over the internet (gift
wrap), through the MoshGrid codec (`MoshCodec`: version byte 1, `str` = u8 length + UTF-8, big-endian):

```
MESSAGE_DELETE = 01 str(deleteId) str(targetId) u64(atMs)
```

- `deleteId`: the request's **own** id (a new UUID), never a message id. The receiver acks it with the
  ordinary `DELIVERED` (0x03) carrying `deleteId`, which is how the sender stops retrying.
- `targetId`: the id of the sender's own text message.
- Fail closed: ids 1..64 bytes, `deleteId != targetId`, `atMs > 0`, nothing after the last field;
  anything else decodes to nothing and is dropped. Golden vector:
  `d1`, `t1`, 1 700 000 000 000 ms -> `53 01 026431 027431 0000018bcfe56800` (`MessageDeleteTest`).

## Wire: group `GROUP_MESSAGE` kind 2 (DELETE)

No new payload type: a group message with `kind = 2`, its own `messageId`, and `text` = the id of the
sender's own message in that group (1..64 bytes, not its own id). Receipts (`GROUP_RECEIPT` for the
delete's id) and retries are the group's usual ones (`MOSH_GROUPS.md`). Kind 3 (`DELETED`) is never on
the wire: it is how a deleted message is kept on the phone. Golden vector in `MessageDeleteTest`.

## Receiving: only the author can delete

- **Who is asking** comes from the channel, never the payload: the Noise session's peer (Bluetooth) or
  the gift-wrap seal's signer (internet), resolved to their chat (`ContactDirectory`).
- **1:1** (`DeleteRules.decide`, `MessageDeletes.onReceived`): the message with `targetId` (in memory,
  else in the encrypted chat database) is changed only if it is a text message whose sender resolves
  to the same chat as the requester. My own messages in that chat, or anyone else's, are refused (no
  ack). Applied: the stored text is replaced by a fixed mark (`DeletedMessage.MARK`, starts with a
  NUL that can't be typed); the row keeps its id, place, time and status, and old plain columns are
  scrubbed. A repeat is acked and changes nothing. A friend can't fake it: incoming 1:1 text (Bluetooth
  and internet) has its leading NULs dropped before it is stored (`DeletedMessage.cleanIncoming`), and
  only private rows can read as deleted.
- **Group** (`GroupStore.applyDelete`): the target must be the same member's text message in that group.
  It becomes kind 3 with no text, in place; the delete itself is kept (hidden) next to it. Only current
  members' deletes are taken. A delete whose message isn't here (early) is kept apart from the 500 shown
  messages: at most 50 per member, newest kept, so a member can't push the chat's history out, and it
  doesn't move the group up the Chats list.
- **Late copies** of the original (relay copy after a Bluetooth delete): 1:1, the row still holds the
  id, so the copy is a duplicate (`AppStateStore` seen ids) and the text never comes back; group, the
  kept delete drops it. Either way the copy is acked.
- **Delete before the message** (out of order): 1:1, only from a **friend** (a stranger's early delete
  is refused: not kept, not acked), the target id and the requester's chat go on a short list
  (`EarlyDeletes`: 5 days, longer than the relay keeps a message; at most 1,000, at most 200 per chat so
  one chat can't push out another's; saved at most once per 5 s, the rest by one delayed save).
  A message with that id from that chat is dropped on arrival (`AppStateStore.deletedBeforeArrival`)
  and acked; it never shows or notifies. The same id from another chat is not affected. Group: the
  kept delete does the same.
- **Old phones**: 1.7.x doesn't know type 0x53: `NoisePayloadType.fromValue` returns null, so
  `NoisePayload.decode` returns null (`model/NoiseEncrypted.kt`), Bluetooth logs "Failed to parse
  NoisePayload" and stops (`mesh/MessageHandler.kt`), the internet handler returns
  (`nostr/NostrDirectMessageHandler.kt`). Group kind 2 fails 1.7.x's `isValid` (kinds 0 and 1 only) and is
  dropped. Nothing is shown, nothing crashes, no ack: the sender ends at "Couldn't reach Jo" / "Waiting".

## Sending (`MessageRouter.deleteForEveryone`, `DeleteOutbox`)

- If the message is still in the outbox (never confirmed), it stops being sent, and the delete still goes.
- Each try sends the delete on Bluetooth (if a session is up) and over the internet (if the friend is a
  mutual friend with a known Nostr key), same `deleteId` every time.
- Retries like the outbox, but capped: 15 s, 30 s, 1, 2, 4, 8, 15, 30 min, then hourly; at most 20 tries
  (`MAX_SENDS`, about 12 hours) and never past 24 h. A friend heard again, a session coming up or the
  internet coming back pull the next try forward (not sooner than 5 s after the last). No path: waits
  without using up a try. The friend's ack (`DELIVERED` with `deleteId`) ends it.
- "Turn off MoshGrid": time spent off doesn't count against a waiting delete's 24 h (Turn on moves the
  saved deadlines, `MessageDeletes.extendSavedDeadlines`, like the outbox).
- Group: the delete is a group message to every member who hasn't left, retried over Bluetooth for 12 h
  like any group message (internet once), until each member's receipt. My deleted message itself is
  never resent.
- Counters (names only): `delete_sent`, `delete_gave_up`, `delete_applied`, `delete_early`, `delete_refused`.

## Saved data and wipes

- `SecureDeleteStore`, key `dm_deletes_v1` in the app's encrypted preferences (next to the outbox):
  my deletes (`DeleteRecord`: `delete_id`, `target_id`, `conversation`, `created_at`, `expires_at`,
  `sends`, `state` = `waiting` | `done` | `gave_up`; at most 300, finished ones dropped first) and early
  deletes (`EarlyDeleteRecord`: `target_id`, `conversation`, `at`), in `DeleteBookRecord`
  (`outgoing`, `early`). Gson with fixed `@SerializedName` names (`check_persisted_names.py`, -keep rules).
- Group deletes live in the saved groups (`groups_v2`), as group messages; no new fields.
- Panic wipe and Erase everything delete it (`MessageDeletes.wipe`), with the chats.

## Not covered

- Photos, voice notes and files (receivers store them under their own ids).
- Deleting the friend's messages (Telegram allows it in 1:1): not offered.
- Relay copies can't be deleted from the relay (gift wraps are signed by one-time keys); they expire
  there, and the receiver ignores them as above.
- Notifications already read on a watch or a lock screen, screenshots, phones that never come back.
- 1:1 chats with someone who isn't a mutual friend get the delete over Bluetooth only.
