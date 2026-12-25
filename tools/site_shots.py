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
    """A fresh app start on one tab: nothing left open from the last shot. Checks it got there."""
    for _ in range(3):
        p.sh(f"am force-stop {PKG}")
        p.sh(f"am start -W -n {PKG}/com.bitchat.android.MainActivity")
        for _ in range(10):
            if tab in p.texts():
                break
            time.sleep(1)
        if p.tap(tab):
            time.sleep(2)
            return
    raise RuntimeError(f"couldn't open the {tab} tab: {p.texts()[:20]}")


def expect(p: Phone, text: str, retry=None):
    """Stop rather than capture the wrong screen."""
    for i in range(6):
        if any(text in t for t in p.texts()):
            return
        if i == 2 and retry:
            retry()
        time.sleep(1.5)
    raise RuntimeError(f"expected '{text}' on screen: {p.texts()[:25]}")


def prepare(a: Phone, b: Phone):
    subprocess.run([sys.executable, str(ROOT / "tools" / "release_gate" / "mosh_e2e.py"),
                    "--serial-a", a.serial, "--serial-b", b.serial, "--out", tempfile.mkdtemp(), "none"], check=True)


def befriend(a: Phone, b: Phone):
    """Ana and Ben friends both ways; restarts the emulators' Bluetooth when the link is stuck."""
    for attempt in range(4):
        a.hook("handshake", peer=b.peer_id); b.hook("handshake", peer=a.peer_id); time.sleep(8)
        fa = a.hook("mosh_befriend", peer=b.peer_id, name=b.name, exchange_key="true").get("is_friend")
        fb = b.hook("mosh_befriend", peer=a.peer_id, name=a.name, exchange_key="true").get("is_friend")
        if fa and fb:
            return
        if attempt == 1:
            for p in (a, b): p.sh("svc bluetooth disable")
            time.sleep(4)
            for p in (a, b): p.sh("svc bluetooth enable")
            time.sleep(20)
    raise RuntimeError("Ana and Ben couldn't become friends (Bluetooth link)")


def seed(a: Phone, b: Phone):
    for p in (a, b):
        subprocess.run(["adb", "-s", p.serial, "emu", "geo", "fix", LON, LAT], check=False)
    a.hook("mosh_demo", lat=LAT, lon=LON, meeting="Big tree by the bar")
    # The demo hook reloads the saved friend list: make sure Ben (the real second phone) is still a friend.
    befriend(a, b)
    a.hook("mosh_group")
    b.hook("mosh_send", peer=a.peer_id, kind="location", token="site", lat="0.50003", lon="0.25002")
    # A asks where to meet; Ben replies quoting it.
    fresh(a, "Chats"); open_chat(a, b)
    a.tap("Message"); a.type_text("'Meet%sat%sthe%sbig%stree,%sby%sthe%sbar'")
    expect(a, "by the bar")  # the last words are in the box: Send too early cut the message off
    a.tap("Send"); time.sleep(6)
    fresh(b, "Chats"); open_chat(b, a); time.sleep(3)
    if b.long_press("Meet at the big tree", contains=True) and b.tap("Reply"):
        b.tap("Message"); b.type_text("'On%smy%sway%snow'"); expect(b, "On my way now"); b.tap("Send"); time.sleep(6)


# 1.9: Find opens on the compass (no Compass/List switch); the other view is the map. The file names stay, the site uses them.
def compass(a, b): fresh(a, "Find"); expect(a, "Compass: friends around you")
def find_list(a, b): fresh(a, "Find"); a.tap("Map"); expect(a, "Show all"); time.sleep(4)   # 1.9: the map replaced the list
def chats(a, b): fresh(a, "Chats"); expect(a, "On my way now")   # search shows only with many chats
# 1.9: no Friends tab. Friends live in Chats; adding one starts from New (board New).
def friends(a, b): fresh(a, "Chats"); a.tap("New"); expect(a, "Add a friend")
def hold(a, b):
    fresh(a, "Find"); a.tap("Help. Call your friends for help")
    expect(a, "Get help. Hold for 3 seconds.", lambda: a.tap("Help. Call your friends for help"))
def add_code(a, b): fresh(a, "Chats"); a.tap("New"); a.tap("Add a friend"); expect(a, "Scan their code")
def chat_reply(a, b): fresh(a, "Chats"); a.tap("Ben"); expect(a, "On my way now")
def arrow_to(a, name: str):
    """1.9: a friend's face on the compass opens their arrow page ("Priya · 64 m, ahead ... Get an arrow.")."""
    fresh(a, "Find"); expect(a, f"{name} ·"); a.tap(f"{name} · ", starts=True)
def close_range(a, b):
    arrow_to(a, "Priya")
    a.hook("close_demo", name="Priya", seconds="40"); expect(a, "Light up their phone"); time.sleep(3)
def flash(a, b):
    fresh(a, "Chats"); a.hook("flash_demo", name="Ben"); expect(a, "Hold me up")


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
    # This ffmpeg has no animated-WebP encoder: frames out with ffmpeg, then img2webp (libwebp) packs them.
    frames = tmp / f"{name}.{theme}.frames"
    frames.mkdir(exist_ok=True)
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", str(local), "-vf",
                    "fps=10,scale=540:1130:force_original_aspect_ratio=increase,crop=540:1130:0:0",
                    str(frames / "f%03d.png")], check=True)
    pngs = sorted(str(f) for f in frames.glob("f*.png"))
    if not pngs:   # a screen that never changed records as one frame
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", str(local), "-frames:v", "1", "-vf",
                        "scale=540:1130:force_original_aspect_ratio=increase,crop=540:1130:0:0", str(frames / "f001.png")], check=True)
        pngs = [str(frames / "f001.png")]
    subprocess.run(["img2webp", "-loop", "0", "-lossy", "-q", "70", "-m", "6", "-d", "100", *pngs, "-o", str(out)],
                   check=True, capture_output=True)
    still = OUT / f"{name}_still{suffix}.webp"
    # The still (reduced motion) is the clip's first frame: the screen before anything happens.
    subprocess.run(["magick", pngs[0], "-quality", "82", "-define", "webp:method=6", str(still)], check=True)
    print("  recorded", out.relative_to(ROOT), "and", still.name, flush=True)


def clips(a: Phone, b: Phone, tmp: Path, theme: str):
    """The home page's four moving phones (animations on for these; the test setup turns them off)."""
    anim = ("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
    for k in anim:
        a.sh(f"settings put global {k} 1")
    try:
        hold(a, b)
        btn = next(bd for t, bd, _ in a.nodes() if t == "Hold")
        x, y = (btn[0] + btn[2]) // 2, (btn[1] + btn[3]) // 2
        record(a, "help_hold", theme, lambda: (a.sh(f"input swipe {x} {y} {x} {y} 3600"), time.sleep(1)), 6, tmp)
        a.tap("I'm OK now")
        a.tap("Yes, I'm OK")
        compass(a, b)
        record(a, "compass", theme, lambda: time.sleep(4), 5, tmp)
        fresh(a, "Chats"); a.tap("Camp crew"); expect(a, "Find people in this group")   # 1.9: the demo group has no battery line
        def group():
            a.tap("Message"); a.type_text("'On%smy%sway,%s2%smin'"); a.sh("input keyevent 4"); time.sleep(1)
            a.tap("Send"); time.sleep(5)   # keyboard hidden first, so Send is on screen
        record(a, "group", theme, group, 8, tmp)
    finally:
        for k in anim:
            a.sh(f"settings put global {k} 0")


def run(a: Phone, b: Phone, only=None):
    """Seed demo data and capture every shot in both themes (devices already prepared, relay running)."""
    import os
    if not os.environ.get("SITE_SHOTS_NOSEED"):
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
                fresh(a, "Find"); expect(a, "Priya needs help"); a.tap("Priya needs help", starts=True)
                expect(a, "needs help")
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
