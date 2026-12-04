"""Tests for the Help improve MoshGrid receiver. Run: python3 -m unittest server/improve/test_improve.py"""
import json
import os
import sqlite3
import sys
import tempfile
import threading
import unittest
import urllib.error
import urllib.request

sys.path.insert(0, os.path.dirname(__file__))
import improve  # noqa: E402

GOOD = "found|1-3 min|close|none|1|lit up|1.7.6"


class LineRulesTest(unittest.TestCase):
    def test_accepts_every_known_word(self):
        self.assertIsNotNone(improve.parse_line(GOOD))
        self.assertIsNotNone(improve.parse_line("stopped|10 min or more|no signal|3-10 min|0|not asked|1.7.6"))

    def test_rejects_unknown_words_and_shapes(self):
        for bad in [
            "found|1-3 min|close|none|1|lit up",            # too few fields
            "found|1-3 min|close|none|1|lit up|1.7.6|x",    # too many
            "lost|1-3 min|close|none|1|lit up|1.7.6",       # outcome
            "found|2 min|close|none|1|lit up|1.7.6",        # duration
            "found|1-3 min|28.46|none|1|lit up|1.7.6",      # anything place-like
            "found|1-3 min|close|none|2|lit up|1.7.6",      # light asked
            "found|1-3 min|close|none|1|Priya|1.7.6",       # answer
            "found|1-3 min|close|none|1|lit up|1.7.6-beta", # version
        ]:
            self.assertIsNone(improve.parse_line(bad), bad)


class ServerTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.db = os.path.join(self.dir.name, "improve.db")
        self.server = improve.make_server("127.0.0.1", 0, self.db)
        self.port = self.server.server_address[1]
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()
        self.dir.cleanup()

    def post(self, body, path="/v1/find", headers=None):
        data = body if isinstance(body, bytes) else json.dumps(body).encode()
        req = urllib.request.Request(f"http://127.0.0.1:{self.port}{path}", data=data, method="POST",
                                     headers={"Content-Type": "application/json", **(headers or {})})
        try:
            with urllib.request.urlopen(req, timeout=5) as r:
                return r.status
        except urllib.error.HTTPError as e:
            return e.code

    def rows(self):
        with sqlite3.connect(self.db) as c:
            return c.execute("SELECT * FROM find_results").fetchall()

    def columns(self):
        with sqlite3.connect(self.db) as c:
            return [r[1] for r in c.execute("PRAGMA table_info(find_results)")]

    def test_stores_a_good_batch(self):
        self.assertEqual(204, self.post({"v": 1, "results": [GOOD, GOOD]}))
        self.assertEqual(2, len(self.rows()))

    def test_stores_no_ip_header_or_time_of_day(self):
        self.post({"v": 1, "results": [GOOD]}, headers={"X-Forwarded-For": "203.0.113.9", "User-Agent": "okhttp/5"})
        cols = self.columns()
        self.assertEqual(["outcome", "duration", "closest", "location_age", "light_asked", "light_answer",
                          "version", "day"], cols)
        flat = " ".join(str(v) for v in self.rows()[0])
        self.assertNotIn("203.0.113", flat)
        self.assertNotIn("okhttp", flat)
        self.assertNotIn(":", flat)  # a date only, never a time

    def test_one_bad_line_rejects_the_whole_batch(self):
        self.assertEqual(400, self.post({"v": 1, "results": [GOOD, "found|x"]}))
        self.assertEqual([], self.rows())

    def test_rejects_wrong_version_too_many_lines_and_big_bodies(self):
        self.assertEqual(400, self.post({"v": 2, "results": [GOOD]}))
        self.assertEqual(400, self.post({"v": 1, "results": [GOOD] * 51}))
        self.assertEqual(400, self.post({"v": 1, "results": []}))
        self.assertEqual(400, self.post(b"not json"))
        self.assertEqual(413, self.post(b"x" * 9000))
        self.assertEqual([], self.rows())

    def test_only_the_one_path_exists(self):
        self.assertEqual(404, self.post({"v": 1, "results": [GOOD]}, path="/v1/other"))
        with urllib.request.urlopen(f"http://127.0.0.1:{self.port}/health", timeout=5) as r:
            self.assertEqual(200, r.status)

    def test_old_rows_are_deleted(self):
        self.post({"v": 1, "results": [GOOD]})
        with sqlite3.connect(self.db) as c:
            c.execute("UPDATE find_results SET day = '2020-01-01'")
        improve.delete_old(self.db, keep_days=180)
        self.assertEqual([], self.rows())


if __name__ == "__main__":
    unittest.main()
