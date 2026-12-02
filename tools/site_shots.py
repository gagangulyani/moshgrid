#!/usr/bin/env python3
"""Website screenshots in both themes, the same screens every time.

Resets both emulators through mosh_e2e.py's prepare (Ana on A, Ben on B, friends), seeds demo data
with the debug hooks (synthetic people at the synthetic point 0.5, 0.25 only), then captures each
screen from a fresh app start in dark and light: website/img/<name>.webp and <name>.light.webp,
540x1130.

    python3 tools/site_shots.py --serial-a emulator-5554 --serial-b emulator-5556 [--only screen_chats] [--no-prepare]
"""
import argparse
import subprocess
import sys
import tempfile
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "tools" / "release_gate"))
from mosh_e2e import Phone, PKG, open_chat  # noqa: E402

OUT = ROOT / "website" / "img"
SIZE = "540x1130"
LAT, LON = "0.5", "0.25"   # synthetic: open ocean, nobody's location


def capture(p: Phone, name: str, theme: str, tmp: Path):
    png = tmp / f"{name}.{theme}.png"
    with open(png, "wb") as f:
        subprocess.run(["adb", "-s", p.serial, "exec-out", "screencap", "-p"], stdout=f, check=True)
    target = OUT / (f"{name}.webp" if theme == "dark" else f"{name}.light.webp")
    subprocess.run(["magick", str(png), "-resize", SIZE + "^", "-gravity", "north", "-extent", SIZE,
                    "-quality", "82", "-define", "webp:method=6", str(target)], check=True)
    print("  wrote", target.relative_to(ROOT))


def fresh(p: Phone, tab: str):
    """A fresh app start on one tab: nothing left open from the last shot."""
    p.sh(f"am force-stop {PKG}")
    p.launch(5)
    p.tap(tab)
    time.sleep(2)


def tap_row_button(p: Phone, row: str, button: str):
    """Tap [button] on the list row whose title is [row] (e.g. Find next to Ben)."""
    nodes = p.nodes()
    y = next((b[1] + b[3]) // 2 for t, b, _ in nodes if t == row or t.startswith(row + " "))
    hit = min((b for t, b, _ in nodes if t == button), key=lambda b: abs((b[1] + b[3]) // 2 - y))
    p.sh(f"input tap {(hit[0] + hit[2]) // 2} {(hit[1] + hit[3]) // 2}")
    time.sleep(3)


def prepare(a: Phone, b: Phone):
    subprocess.run([sys.executable, str(ROOT / "tools" / "release_gate" / "mosh_e2e.py"),
                    "--serial-a", a.serial, "--serial-b", b.serial, "--out", tempfile.mkdtemp(), "none"], check=True)


def seed(a: Phone, b: Phone):
    for p in (a, b):
        subprocess.run(["adb", "-s", p.serial, "emu", "geo", "fix", LON, LAT], check=False)
    a.hook("mosh_demo", lat=LAT, lon=LON, meeting="Big tree by the bar")
    # The demo hook reloads the saved friend list: make sure Ben (the real second phone) is still a friend.
    a.hook("mosh_befriend", peer=b.peer_id, name=b.name, exchange_key="true")
    b.hook("mosh_befriend", peer=a.peer_id, name=a.name, exchange_key="true")
    a.hook("mosh_group")
    b.hook("mosh_send", peer=a.peer_id, kind="location", token="site", lat="0.50003", lon="0.25002")
    # A asks where to meet; Ben replies quoting it.
    fresh(a, "Chats"); open_chat(a, b)
    a.tap("Message"); a.sh("input text '*Meet%sat%sthe%sbig%stree*%sby%sthe%sbar'"); a.tap("Send"); time.sleep(6)
    fresh(b, "Chats"); open_chat(b, a); time.sleep(3)
    if b.long_press("Meet at the big tree", contains=True) and b.tap("Reply"):
        b.tap("Message"); b.sh("input text 'On%smy%sway%snow'"); b.tap("Send"); time.sleep(6)


def compass(a, b): fresh(a, "Find"); a.tap("Compass")
def find_list(a, b): fresh(a, "Find"); a.tap("List")
def chats(a, b): fresh(a, "Chats")
def friends(a, b): fresh(a, "People")
def hold(a, b): fresh(a, "Find"); a.tap("Alert"); time.sleep(1)
def add_code(a, b): fresh(a, "People"); a.tap("Add a friend"); time.sleep(2)
def chat_reply(a, b): fresh(a, "Chats"); a.tap("Ben"); time.sleep(3)
def close_range(a, b):
    fresh(a, "Find"); a.tap("List"); tap_row_button(a, "Priya", "Find")
    a.hook("close_demo", name="Priya", seconds="40"); time.sleep(8)   # after the app start, which would stop it
def flash(a, b):
    fresh(a, "Chats"); a.hook("flash_demo", name="Ben"); time.sleep(2)


SHOTS = {
    "screen_compass_meet": compass, "screen_find_list": find_list, "screen_chats": chats,
    "screen_friends": friends, "help_hold_still": hold, "screen_add_code": add_code,
    "screen_chat_reply": chat_reply, "screen_close_range": close_range, "screen_flash": flash,
}


def record(p: Phone, name: str, theme: str, act, seconds: int, tmp: Path):
    """An animated clip (site home page): screenrecord while [act] runs, then a ~10 fps animated WebP + a still."""
    mp4 = f"/sdcard/{name}.mp4"
    rec = subprocess.Popen(["adb", "-s", p.serial, "shell", "screenrecord", "--time-limit", str(seconds), "--size", "540x1200", mp4])
    time.sleep(1)
    act()
    rec.wait()
    local = tmp / f"{name}.{theme}.mp4"
    subprocess.run(["adb", "-s", p.serial, "pull", mp4, str(local)], check=True, capture_output=True)
    suffix = "" if theme == "dark" else ".light"
    out = OUT / f"{name}{suffix}.webp"
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", str(local), "-vf",
                    "fps=10,scale=540:1130:force_original_aspect_ratio=increase,crop=540:1130:0:0",
                    "-loop", "0", "-quality", "70", "-compression_level", "6", str(out)], check=True)
    still = OUT / f"{name}_still{suffix}.webp"
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-sseof", "-0.6", "-i", str(local), "-frames:v", "1", "-vf",
                    "scale=540:1130:force_original_aspect_ratio=increase,crop=540:1130:0:0", "-quality", "82", str(still)], check=True)
    print("  recorded", out.relative_to(ROOT), "and", still.name, flush=True)


def clips(a: Phone, b: Phone, tmp: Path, theme: str):
    """The home page's four moving phones."""
    def hold():
        a.sh("input swipe 540 1100 540 1100 3600"); time.sleep(1)
    fresh(a, "Find"); a.tap("Alert"); time.sleep(1)
    record(a, "help_hold", theme, hold, 6, tmp)
    a.tap("I'm OK now, cancel")
    fresh(a, "Find"); a.tap("Compass")
    record(a, "compass", theme, lambda: time.sleep(4), 5, tmp)
    fresh(a, "Chats"); a.tap("Camp crew"); time.sleep(2)
    def group():
        a.tap("Message"); a.sh("input text 'On%smy%sway,%s2%smin'"); a.tap("Send"); time.sleep(5)
    record(a, "group", theme, group, 7, tmp)


def run(a: Phone, b: Phone, only=None):
    """Seed demo data and capture every shot in both themes (devices already prepared, relay running)."""
    seed(a, b)
    with tempfile.TemporaryDirectory() as t:
        for theme in ("dark", "light"):
            print("theme", theme, flush=True)
            a.hook("theme", value=theme); time.sleep(2)
            for name, go in SHOTS.items():
                if only and name not in only:
                    continue
                go(a, b)
                capture(a, name, theme, Path(t))
            a.hook("flash_demo", on="false")
        if not only or "clips" in only:
            for theme in ("dark", "light"):
                a.hook("theme", value=theme); time.sleep(2)
                clips(a, b, Path(t), theme)
        # A friend's Alert last: it puts a banner on every screen.
        if not only or "help_alert_still" in only:
            a.hook("mosh_demo", lat=LAT, lon=LON, help="true", meeting="Big tree by the bar")
            for theme in ("dark", "light"):
                a.hook("theme", value=theme); time.sleep(2)
                fresh(a, "Find"); a.tap("List"); tap_row_button(a, "Priya", "Find")
                record(a, "help_alert", theme, lambda: time.sleep(4), 5, Path(t))
    a.hook("theme", value="dark")


def main():
    """Runs as an E2E scenario so the local test relay stays up (Ben's location and reply need it)."""
    ap = argparse.ArgumentParser()
    ap.add_argument("--serial-a", required=True)
    ap.add_argument("--serial-b", required=True)
    args = ap.parse_args()
    subprocess.run([sys.executable, str(ROOT / "tools" / "release_gate" / "mosh_e2e.py"),
                    "--serial-a", args.serial_a, "--serial-b", args.serial_b, "--out", tempfile.mkdtemp(), "site_shots"], check=True)


if __name__ == "__main__":
    main()
