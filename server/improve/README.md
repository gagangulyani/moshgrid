# Help improve MoshGrid: receiver

Receives Find results from phones whose owners said yes to "Help improve MoshGrid" and to sending them.

- `POST /v1/find` with `{"v":1,"results":["found|1-3 min|close|none|1|lit up|1.7.6", ...]}` (1 to 50 lines,
  at most 8 KB). Fields: outcome, how long, closest signal, how old the friend's location was, light asked (0/1),
  their answer, app version. Every field must be one of the fixed words in `improve.py`; one bad line rejects the
  batch. Answers 204, 400, 413, or 429 (daily cap).
- Stores those fields and the UTC date the batch arrived. Never the IP address, headers or time of day; nothing is
  logged per request. Rows are deleted after 180 days.
- Tests: `python3 -m unittest server/improve/test_improve.py`.
