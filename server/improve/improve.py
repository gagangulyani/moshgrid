"""Receiver for "Help improve MoshGrid" Find results.

Phones that said yes send short lines about how each Find search went, in coarse words worked out on the phone
(see app/src/main/java/com/bitchat/android/mosh/FindResults.kt). This server checks every field against the
fixed words below, stores the fields plus the date the batch arrived, and nothing else: no IP address, no
headers, no time of day. It logs nothing per request. Rows older than KEEP_DAYS are deleted.

Run: python3 improve.py  (env: IMPROVE_DB, default /data/improve.db; PORT, default 8080)
"""
import datetime
import json
import os
import re
import sqlite3
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

MAX_BODY = 8 * 1024
MAX_LINES = 50
KEEP_DAYS = 180
MAX_ROWS_PER_DAY = 20_000  # a cap so junk can't fill the disk

MINUTES = {"under 1 min", "1-3 min", "3-10 min", "10 min or more"}
FIELDS = [
    ("outcome", {"found", "stopped"}),
    ("duration", MINUTES),
    ("closest", {"next to you", "close", "nearby", "weak", "no signal"}),
    ("location_age", MINUTES | {"none"}),
    ("light_asked", {"0", "1"}),
    ("light_answer", {"not asked", "no answer", "lit up", "not now"}),
]
VERSION = re.compile(r"^\d{1,3}\.\d{1,3}\.\d{1,3}$")
COLUMNS = [name for name, _ in FIELDS] + ["version", "day"]


def parse_line(line):
    """The line's fields if every one is a known word, else None."""
    if not isinstance(line, str):
        return None
    parts = line.split("|")
    if len(parts) != len(FIELDS) + 1:
        return None
    for (_, allowed), value in zip(FIELDS, parts):
        if value not in allowed:
            return None
    if not VERSION.match(parts[-1]):
        return None
    return parts


def connect(db):
    c = sqlite3.connect(db)
    c.execute("CREATE TABLE IF NOT EXISTS find_results (" + ", ".join(f"{n} TEXT NOT NULL" for n in COLUMNS) + ")")
    return c


def delete_old(db, keep_days=KEEP_DAYS):
    cutoff = (datetime.datetime.now(datetime.timezone.utc).date() - datetime.timedelta(days=keep_days)).isoformat()
    with connect(db) as c:
        c.execute("DELETE FROM find_results WHERE day < ?", (cutoff,))


def make_server(host, port, db):
    lock = threading.Lock()
    connect(db).close()

    class Handler(BaseHTTPRequestHandler):
        server_version = "improve"
        sys_version = ""

        def log_message(self, *args):  # no per-request logs (they would hold the IP)
            pass

        def reply(self, code):
            self.send_response(code)
            self.send_header("Content-Length", "0")
            self.end_headers()

        def do_GET(self):
            self.reply(200 if self.path == "/health" else 404)

        def do_POST(self):
            if self.path != "/v1/find":
                return self.reply(404)
            try:
                size = int(self.headers.get("Content-Length") or 0)
            except ValueError:
                return self.reply(400)
            if size > MAX_BODY:
                return self.reply(413)
            try:
                body = json.loads(self.rfile.read(size))
            except (ValueError, UnicodeDecodeError):
                return self.reply(400)
            lines = body.get("results") if isinstance(body, dict) and body.get("v") == 1 else None
            if not isinstance(lines, list) or not 1 <= len(lines) <= MAX_LINES:
                return self.reply(400)
            rows = [parse_line(line) for line in lines]
            if any(r is None for r in rows):
                return self.reply(400)
            day = datetime.datetime.now(datetime.timezone.utc).date().isoformat()
            with lock, connect(db) as c:
                (today,) = c.execute("SELECT COUNT(*) FROM find_results WHERE day = ?", (day,)).fetchone()
                if today + len(rows) > MAX_ROWS_PER_DAY:
                    return self.reply(429)
                c.executemany(f"INSERT INTO find_results VALUES ({','.join('?' * len(COLUMNS))})",
                              [r + [day] for r in rows])
            self.reply(204)

    return ThreadingHTTPServer((host, port), Handler)


def main():
    db = os.environ.get("IMPROVE_DB", "/data/improve.db")
    server = make_server("0.0.0.0", int(os.environ.get("PORT", "8080")), db)

    def daily_cleanup():
        delete_old(db)
        t = threading.Timer(24 * 3600, daily_cleanup)
        t.daemon = True
        t.start()

    daily_cleanup()
    print("improve: listening", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
