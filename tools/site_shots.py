#!/usr/bin/env python3
"""Website screenshots in both themes, the same screens every time.

Run after `mosh_e2e.py ... prepare` (or any scenario) has left Ana (A) and Ben (B) as friends on two
emulators. Uses the debug test hooks for demo data (synthetic people and places only) and writes
website/img/<name>.webp (dark) and <name>.light.webp (light), 540x1130.

    python3 tools/site_shots.py --serial-a emulator-5554 --serial-b emulator-5556 [--only screen_chats]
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


def capture(p: Phone, name: str, theme: str, tmp: Path):
    png = tmp / f"{name}.{theme}.png"
    with open(png, "wb") as f:
        subprocess.run(["adb", "-s", p.serial, "exec-out", "screencap", "-p"], stdout=f, check=True)
    target = OUT / (f"{name}.webp" if theme == "dark" else f"{name}.light.webp")
    # Same crop and size as the existing site images: the phone screen without the gesture bar.
    subprocess.run(["magick", str(png), "-resize", SIZE + "^", "-gravity", "north", "-extent", SIZE,
                    "-quality", "82", "-define", "webp:method=6", str(target)], check=True)
    print("  wrote", target.relative_to(ROOT))


def home(p: Phone, tab: str):
    p.launch(3)
    p.sh("input keyevent 4")  # close anything open
    p.launch(2)
    p.tap(tab)
    time.sleep(2)


def seed(a: Phone, b: Phone):
    """Demo friends around a public venue point, a meeting point, a group, and a reply from Ben."""
    for p in (a, b):  # the same public venue point the demo hook uses (synthetic, not anyone's location)
        subprocess.run(["adb", "-s", p.serial, "emu", "geo", "fix", "77.0664", "28.4689"], check=False)
    a.hook("mosh_demo", meeting="Big tree by the bar")
    a.hook("mosh_group")
    open_chat(a, b)
    a.tap("Message"); a.sh("input text '*Meet%sat%sthe%sbig%stree*%sby%sthe%sbar'"); a.tap("Send"); time.sleep(4)
    a.sh("input keyevent 4")
    open_chat(b, a)
    time.sleep(3)
    b.sh("input keyevent 4")


SHOTS = {
    "screen_compass_meet": lambda a, b: (home(a, "Find"), a.tap("Compass")),
    "screen_find_list": lambda a, b: (home(a, "Find"), a.tap("List")),
    "screen_chats": lambda a, b: home(a, "Chats"),
    "screen_friends": lambda a, b: home(a, "People"),
    "help_hold_still": lambda a, b: (home(a, "Find"), a.tap("Alert")),
}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--serial-a", required=True)
    ap.add_argument("--serial-b", required=True)
    ap.add_argument("--only", action="append")
    ap.add_argument("--no-seed", action="store_true")
    args = ap.parse_args()
    a, b = Phone(args.serial_a, "A", "Ana"), Phone(args.serial_b, "B", "Ben")
    a.peer_id = a.hook("whoami").get("peer_id", ""); b.peer_id = b.hook("whoami").get("peer_id", "")
    if not args.no_seed:
        seed(a, b)
    with tempfile.TemporaryDirectory() as t:
        for theme in ("dark", "light"):
            print("theme", theme)
            a.hook("theme", value=theme); a.sh(f"am force-stop {PKG}"); time.sleep(1)
            for name, go in SHOTS.items():
                if args.only and name not in args.only:
                    continue
                go(a, b)
                time.sleep(2)
                capture(a, name, theme, Path(t))
    a.hook("theme", value="dark")


if __name__ == "__main__":
    main()
