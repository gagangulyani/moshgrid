# Chat formatting and replies

Nothing here changes the wire: the text is sent exactly as typed, and MoshGrid only changes how it is
drawn. Older MoshGrid and bitchat apps show the markers and the reply line as text.

## Formatting (WhatsApp style)

`*bold*`, `_italic_`, `~strike~`, `` `code` ``, ```` ```mono``` ````. A line starting with `- ` or `* ` is a
bullet, `1. ` to `99. ` a numbered item, `> ` a quote; ```` ``` ```` lines fence a code block. An opening
marker starts the text or follows a space or punctuation and is followed by a non-space; a closing one
follows a non-space and is followed by the end, a space or punctuation (so `2*3*4` and `snake_case`
stay as typed). Formatting never crosses a link, @name or geohash. Previews and notifications show the
text without markers. Code: `MessageMarkup`, tests `MessageMarkupTest`, `ChatUIUtilsTest`.

## Replies

A reply's first line quotes the message it answers:

```
↩ <sender name>: <snippet>
<the reply>
```

The snippet is the quoted message's first line (photo: "Photo", voice note: "Voice note"), markers
removed, without a "Broadcast to N friends:" label, cut to 59 characters plus "…" (`ReplyQuote.snippetOf`).
The name is a hint for older apps only: the receiving phone finds the newest earlier message in the
chat whose snippet matches and names its sender itself ("You" for mine). No match: the line is shown as
plain text, never as a quote box, so a typed "↩ Bob:" can't pose as Bob. Tests: `ReplyQuoteTest`.
